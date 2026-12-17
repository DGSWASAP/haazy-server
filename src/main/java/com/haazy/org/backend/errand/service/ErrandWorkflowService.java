package com.haazy.org.backend.errand.service;

import com.haazy.org.backend.block.service.BlockService;
import static com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.*;
import com.haazy.org.backend.errand.dto.ErrandWorkflowDto.*;
import com.haazy.org.backend.errand.entity.*;
import com.haazy.org.backend.errand.exception.ErrandReviewRequiredException;
import com.haazy.org.backend.errand.repository.*;
import com.haazy.org.backend.errand.repository.ErrandApplicationRepository.ApplicationListRow;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.point.entity.PointHoldState;
import com.haazy.org.backend.point.repository.ErrandPointHoldRepository;
import com.haazy.org.backend.point.service.ErrandPointHoldService;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.random.RandomGenerator;
import org.springframework.context.ApplicationEventPublisher;
import com.haazy.org.backend.notification.service.PushEvents.ErrandEvent;
import com.haazy.org.backend.notification.entity.PushTypes.Kind;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(isolation=Isolation.READ_COMMITTED,noRollbackFor=ErrandReviewRequiredException.class)
public class ErrandWorkflowService {
    private final ErrandRepository errands;
    private final ErrandApplicationRepository applications;
    private final ErrandActionRepository actions;
    private final ErrandOperationKeyRepository keys;
    private final ErrandReviewOpinionRepository opinions;
    private final ErrandPointHoldRepository holds;
    private final ErrandPointHoldService funding;
    private final UserRepository users;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final BlockService blocks;
    private final RandomGenerator random=new SecureRandom();

    public ApplicationResponse apply(Long id,Long actor,ApplicationRequest request) {
        Errand e=locked(id);
        if(e.getRequesterId().equals(actor)) throw denied();
        String key=key(request.requestId());
        var previous=receipt(e,actor,Operation.APPLY,key);
        if(previous.isPresent()) return applicationResponse(application(e,previous.get().getResultId()));
        if(stage(e)!=Stage.MATCHING) throw conflict();
        blocks.requireMatchAllowed(e.getRequesterId(), actor);
        ErrandApplication app=applications.findByErrand_IdAndApplicantIdAndStatus(id,actor,ApplicationStatus.APPLIED)
                .orElseGet(()->{
                    var created=applications.saveAndFlush(new ErrandApplication(e,actor,text(request.message(),500,false),now()));
                    notify(e,Kind.ERRAND_APPLICATION,"application:"+created.getId(),created.getId(),null,actor,List.of(e.getRequesterId()));
                    return created;
                });
        saveKey(e,actor,Operation.APPLY,key,app.getId());
        return applicationResponse(app);
    }

    public ApplicationResponse withdraw(Long id,Long applicationId,Long actor) {
        Errand e=locked(id);
        ErrandApplication app=application(e,applicationId);
        if(!app.getApplicantId().equals(actor)) throw denied();
        if(app.getStatus()==ApplicationStatus.WITHDRAWN) return applicationResponse(app);
        if(stage(e)!=Stage.MATCHING || app.getStatus()!=ApplicationStatus.APPLIED) throw conflict();
        app.withdraw(now());
        return applicationResponse(app);
    }

    public WorkflowResponse select(Long id,Long applicationId,Long actor) {
        Errand e=locked(id);
        if(!e.getRequesterId().equals(actor)) throw denied();
        ErrandApplication app=application(e,applicationId);
        if(app.getStatus()==ApplicationStatus.SELECTED && Objects.equals(e.getPerformerId(),app.getApplicantId())) {
            escalateDue(e);return view(e,actor);
        }
        if(stage(e)!=Stage.MATCHING || app.getStatus()!=ApplicationStatus.APPLIED) throw conflict();
        assign(e,app,actor);
        return view(e,actor);
    }

    /**
     * 작성자 요청으로 신청자 중 한 명을 같은 확률로 골라 선정한다.
     * 후보는 수동 선정과 같은 조건(APPLIED 신청, 작성자 본인 제외, 탈퇴 회원 제외, 차단 관계 제외)을 따른다.
     * 심부름 행 잠금으로 동시 요청 중 한 건만 배정하고, 이미 수행자가 있으면 수동 선정의 재요청처럼
     * 기한이 지난 요청을 검토로 넘긴 뒤 그 결과를 그대로 반환한다.
     */
    public RandomMatchResponse randomMatch(Long id,Long actor) {
        Errand e=locked(id);
        if(!e.getRequesterId().equals(actor)) throw denied();
        if(e.getPerformerId()!=null) {
            escalateDue(e);
            return RandomMatchResponse.from(e,stage(e),users.findById(e.getPerformerId()).orElse(null),false);
        }
        if(stage(e)!=Stage.MATCHING) throw conflict();
        var pending=applications.findByErrand_IdAndStatusOrderByIdAsc(id,ApplicationStatus.APPLIED);
        // 작성자와 신청자 계정을 ID 오름차순으로 잠근 뒤 후보를 고른다. 차단·포인트 서비스와 같은 잠금 순서라
        // 교착을 만들지 않고, 잠금 동안에는 차단·탈퇴가 끼어들 수 없어 고른 후보가 배정 단계에서 거절되지 않는다.
        // 잠금 조회는 탈퇴 회원을 돌려주지 않으므로 잠기지 않은 신청자는 후보에서 빠진다.
        Map<Long,User> active=new HashMap<>();
        Stream.concat(Stream.of(e.getRequesterId()),pending.stream().map(ErrandApplication::getApplicantId))
                .distinct().sorted()
                .forEach(userId->users.findByIdForUpdate(userId).ifPresent(u->active.put(userId,u)));
        List<ErrandApplication> candidates=pending.stream()
                .filter(a->!a.getApplicantId().equals(e.getRequesterId()))
                .filter(a->active.containsKey(a.getApplicantId()))
                .filter(a->!blocks.isBlocked(e.getRequesterId(),a.getApplicantId()))
                .toList();
        if(candidates.isEmpty()) throw new BusinessException(ErrorCode.ERRAND_NO_MATCH_CANDIDATE);
        ErrandApplication chosen=pickUniformly(candidates,random);
        assign(e,chosen,actor);
        return RandomMatchResponse.from(e,stage(e),active.get(chosen.getApplicantId()),true);
    }

    static <T> T pickUniformly(List<T> candidates,RandomGenerator random) {
        return candidates.get(random.nextInt(candidates.size()));
    }

    private void assign(Errand e,ErrandApplication app,Long actor) {
        funding.assignPerformer(e.getId(),app.getApplicantId());
        app.select(now());
        applications.rejectPending(e.getId(),ApplicationStatus.APPLIED,ApplicationStatus.REJECTED,now());
        notify(e,Kind.ERRAND_SELECTED,"selected:"+e.getId(),null,null,actor,List.of(app.getApplicantId()));
    }

    @Transactional(readOnly=true)
    public PageResponse<ApplicationResponse> listApplications(Long id,Long actor,int page,int size) {
        Errand e=find(id);
        if(!e.getRequesterId().equals(actor)) throw denied();
        return applicationPage(applications.findListedByErrandId(id,page(page,size,"createdAt",false)));
    }

    @Transactional(readOnly=true)
    public PageResponse<ApplicationResponse> myApplications(Long actor,int page,int size) {
        return applicationPage(applications.findListedByApplicantId(actor,page(page,size,"createdAt",true)));
    }

    public WorkflowResponse getWorkflow(Long id,Long actor) {
        Errand e=locked(id);requireRead(e,actor);escalateDue(e);return view(e,actor);
    }

    public WorkflowResponse requestCompletion(Long id,Long actor,ActionRequest request) {
        Errand e=locked(id);
        if(!Objects.equals(e.getPerformerId(),actor)) throw denied();
        return begin(e,actor,request,ActionKind.COMPLETION);
    }

    public WorkflowResponse requestCancellation(Long id,Long actor,ActionRequest request) {
        Errand e=locked(id);requireParty(e,actor);
        return begin(e,actor,request,ActionKind.CANCELLATION);
    }

    private WorkflowResponse begin(Errand e,Long actor,ActionRequest request,ActionKind kind) {
        String key=key(request.requestId());
        String reason=text(request.reason(),1000,kind==ActionKind.CANCELLATION);
        escalateDue(e);
        Operation op=kind==ActionKind.COMPLETION?Operation.COMPLETION:Operation.CANCELLATION;
        var previous=receipt(e,actor,op,key);
        if(previous.isPresent()) {action(e,previous.get().getResultId());return view(e,actor);}
        requireNotReview(e);
        ErrandAction current=current(e);
        if(current!=null && current.getStatus()==ActionStatus.PENDING) {
            if(current.getKind()!=kind || !current.getInitiatorId().equals(actor)) throw conflict();
            saveKey(e,actor,op,key,current.getId());return view(e,actor);
        }
        boolean unselected=stage(e)==Stage.MATCHING;
        if(unselected && (kind!=ActionKind.CANCELLATION || !e.getRequesterId().equals(actor))) throw conflict();
        if(!unselected && stage(e)!=Stage.IN_PROGRESS) throw conflict();
        if(kind==ActionKind.COMPLETION && !reserved(e)) throw new BusinessException(ErrorCode.POINT_HOLD_NOT_FOUND);
        ErrandAction created=actions.saveAndFlush(new ErrandAction(e,key,kind,actor,reason,now(),!unselected));
        saveKey(e,actor,op,key,created.getId());
        if(unselected) {
            var applicants=applications.findApplicantIds(e.getId(),ApplicationStatus.APPLIED);
            funding.release(e.getId());
            created.resolve(Resolution.CANCEL,reason,actor,now());
            e.setWorkflow(Stage.CANCELLED,created.getId());
            applications.rejectPending(e.getId(),ApplicationStatus.APPLIED,ApplicationStatus.REJECTED,now());
            notify(e,Kind.ERRAND_CANCELLED,"action:"+created.getId()+":resolved",null,created.getId(),actor,applicants);
        } else {
            e.setWorkflow(kind==ActionKind.COMPLETION?Stage.COMPLETION_PENDING:Stage.CANCELLATION_PENDING,created.getId());
            notifyParties(e,kind==ActionKind.COMPLETION?Kind.ERRAND_COMPLETION_REQUESTED:Kind.ERRAND_CANCELLATION_REQUESTED,
                    "action:"+created.getId()+":requested",null,created.getId(),actor);
        }
        return view(e,actor);
    }

    public WorkflowResponse respond(Long id,Long actionId,Long actor,RespondRequest request) {
        Errand e=locked(id);requireParty(e,actor);
        ErrandAction a=action(e,actionId);
        if(a.getInitiatorId().equals(actor) || !Objects.equals(counterparty(e,a),actor)) throw denied();
        if(request.decision()==null) throw invalid();
        String reason=text(request.reason(),1000,request.decision()==ResponseDecision.DISAGREE);
        Instant responseTime = now();
        escalateDue(e, responseTime);
        if(a.getResponseDecision()==ResponseDecision.AGREE && Objects.equals(a.getRespondedBy(),actor)
                && request.decision()==ResponseDecision.AGREE) return view(e,actor);
        requireNotReview(e);
        if(a.getReviewStartedAt()!=null || a.getStatus()!=ActionStatus.PENDING
                || !Objects.equals(e.getCurrentActionId(),a.getId())) throw conflict();
        if(request.decision()==ResponseDecision.AGREE) {
            if(a.getKind()==ActionKind.COMPLETION) funding.settle(id);else funding.release(id);
            a.respond(actor,request.decision(),reason,responseTime);
            notifyParties(e,a.getKind()==ActionKind.COMPLETION?Kind.ERRAND_COMPLETED:Kind.ERRAND_CANCELLED,
                    "action:"+a.getId()+":resolved",null,a.getId(),actor);
        } else {
            a.respond(actor,request.decision(),reason,responseTime);
            a.escalate(ReviewCause.DISAGREEMENT,actor,reason,responseTime);
            e.setWorkflow(Stage.UNDER_REVIEW,a.getId());
            notifyParties(e,Kind.ERRAND_REVIEW_REQUIRED,"action:"+a.getId()+":review",null,a.getId(),actor);
        }
        return view(e,actor);
    }

    public WorkflowResponse requestReview(Long id,Long actionId,Long actor,ReviewRequest request) {
        Errand e=locked(id);requireParty(e,actor);
        ErrandAction a=action(e,actionId);
        String reason=text(request.reason(),1000,true);
        Instant reviewTime = now();
        escalateDue(e, reviewTime);
        if(stage(e)==Stage.UNDER_REVIEW && Objects.equals(e.getCurrentActionId(),a.getId())) return view(e,actor);
        if(a.getStatus()!=ActionStatus.PENDING || !Objects.equals(e.getCurrentActionId(),a.getId())) throw conflict();
        a.escalate(ReviewCause.DISAGREEMENT,actor,reason,reviewTime);e.setWorkflow(Stage.UNDER_REVIEW,a.getId());
        notifyParties(e,Kind.ERRAND_REVIEW_REQUIRED,"action:"+a.getId()+":review",null,a.getId(),actor);
        return view(e,actor);
    }

    public OpinionResponse submitOpinion(Long id,Long actionId,Long actor,OpinionRequest request) {
        Errand e=locked(id);requireParty(e,actor);
        ErrandAction a=action(e,actionId);
        String key=key(request.requestId());String content=text(request.content(),2000,true);
        escalateDue(e);
        var previous=opinions.findByAction_IdAndAuthorIdAndRequestKey(actionId,actor,key);
        if(previous.isPresent()) {
            if(!previous.get().getContent().equals(content)) throw new BusinessException(ErrorCode.ERRAND_REQUEST_CONFLICT);
            return OpinionResponse.from(previous.get());
        }
        if(stage(e)!=Stage.UNDER_REVIEW || a.getStatus()!=ActionStatus.ESCALATED
                || !Objects.equals(e.getCurrentActionId(),actionId)) throw conflict();
        var saved=opinions.saveAndFlush(new ErrandReviewOpinion(a,actor,key,content,now()));
        notifyParties(e,Kind.ERRAND_REVIEW_OPINION,"opinion:"+saved.getId(),saved.getId(),a.getId(),actor);
        return OpinionResponse.from(saved);
    }

    @Transactional(readOnly=true)
    public PageResponse<OpinionResponse> listOpinions(Long id,Long actionId,Long actor,int page,int size) {
        Errand e=find(id);requireRead(e,actor);action(e,actionId);
        var result=opinions.findByAction_Id(actionId,page(page,size,"createdAt",false));
        return PageResponse.of(result,result.getContent().stream().map(OpinionResponse::from).toList());
    }

    @Transactional(readOnly=true)
    public PageResponse<ReviewCaseResponse> reviews(Long actor,int page,int size) {
        requireAdmin(actor);
        var result=actions.findByStatus(ActionStatus.ESCALATED,page(page,size,"reviewStartedAt",false));
        return PageResponse.of(result,result.getContent().stream().map(ReviewCaseResponse::from).toList());
    }

    public WorkflowResponse resolve(Long id,Long actionId,Long actor,ResolveRequest request) {
        Errand e=locked(id);requireAdmin(actor);
        if(isParty(e,actor))throw denied();
        ErrandAction a=action(e,actionId);
        if(request.decision()==null) throw invalid();
        String reason=text(request.reason(),2000,true);
        escalateDue(e);
        if(a.getStatus()==ActionStatus.RESOLVED && a.getReviewStartedAt()!=null) {
            if(a.getResolution()!=request.decision()) throw conflict();return view(e,actor);
        }
        if(stage(e)!=Stage.UNDER_REVIEW || a.getStatus()!=ActionStatus.ESCALATED
                || !Objects.equals(e.getCurrentActionId(),actionId)) throw conflict();
        if(request.decision()==Resolution.COMPLETE) funding.settle(id);else funding.release(id);
        a.resolve(request.decision(),reason,actor,now());
        notifyParties(e,request.decision()==Resolution.COMPLETE?Kind.ERRAND_COMPLETED:Kind.ERRAND_CANCELLED,
                "action:"+a.getId()+":resolved",null,a.getId(),actor);
        return view(e,actor);
    }

    public WorkflowResponse resolveReview(Long actionId,Long actor,ResolveRequest request) {
        requireAdmin(actor);
        // Load the action itself only after acquiring the errand lock in resolve().
        Long errandId = actions.findErrandId(actionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ERRAND_ACTION_NOT_FOUND));
        return resolve(errandId,actionId,actor,request);
    }

    public boolean escalateIfOverdue(Long id,Long actionId) {
        var e=errands.findByIdForUpdate(id);
        return e.isPresent() && Objects.equals(e.get().getCurrentActionId(),actionId) && escalateDue(e.get());
    }

    private boolean escalateDue(Errand e) {
        return escalateDue(e, now());
    }

    // The deadline check and the resulting decision share one timestamp under the errand lock.
    private boolean escalateDue(Errand e, Instant checkedAt) {
        ErrandAction a=current(e);
        if(a==null || a.getStatus()!=ActionStatus.PENDING || a.getDeadlineAt()==null
                || checkedAt.isBefore(a.getDeadlineAt()) || !e.isInProgress()) return false;
        a.escalate(ReviewCause.TIMEOUT,null,"48시간 미응답",checkedAt);e.setWorkflow(Stage.UNDER_REVIEW,a.getId());
        notifyParties(e,Kind.ERRAND_REVIEW_REQUIRED,"action:"+a.getId()+":review",null,a.getId(),null);
        return true;
    }

    private WorkflowResponse view(Errand e,Long actor) {
        Stage phase=stage(e);ErrandAction a=current(e);
        var hold=holds.findByErrandId(e.getId()).orElse(null);
        boolean party=isParty(e,actor);boolean operator=isAdmin(actor);
        boolean pending=a!=null && a.getStatus()==ActionStatus.PENDING && a.getDeadlineAt()!=null && now().isBefore(a.getDeadlineAt());
        Permissions permissions=new Permissions(Objects.equals(e.getPerformerId(),actor) && phase==Stage.IN_PROGRESS && reserved(e),
                (e.getRequesterId().equals(actor) && phase==Stage.MATCHING) || (party && phase==Stage.IN_PROGRESS),
                party && pending && !a.getInitiatorId().equals(actor) && phase!=Stage.UNDER_REVIEW,
                party && phase==Stage.UNDER_REVIEW,operator && !party && phase==Stage.UNDER_REVIEW);
        return new WorkflowResponse(e.getId(),e.getStatus(),phase,e.getRequesterId(),e.getPerformerId(),e.getPrice(),
                hold==null?null:hold.getState(),a==null?null:ActionResponse.from(a,opinions.countByAction_Id(a.getId())),permissions);
    }

    private void notifyParties(Errand e,Kind kind,String key,Long reference,Long action,Long actor) {
        var recipients=new ArrayList<Long>();recipients.add(e.getRequesterId());
        if(e.getPerformerId()!=null)recipients.add(e.getPerformerId());
        notify(e,kind,key,reference,action,actor,recipients);
    }
    private void notify(Errand e,Kind kind,String key,Long reference,Long action,Long actor,List<Long> recipients) {
        events.publishEvent(new ErrandEvent("errand:"+key,kind,e.getId(),reference,action,actor,List.copyOf(recipients)));
    }

    private boolean reserved(Errand e) {
        return holds.findByErrandId(e.getId()).filter(h->h.getState()==PointHoldState.RESERVED
                && h.getRequesterId().equals(e.getRequesterId()) && h.getAmount()==e.getPrice()
                && Objects.equals(h.getPerformerId(),e.getPerformerId())).isPresent();
    }
    private Stage stage(Errand e) {
        if(!e.isInProgress()) {
            try {return Stage.valueOf(e.getStatus());}catch(IllegalArgumentException error){throw conflict();}
        }
        return e.getWorkflowStatus()==null || e.getWorkflowStatus()==Stage.MATCHING?Stage.IN_PROGRESS:e.getWorkflowStatus();
    }
    private Errand locked(Long id) {return errands.findByIdForUpdate(id).orElseThrow(()->new BusinessException(ErrorCode.ERRAND_NOT_FOUND));}
    private Errand find(Long id) {return errands.findById(id).orElseThrow(()->new BusinessException(ErrorCode.ERRAND_NOT_FOUND));}
    private ErrandApplication application(Errand e,Long id) {return applications.findByIdAndErrand_Id(id,e.getId()).orElseThrow(()->new BusinessException(ErrorCode.ERRAND_APPLICATION_NOT_FOUND));}
    private ErrandAction action(Errand e,Long id) {return actions.findByIdAndErrand_Id(id,e.getId()).orElseThrow(()->new BusinessException(ErrorCode.ERRAND_ACTION_NOT_FOUND));}
    private ErrandAction current(Errand e) {return e.getCurrentActionId()==null?null:action(e,e.getCurrentActionId());}
    private Long counterparty(Errand e,ErrandAction a) {return e.getRequesterId().equals(a.getInitiatorId())?e.getPerformerId():e.getRequesterId();}
    private boolean isParty(Errand e,Long actor) {return e.getRequesterId().equals(actor)||Objects.equals(e.getPerformerId(),actor);}
    private void requireParty(Errand e,Long actor) {if(!isParty(e,actor))throw denied();}
    private void requireRead(Errand e,Long actor) {if(!isParty(e,actor)&&!isAdmin(actor))throw denied();}
    private boolean isAdmin(Long actor) {return users.findById(actor).map(u->u.getGrade()==UserGrade.ADMIN).orElse(false);}
    private void requireAdmin(Long actor) {if(!isAdmin(actor))throw denied();}
    private void requireNotReview(Errand e) {if(stage(e)==Stage.UNDER_REVIEW)throw new ErrandReviewRequiredException();}
    private Optional<ErrandOperationKey> receipt(Errand e,Long actor,Operation op,String key) {return keys.findByErrand_IdAndActorIdAndOperationAndRequestKey(e.getId(),actor,op,key);}
    private void saveKey(Errand e,Long actor,Operation op,String key,Long result) {keys.save(new ErrandOperationKey(e,actor,op,key,result));}
    private ApplicationResponse applicationResponse(ErrandApplication app) {return ApplicationResponse.from(app,users.findById(app.getApplicantId()).orElse(null));}
    private PageResponse<ApplicationResponse> applicationPage(Page<ApplicationListRow> page) {
        if (page.isEmpty()) return PageResponse.of(page, List.of());
        var applicantIds = page.getContent().stream().map(ApplicationListRow::getApplicantId).distinct().toList();
        var people = applications.findApplicantDisplays(applicantIds).stream()
                .collect(Collectors.toMap(display -> display.getId(), display -> display));
        return PageResponse.of(page, page.getContent().stream()
                .map(application -> ApplicationResponse.fromDisplay(application, people.get(application.getApplicantId())))
                .toList());
    }
    private Pageable page(int page,int size,String field,boolean descending) {
        if(page<0||size<1||size>100)throw invalid();
        return PageRequest.of(page,size,Sort.by(descending?Sort.Direction.DESC:Sort.Direction.ASC,field,"id"));
    }
    private Instant now() {return clock.instant().truncatedTo(ChronoUnit.MICROS);}
    private String key(UUID id) {if(id==null)throw invalid();return id.toString();}
    private String text(String raw,int max,boolean required) {
        if(raw!=null&&raw.length()>max)throw invalid();String value=raw==null?"":raw.strip();
        if(required&&value.isBlank())throw invalid();return value;
    }
    private BusinessException denied() {return new BusinessException(ErrorCode.ERRAND_ACCESS_DENIED);}
    private BusinessException conflict() {return new BusinessException(ErrorCode.ERRAND_STATE_CONFLICT);}
    private BusinessException invalid() {return new BusinessException(ErrorCode.VALIDATION_FAILED);}
}
