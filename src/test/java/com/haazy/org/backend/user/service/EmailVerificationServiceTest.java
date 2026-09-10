package com.haazy.org.backend.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.user.entity.EmailVerification;
import com.haazy.org.backend.user.repository.EmailVerificationRepository;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class EmailVerificationServiceTest {
    @Mock
    private EmailVerificationRepository repository;
    @Mock
    private JavaMailSender mailSender;

    private EmailVerificationService service;

    @BeforeEach
    void setUp() {
        service = new EmailVerificationService(repository, mailSender, new BCryptPasswordEncoder());
        ReflectionTestUtils.setField(service, "mailUsername", "sender@gmail.com");
        ReflectionTestUtils.setField(service, "mailPassword", "app-password");
        ReflectionTestUtils.setField(service, "mailFrom", "sender@gmail.com");
    }

    @Test
    void sendsSixDigitCodeThenConfirmsAndConsumesOneTimeToken() {
        when(repository.findByEmailForUpdate("person@gmail.com"))
                .thenReturn(Optional.empty());
        service.send("Person@Gmail.com");

        ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(mail.capture());
        var matcher = Pattern.compile("(\\d{6})").matcher(mail.getValue().getText());
        assertThat(matcher.find()).isTrue();
        String code = matcher.group(1);

        ArgumentCaptor<EmailVerification> verification = ArgumentCaptor.forClass(EmailVerification.class);
        verify(repository).save(verification.capture());
        when(repository.findByEmailForUpdate("person@gmail.com"))
                .thenReturn(Optional.of(verification.getValue()));

        var confirmed = service.confirm("person@gmail.com", code);
        assertThat(confirmed.verificationToken()).isNotBlank();
        assertThat(confirmed.expiresIn()).isEqualTo(900);

        service.consume("person@gmail.com", confirmed.verificationToken());
        verify(repository).delete(verification.getValue());
    }

    @Test
    void rejectsWrongCodeAndCountsAttempt() {
        EmailVerification verification = new EmailVerification("person@gmail.com");
        verification.issueCode(new BCryptPasswordEncoder().encode("123456"),
                java.time.LocalDateTime.now(), java.time.LocalDateTime.now().plusMinutes(10));
        when(repository.findByEmailForUpdate("person@gmail.com"))
                .thenReturn(Optional.of(verification));

        assertThatThrownBy(() -> service.confirm("person@gmail.com", "999999"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode())
                                .isEqualTo(ErrorCode.INVALID_EMAIL_VERIFICATION_CODE));
        assertThat(verification.getAttempts()).isEqualTo(1);
    }

    @Test
    void refusesToSendWhenMailAccountIsNotConfigured() {
        ReflectionTestUtils.setField(service, "mailPassword", "");
        assertThatThrownBy(() -> service.send("person@gmail.com"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode())
                                .isEqualTo(ErrorCode.EMAIL_AUTH_UNAVAILABLE));
    }
}
