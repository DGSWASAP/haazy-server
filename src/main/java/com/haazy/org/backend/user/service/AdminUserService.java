package com.haazy.org.backend.user.service;

import com.haazy.org.backend.chat.service.ChatAccountAnonymizer;
import com.haazy.org.backend.security.UserSecurityChanged;
import com.haazy.org.backend.user.dto.AdminUserDto.CreateRequest;
import com.haazy.org.backend.user.dto.AdminUserDto.Response;
import com.haazy.org.backend.user.dto.AdminUserDto.SearchResult;
import com.haazy.org.backend.user.dto.AdminUserDto.UpdateRequest;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.point.repository.ErrandPointHoldRepository;
import com.haazy.org.backend.point.entity.PointHoldState;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminUserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher events;
    private final ErrandPointHoldRepository pointHolds;
    private final ChatAccountAnonymizer chat;

    @Transactional
    public Response create(CreateRequest request) {
        if (PasswordPolicy.exceedsBcryptLimit(request.password())) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        String email = EmailNormalizer.normalize(request.email());
        if (userRepository.existsByEmail(email)) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }

        User user = User.builder()
                .email(email)
                .password(passwordEncoder.encode(request.password()))
                .name(request.name().strip())
                .nickname(request.nickname().strip())
                .grade(request.grade())
                .build();

        try {
            return Response.from(userRepository.saveAndFlush(user));
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
    }

    @Transactional(readOnly = true)
    public List<SearchResult> searchByEmail(String query) {
        String email = EmailNormalizer.normalize(query);
        if (email.length() < 2 || email.length() > 254) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        return userRepository.findTop20ByEmailContainingIgnoreCaseAndWithdrawnAtIsNullOrderByEmailAsc(email)
                .stream().map(SearchResult::from).toList();
    }

    @Transactional(readOnly = true)
    public Response getByEmail(String email) {
        return Response.from(userRepository.findByEmail(EmailNormalizer.normalize(email))
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND)));
    }

    @Transactional
    public Response update(String email, UpdateRequest request) {
        User user = findUserForUpdate(email);
        var previousGrade = user.getGrade();
        user.update(request.name(), request.nickname(), request.grade());
        if (user.getGrade() != previousGrade) {
            user.increaseSecurityVersion();
            events.publishEvent(new UserSecurityChanged(user.getId(), user.getSecurityVersion()));
        }
        return Response.from(user);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void delete(String email, Long adminId) {
        User user = findUserForUpdate(email);

        if (user.getId().equals(adminId)) {
            throw new BusinessException(ErrorCode.SELF_DELETION_NOT_ALLOWED);
        }

        if (pointHolds.activeForUser(user.getId(), PointHoldState.RESERVED) > 0) {
            throw new BusinessException(ErrorCode.USER_HAS_RESERVED_POINTS);
        }

        // As in withdrawal, read the latest room state under its lock after locking the account.
        chat.anonymize(user.getId(), EmailNormalizer.normalize(user.getEmail()), User.newWithdrawnEmail());
        userRepository.delete(user);
        events.publishEvent(new UserSecurityChanged(user.getId(), Long.MAX_VALUE));
    }

    private User findUserForUpdate(String email) {
        return userRepository.findByEmailForUpdate(EmailNormalizer.normalize(email))
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    }

}
