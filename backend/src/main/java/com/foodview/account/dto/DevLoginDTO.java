package com.foodview.account.dto;

import jakarta.validation.constraints.NotBlank;

public record DevLoginDTO(
        @NotBlank(message = "测试账号标识不能为空") String mockAccountKey
) {
}
