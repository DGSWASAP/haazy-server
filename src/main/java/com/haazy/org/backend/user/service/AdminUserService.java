package com.haazy.org.backend.user.service;

import com.haazy.org.backend.user.dto.AdminUserDto.CreateRequest;
import com.haazy.org.backend.user.dto.AdminUserDto.Response;
import com.haazy.org.backend.user.dto.AdminUserDto.UpdateRequest;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminUserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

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
                .name(request.name())
                .nickname(request.nickname())
                .grade(request.grade())
                .build();

        try {
            return Response.from(userRepository.saveAndFlush(user));
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
    }

    @Transactional(readOnly = true)
    public Response getByEmail(String email) {
        return Response.from(findUser(email));
    }

    @Transactional
    public Response update(String email, UpdateRequest request) {
        User user = findUser(email);
        user.update(request.name(), request.nickname(), request.grade());
        return Response.from(user);
    }

    @Transactional
    public void delete(String email, Long adminId) {
        User user = findUser(email);

        if (user.getId().equals(adminId)) {
            throw new BusinessException(ErrorCode.SELF_DELETION_NOT_ALLOWED);
        }

        userRepository.delete(user);
    }

    private User findUser(String email) {
        return userRepository.findByEmail(EmailNormalizer.normalize(email))
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    }

}
