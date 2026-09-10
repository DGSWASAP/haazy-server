package com.haazy.org.backend.user.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.haazy.org.backend.user.dto.UserDto.SignupRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class UserDtoValidationTest {

    private static Validator validator;

    @BeforeAll
    static void setUpValidator() {
        validator = Validation.buildDefaultValidatorFactory().getValidator();
    }

    @Test
    void signupPasswordAcceptsEnglishNumberAndSpecialCharacter() {
        SignupRequest request = new SignupRequest(
                "haazy", "password123!", "홍길동", "길동");

        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    void signupPasswordRejectsMissingRequiredCharacterType() {
        assertThat(passwordViolations("password!"))
                .as("숫자가 없는 비밀번호")
                .isNotZero();
        assertThat(passwordViolations("12345678!"))
                .as("영문이 없는 비밀번호")
                .isNotZero();
        assertThat(passwordViolations("password123"))
                .as("특수문자가 없는 비밀번호")
                .isNotZero();
    }

    @Test
    void signupRequiresGoogleToken() {
        assertThat(validator.validate(new SignupRequest("", "Password1!", "이름", "별명")))
                .anyMatch(v -> v.getPropertyPath().toString().equals("googleIdToken"));
        assertThat(validator.validate(new SignupRequest("a".repeat(8193), "Password1!", "이름", "별명")))
                .anyMatch(v -> v.getPropertyPath().toString().equals("googleIdToken"));
    }

    private int passwordViolations(String password) {
        SignupRequest request = new SignupRequest(
                "haazy", password, "홍길동", "길동");

        return (int) validator.validate(request).stream()
                .filter(violation -> violation.getPropertyPath().toString().equals("password"))
                .count();
    }
}
