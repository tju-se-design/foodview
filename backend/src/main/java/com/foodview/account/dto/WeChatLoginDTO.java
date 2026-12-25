package com.foodview.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record WeChatLoginDTO(
        @NotBlank(message = "微信授权 code 不能为空") String code,
        @Size(max = 64, message = "昵称不能超过 64 字") String nickname
) {
}
