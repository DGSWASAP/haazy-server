package com.haazy.org.backend.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.haazy.org.backend.chat.service.ChatAccountAnonymizer;
import com.haazy.org.backend.security.UserSecurityChanged;
import com.haazy.org.backend.user.dto.AdminUserDto.CreateRequest;
import com.haazy.org.backend.user.dto.AdminUserDto.Response;
import com.haazy.org.backend.user.dto.AdminUserDto.UpdateRequest;
import com.haazy.org.backend.user.entity.User;
import com.haazy.org.backend.user.entity.UserGrade;
import com.haazy.org.backend.exception.BusinessException;
import com.haazy.org.backend.exception.ErrorCode;
import com.haazy.org.backend.user.repository.UserRepository;
import com.haazy.org.backend.point.repository.ErrandPointHoldRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AdminUserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private ApplicationEventPublisher events;

    @Mock
    private ChatAccountAnonymizer chat;

    private PasswordEncoder passwordEncoder;
    private AdminUserService adminUserService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        adminUserService = new AdminUserService(userRepository, passwordEncoder, events,
                org.mockito.Mockito.mock(ErrandPointHoldRepository.class), chat);
    }

    @Test
    void createEncryptsPasswordAndSavesRequestedGrade() {
        CreateRequest request = new CreateRequest(
                " Managed@Example.COM ", "Password1!", "홍길동", "길동", UserGrade.SILVER);
        when(userRepository.existsByEmail("managed@example.com")).thenReturn(false);
        when(userRepository.saveAndFlush(any(User.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Response response = adminUserService.create(request);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(captor.capture());
        User savedUser = captor.getValue();
        assertThat(savedUser.getEmail()).isEqualTo("managed@example.com");
        assertThat(passwordEncoder.matches("Password1!", savedUser.getPassword())).isTrue();
        assertThat(response.grade()).isEqualTo("SILVER");
    }

    @Test
    void createRejectsPasswordLongerThan72Utf8Bytes() {
        String password = "Password1!" + "한".repeat(21);
        var request = new CreateRequest("managed@example.com", password, "이름", "별명", UserGrade.BRONZE);

        assertThatThrownBy(() -> adminUserService.create(request))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_FAILED));
        verifyNoInteractions(userRepository);
    }

    @Test
    void createRejectsDuplicateEmail() {
        CreateRequest request = new CreateRequest(
                "managed@example.com", "Password1!", "홍길동", "길동", UserGrade.BRONZE);
        when(userRepository.existsByEmail("managed@example.com")).thenReturn(true);

        assertThatThrownBy(() -> adminUserService.create(request))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.DUPLICATE_EMAIL));
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void getByEmailReturnsExistingUser() {
        User user = user(2L, "managed@example.com", UserGrade.SILVER);
        when(userRepository.findByEmail("managed@example.com")).thenReturn(Optional.of(user));

        Response response = adminUserService.getByEmail(" Managed@Example.COM ");

        assertThat(response.id()).isEqualTo(2L);
        assertThat(response.email()).isEqualTo("managed@example.com");
        assertThat(response.grade()).isEqualTo("SILVER");
    }

    @Test
    void getByEmailRejectsUnknownUser() {
        when(userRepository.findByEmail("unknown@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> adminUserService.getByEmail("unknown@example.com"))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.USER_NOT_FOUND));
    }

    @Test
    void updateChangesOnlyEditableFields() {
        User user = user(2L, "managed@example.com", UserGrade.BRONZE);
        when(userRepository.findByEmailForUpdate("managed@example.com")).thenReturn(Optional.of(user));

        Response response = adminUserService.update(
                " Managed@Example.COM ", new UpdateRequest(" 김관리 ", " 관리됨 ", UserGrade.GOLD));

        assertThat(response.email()).isEqualTo("managed@example.com");
        assertThat(response.name()).isEqualTo("김관리");
        assertThat(response.nickname()).isEqualTo("관리됨");
        assertThat(user.getSecurityVersion()).isEqualTo(1);
        verify(events).publishEvent(new UserSecurityChanged(user.getId(), 1));
        assertThat(response.grade()).isEqualTo("GOLD");
    }

    @Test
    void updateChangesOnlyProvidedFieldAndKeepsExistingValues() {
        User user = user(2L, "managed@example.com", UserGrade.SILVER);
        when(userRepository.findByEmailForUpdate("managed@example.com")).thenReturn(Optional.of(user));

        Response response = adminUserService.update(
                "managed@example.com", new UpdateRequest(null, "새 닉네임", null));

        assertThat(response.name()).isEqualTo("홍길동");
        assertThat(response.nickname()).isEqualTo("새 닉네임");
        assertThat(response.grade()).isEqualTo("SILVER");
    }

    @Test
    void downgradingAdminIncrementsExistingVersionAndPublishesNewVersion() {
        User user = user(2L, "managed@example.com", UserGrade.ADMIN);
        user.increaseSecurityVersion();
        when(userRepository.findByEmailForUpdate(user.getEmail())).thenReturn(Optional.of(user));

        adminUserService.update(user.getEmail(), new UpdateRequest(null, null, UserGrade.BRONZE));

        assertThat(user.getGrade()).isEqualTo(UserGrade.BRONZE);
        assertThat(user.getSecurityVersion()).isEqualTo(2);
        verify(events).publishEvent(new UserSecurityChanged(user.getId(), 2));
    }

    @Test
    void savingTheSameGradeKeepsVersionAndDoesNotPublishEvent() {
        User user = user(2L, "managed@example.com", UserGrade.SILVER);
        when(userRepository.findByEmailForUpdate(user.getEmail())).thenReturn(Optional.of(user));

        adminUserService.update(user.getEmail(), new UpdateRequest(null, null, UserGrade.SILVER));

        assertThat(user.getSecurityVersion()).isZero();
        verifyNoInteractions(events);
    }

    @Test
    void updateKeepsExistingValuesForBlankFields() {
        User user = user(2L, "managed@example.com", UserGrade.GOLD);
        when(userRepository.findByEmailForUpdate("managed@example.com")).thenReturn(Optional.of(user));

        Response response = adminUserService.update(
                "managed@example.com", new UpdateRequest("", "   ", null));

        assertThat(response.name()).isEqualTo("홍길동");
        assertThat(response.nickname()).isEqualTo("길동");
        assertThat(response.grade()).isEqualTo("GOLD");
    }

    @Test
    void updateRejectsUnknownUser() {
        when(userRepository.findByEmailForUpdate("unknown@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> adminUserService.update(
                "unknown@example.com", new UpdateRequest(" 김관리 ", " 관리됨 ", UserGrade.GOLD)))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.USER_NOT_FOUND));
    }

    @Test
    void deleteRemovesExistingUser() {
        User user = user(2L, "managed@example.com", UserGrade.BRONZE);
        when(userRepository.findByEmailForUpdate("managed@example.com")).thenReturn(Optional.of(user));

        adminUserService.delete(" Managed@Example.COM ", 1L);

        verify(userRepository).delete(user);
        verify(events).publishEvent(new UserSecurityChanged(user.getId(), Long.MAX_VALUE));
    }

    @Test
    void deleteRejectsAdminOwnAccount() {
        User admin = user(1L, "admin@example.com", UserGrade.ADMIN);
        when(userRepository.findByEmailForUpdate("admin@example.com")).thenReturn(Optional.of(admin));

        assertThatThrownBy(() -> adminUserService.delete(" ADMIN@example.com ", 1L))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.SELF_DELETION_NOT_ALLOWED));
        verify(userRepository, never()).delete(any());
    }

    @Test
    void deleteRejectsUnknownEmail() {
        when(userRepository.findByEmailForUpdate("unknown@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> adminUserService.delete("unknown@example.com", 1L))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.getErrorCode())
                                .isEqualTo(ErrorCode.USER_NOT_FOUND));
    }

    private User user(Long id, String email, UserGrade grade) {
        return User.builder()
                .id(id)
                .email(email)
                .password("encoded-password")
                .name("홍길동")
                .nickname("길동")
                .grade(grade)
                .build();
    }
}
