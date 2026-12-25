package com.foodview.account.dto;

import jakarta.validation.constraints.NotBlank;

public record InternalLoginDTO(
        @NotBlank(message = "用户名不能为空") String username,
        @NotBlank(message = "密码不能为空") String password
) {
}
