package com.haazy.org.backend.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.user.entity.EmailVerification;
import com.haazy.org.backend.user.repository.EmailVerificationRepository;
import com.haazy.org.backend.user.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
class EmailVerificationServiceTest {
    @Mock
    private EmailVerificationRepository repository;
    @Mock
    private JavaMailSender mailSender;
    @Mock
    private UserRepository users;
    @Mock
    private PlatformTransactionManager transactionManager;
    @Mock
    private TransactionStatus transactionStatus;

    private EmailVerificationService service;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any())).thenReturn(transactionStatus);
        service = new EmailVerificationService(repository, users, mailSender, new BCryptPasswordEncoder(),
                new TransactionTemplate(transactionManager));
        ReflectionTestUtils.setField(service, "mailUsername", "sender@gmail.com");
        ReflectionTestUtils.setField(service, "mailPassword", "app-password");
        ReflectionTestUtils.setField(service, "mailFrom", "sender@gmail.com");
    }

    @Test
    void startsAndCommitsCodeTransactionBeforeSendingEmail() {
        when(repository.findByEmailForUpdate("person@gmail.com"))
                .thenReturn(Optional.empty());

        service.send("person@gmail.com");

        InOrder order = inOrder(transactionManager, repository, mailSender);
        order.verify(transactionManager).getTransaction(any());
        order.verify(repository).findByEmailForUpdate("person@gmail.com");
        order.verify(repository).save(any(EmailVerification.class));
        order.verify(transactionManager).commit(transactionStatus);
        order.verify(mailSender).send(any(SimpleMailMessage.class));
        verify(transactionManager, never()).rollback(transactionStatus);
    }

    @Test
    @ResourceLock(Resources.LOCALE)
    void sixDigitsMatchTheSignupFormEvenWithLocalizedNumberFormatting() {
        Locale original = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("ar-EG-u-nu-arab"));
            service.send("signup@example.invalid");
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, original);
        }

        var mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(mail.capture());
        assertThat(Pattern.compile("[0-9]{6}").matcher(mail.getValue().getText()).find()).isTrue();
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
        verify(transactionManager).commit(transactionStatus);
        verify(transactionManager, never()).rollback(transactionStatus);
    }

    @Test
    void fifthIncorrectAttemptDestroysTheCodeBeforeItsOriginalExpiry() {
        String email = "member@dgsw.hs.kr";
        var verification = new EmailVerification(email);
        var now = LocalDateTime.now();
        verification.issueCode(new BCryptPasswordEncoder().encode("123456"), now, now.plusMinutes(1));
        for (int attempt = 0; attempt < 4; attempt++) {
            verification.recordFailedAttempt();
        }
        when(repository.findByEmailForUpdate(email)).thenReturn(Optional.of(verification));

        assertThatThrownBy(() -> service.confirm(email, "999999"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_EMAIL_VERIFICATION_CODE));
        assertThat(verification.getAttempts()).isEqualTo(5);
        assertThat(verification.getCodeHash()).isEmpty();
        assertThat(verification.getCodeExpiresAt()).isBeforeOrEqualTo(LocalDateTime.now());

        assertThatThrownBy(() -> service.confirm(email, "123456"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_EMAIL_VERIFICATION_CODE));
        assertThat(verification.getSignupTokenHash()).isNull();
        verify(transactionManager, times(2)).commit(transactionStatus);
    }

    @Test
    void confirmDestroysAnExhaustedCodeLeftByAnOlderVersion() {
        String email = "member@dgsw.hs.kr";
        var verification = new EmailVerification(email);
        var now = LocalDateTime.now();
        verification.issueCode(new BCryptPasswordEncoder().encode("123456"), now, now.plusMinutes(1));
        for (int attempt = 0; attempt < 5; attempt++) {
            verification.recordFailedAttempt();
        }
        when(repository.findByEmailForUpdate(email)).thenReturn(Optional.of(verification));

        assertThatThrownBy(() -> service.confirm(email, "123456"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_EMAIL_VERIFICATION_CODE));
        assertThat(verification.getCodeHash()).isEmpty();
        assertThat(verification.getAttempts()).isEqualTo(5);
    }

    @Test
    void sendsThroughAnUnauthenticatedInternalRelayWithoutCredentials() {
        ReflectionTestUtils.setField(service, "smtpAuth", false);
        ReflectionTestUtils.setField(service, "mailUsername", "");
        ReflectionTestUtils.setField(service, "mailPassword", "");
        when(repository.findByEmailForUpdate("person@gmail.com")).thenReturn(Optional.empty());

        service.send("person@gmail.com");

        verify(mailSender).send(any(SimpleMailMessage.class));
    }

    @Test
    void aVerifiedEmailCodeCannotIssueAnotherSignupToken() {
        var verification = new EmailVerification("person@gmail.com");
        var now = java.time.LocalDateTime.now();
        verification.issueCode(new BCryptPasswordEncoder().encode("123456"), now, now.plusMinutes(1));
        when(repository.findByEmailForUpdate("person@gmail.com")).thenReturn(Optional.of(verification));

        service.confirm("person@gmail.com", "123456");
        String firstTokenHash = verification.getSignupTokenHash();
        assertThatThrownBy(() -> service.confirm("person@gmail.com", "123456"))
                .isInstanceOf(BusinessException.class);
        assertThat(verification.getSignupTokenHash()).isEqualTo(firstTokenHash);
    }

    @Test
    void resendDoesNotReplaceAValidSignupTokenAfterTheResendCooldown() {
        String email = "person@gmail.com";
        var verification = new EmailVerification(email);
        var now = LocalDateTime.now();
        verification.issueCode("old-code", now.minusMinutes(2), now.minusMinutes(1));
        verification.markVerified("signup-token-hash", now.plusMinutes(5));
        when(repository.findByEmailForUpdate(email)).thenReturn(Optional.of(verification));

        service.send(email);

        assertThat(verification.getSignupTokenHash()).isEqualTo("signup-token-hash");
        assertThat(verification.getVerifiedUntil()).isEqualTo(now.plusMinutes(5));
        verify(repository, never()).save(any(EmailVerification.class));
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void registeredEmailReturnsConflictWithoutSendingSignupMail() {
        String email = "person@gmail.com";
        when(users.existsByEmail(email)).thenReturn(true);
        ReflectionTestUtils.setField(service, "mailPassword", "");

        assertThatThrownBy(() -> service.send(email))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.DUPLICATE_EMAIL));

        verify(repository, never()).save(any(EmailVerification.class));
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void missingAndExpiredCodesUseTheSameErrorAsAnIncorrectCode() {
        var verification = new EmailVerification("expired@gmail.com");
        var now = LocalDateTime.now();
        verification.issueCode("expired-code", now.minusMinutes(2), now.minusMinutes(1));
        when(repository.findByEmailForUpdate("missing@gmail.com")).thenReturn(Optional.empty());
        when(repository.findByEmailForUpdate("expired@gmail.com")).thenReturn(Optional.of(verification));

        for (String email : java.util.List.of("missing@gmail.com", "expired@gmail.com")) {
            assertThatThrownBy(() -> service.confirm(email, "123456"))
                    .isInstanceOfSatisfying(BusinessException.class, error ->
                            assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_EMAIL_VERIFICATION_CODE));
        }
    }

    @Test
    void refusesToSendWhenMailAccountIsNotConfigured() {
        ReflectionTestUtils.setField(service, "mailPassword", "");
        assertThatThrownBy(() -> service.send("person@gmail.com"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode())
                                .isEqualTo(ErrorCode.EMAIL_AUTH_UNAVAILABLE));
    }

    @Test
    void restoresPreviousCodeAndRateLimitWhenEmailSendingFails() {
        LocalDateTime previousSentAt = LocalDateTime.now().minusMinutes(2);
        LocalDateTime previousExpiresAt = previousSentAt.plusMinutes(10);
        LocalDateTime previousVerifiedUntil = previousSentAt.plusMinutes(1);
        String previousCodeHash = new BCryptPasswordEncoder().encode("123456");
        EmailVerification verification = new EmailVerification("person@gmail.com");
        verification.issueCode(previousCodeHash, previousSentAt, previousExpiresAt);
        verification.recordFailedAttempt();
        verification.markVerified("previous-token-hash", previousVerifiedUntil);
        when(repository.findByEmailForUpdate("person@gmail.com"))
                .thenReturn(Optional.of(verification), Optional.of(verification));
        doThrow(new MailSendException("SMTP failure"))
                .when(mailSender).send(any(SimpleMailMessage.class));

        assertThatThrownBy(() -> service.send("person@gmail.com"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode())
                                .isEqualTo(ErrorCode.EMAIL_AUTH_UNAVAILABLE));

        assertThat(verification.getCodeHash()).isEqualTo(previousCodeHash);
        assertThat(verification.getCodeExpiresAt()).isEqualTo(previousExpiresAt);
        assertThat(verification.getAttempts()).isEqualTo(1);
        assertThat(verification.getLastSentAt()).isEqualTo(previousSentAt);
        assertThat(verification.getSignupTokenHash()).isEqualTo("previous-token-hash");
        assertThat(verification.getVerifiedUntil()).isEqualTo(previousVerifiedUntil);
        verify(repository, never()).delete(any());
        verify(transactionManager, times(2)).commit(transactionStatus);
    }

    @Test
    void removesNewVerificationWhenInitialEmailSendingFails() {
        AtomicReference<EmailVerification> stored = new AtomicReference<>();
        when(repository.findByEmailForUpdate("person@gmail.com"))
                .thenAnswer(invocation -> Optional.ofNullable(stored.get()));
        when(repository.save(any(EmailVerification.class))).thenAnswer(invocation -> {
            EmailVerification verification = invocation.getArgument(0);
            stored.set(verification);
            return verification;
        });
        doThrow(new MailSendException("SMTP failure"))
                .when(mailSender).send(any(SimpleMailMessage.class));

        assertThatThrownBy(() -> service.send("person@gmail.com"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode())
                                .isEqualTo(ErrorCode.EMAIL_AUTH_UNAVAILABLE));

        verify(repository).delete(stored.get());
        verify(transactionManager, times(2)).commit(transactionStatus);
    }
}
