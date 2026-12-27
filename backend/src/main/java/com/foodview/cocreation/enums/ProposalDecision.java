package com.foodview.cocreation.enums;

import com.fasterxml.jackson.annotation.JsonCreator;

public enum ProposalDecision {
    APPROVED, REJECTED;

    // 只接受枚举名称，避免数字 0 被误当成审核通过。
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ProposalDecision fromJson(String value) {
        return valueOf(value);
    }
}
