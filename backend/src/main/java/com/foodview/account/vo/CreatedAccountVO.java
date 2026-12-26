package com.foodview.account.vo;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/** 仅创建响应可携带初始凭据，不写入通用 AccountVO。 */
public record CreatedAccountVO(@JsonUnwrapped AccountVO account, String initialPassword) {
    @Override
    public String toString() {
        return "CreatedAccountVO[id=" + account.id() + "]";
    }
}
