package com.foodview.account.dto;

import com.foodview.account.security.PasswordPolicy;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;

public record ChangePasswordDTO(
        @NotBlank(message = "原密码不能为空") String oldPassword,
        @NotBlank(message = "新密码不能为空") String newPassword
) {
    @AssertTrue(message = PasswordPolicy.REQUIREMENTS)
    public boolean isNewPasswordValid() {
        return newPassword == null || PasswordPolicy.accepts(newPassword);
    }
}
