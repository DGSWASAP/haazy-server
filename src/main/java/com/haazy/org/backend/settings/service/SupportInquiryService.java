package com.haazy.org.backend.settings.service;

import com.haazy.org.backend.exception.*;
import com.haazy.org.backend.settings.dto.SettingsDto.*;
import com.haazy.org.backend.settings.entity.SupportInquiry;
import com.haazy.org.backend.settings.repository.SupportInquiryRepository;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
public class SupportInquiryService {
  private final SupportInquiryRepository inquiries;
  private final UserRepository users;

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public Inquiry create(Long userId, InquiryRequest request) {
    users
        .findByIdForUpdate(userId)
        .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    String title = request.title().strip(), content = request.content().strip();
    if (title.isBlank() || content.isBlank())
      throw new BusinessException(ErrorCode.VALIDATION_FAILED);
    var existing = inquiries.findByUserIdAndRequestId(userId, request.requestId().toString());
    if (existing.isPresent()) {
      var i = existing.get();
      if (!i.getTitle().equals(title) || !i.getContent().equals(content))
        throw new BusinessException(ErrorCode.INQUIRY_REQUEST_CONFLICT);
      return Inquiry.from(i);
    }
    if (inquiries.countByUserIdAndCreatedAtAfter(userId, LocalDateTime.now().minusMinutes(10)) >= 5)
      throw new BusinessException(ErrorCode.INQUIRY_RATE_LIMITED);
    return Inquiry.from(
        inquiries.saveAndFlush(new SupportInquiry(userId, request.requestId(), title, content)));
  }

  @Transactional(readOnly = true)
  public InquiryPage mine(Long userId, int page, int size) {
    return result(inquiries.findByUserId(userId, paging(page, size)));
  }

  @Transactional(readOnly = true)
  public Inquiry own(Long userId, Long id) {
    return Inquiry.from(
        inquiries
            .findByIdAndUserId(id, userId)
            .orElseThrow(() -> new BusinessException(ErrorCode.INQUIRY_NOT_FOUND)));
  }

  @Transactional(readOnly = true)
  public InquiryPage all(Long actor, int page, int size) {
    admin(actor);
    return result(inquiries.findAll(paging(page, size)));
  }

  @Transactional(readOnly = true)
  public Inquiry detail(Long actor, Long id) {
    admin(actor);
    return Inquiry.from(find(id));
  }

  @Transactional
  public Inquiry process(Long actor, Long id, ProcessRequest request) {
    admin(actor);
    if (request.status() == null) throw new BusinessException(ErrorCode.VALIDATION_FAILED);
    String answer = request.answer() == null ? null : request.answer().strip();
    if (request.status() == SupportInquiry.Status.ANSWERED && (answer == null || answer.isBlank()))
      throw new BusinessException(ErrorCode.VALIDATION_FAILED);
    var inquiry = find(id);
    inquiry.process(request.status(), answer, actor);
    inquiries.flush();
    return Inquiry.from(inquiry);
  }

  private SupportInquiry find(Long id) {
    return inquiries
        .findById(id)
        .orElseThrow(() -> new BusinessException(ErrorCode.INQUIRY_NOT_FOUND));
  }

  private void admin(Long actor) {
    if (!users.findById(actor).map(u -> u.getGrade() == UserGrade.ADMIN).orElse(false))
      throw new BusinessException(ErrorCode.FORBIDDEN);
  }

  private Pageable paging(int page, int size) {
    if (page < 0 || size < 1 || size > 100)
      throw new BusinessException(ErrorCode.VALIDATION_FAILED);
    return PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
  }

  private InquiryPage result(Page<SupportInquiry> page) {
    return new InquiryPage(
        page.getContent().stream().map(Inquiry::from).toList(),
        page.getNumber(),
        page.getSize(),
        page.getTotalElements(),
        page.getTotalPages());
  }
}
