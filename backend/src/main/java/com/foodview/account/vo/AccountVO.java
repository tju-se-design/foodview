package com.foodview.account.vo;

import com.foodview.account.entity.AccountEntity;

public record AccountVO(
        Long id,
        String accountType,
        String role,
        String username,
        String nickname,
        Boolean mustChangePassword,
        Long boundCanteenId,
        Long boundStallId,
        String status
) {
    public static AccountVO from(AccountEntity entity) {
        return new AccountVO(
                entity.getId(),
                entity.getAccountType(),
                entity.getRole(),
                entity.getUsername(),
                entity.getNickname(),
                Boolean.TRUE.equals(entity.getMustChangePassword()),
                entity.getBoundCanteenId(),
                entity.getBoundStallId(),
                entity.getStatus()
        );
    }
}
