package com.foodview.account.vo;

public record LoginVO(
        String token,
        String expiresAt,
        AccountVO account
) {
}
