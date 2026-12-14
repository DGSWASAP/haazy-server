package com.haazy.org.backend.errand.service;

import com.haazy.org.backend.errand.entity.ErrandWorkflowTypes.ActionStatus;
import com.haazy.org.backend.errand.repository.ErrandActionRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

@Service @RequiredArgsConstructor @Slf4j
public class ErrandReviewScanner {
    private final ErrandActionRepository actions;
    private final ErrandWorkflowService workflow;
    private final Clock clock;

    public int scanDue() {
        int changed=0;
        for(var action:actions.findDue(ActionStatus.PENDING,clock.instant(),PageRequest.of(0,100))) {
            try {if(workflow.escalateIfOverdue(action.getErrandId(),action.getId()))changed++;}
            catch (RuntimeException failure) {
                log.error("Unable to escalate errand action {} ({})", action.getId(), failure.getClass().getSimpleName());
            }
        }
        return changed;
    }
}
