package com.foodview.account.dto;

import com.foodview.account.enums.AccountStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateAccountStatusDTO(
        @NotNull(message = "账号状态不能为空") AccountStatus status
) {
}
