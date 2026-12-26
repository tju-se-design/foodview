package com.foodview.account.dto;

import com.foodview.account.enums.AccountRole;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record CreateInternalAccountDTO(
        @NotBlank(message = "用户名不能为空")
        @Size(min = 3, max = 64, message = "用户名长度需在 3 到 64 位之间") String username,
        @NotBlank(message = "初始密码不能为空")
        @Size(min = 8, max = 64, message = "初始密码长度需在 8 到 64 位之间") String initPassword,
        @NotNull(message = "角色不能为空") AccountRole role,
        @NotBlank(message = "昵称不能为空")
        @Size(max = 64, message = "昵称不能超过 64 字") String nickname,
        @Positive(message = "绑定食堂 ID 必须为正整数") Long boundCanteenId,
        @Positive(message = "绑定档口 ID 必须为正整数") Long boundStallId
) {
}
