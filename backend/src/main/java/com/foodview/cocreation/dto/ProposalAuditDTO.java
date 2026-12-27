package com.foodview.cocreation.dto;

import com.foodview.cocreation.enums.ProposalDecision;
import jakarta.validation.constraints.NotNull;

public record ProposalAuditDTO(
        @NotNull(message = "请选择审核结果") ProposalDecision decision,
        String rejectReason
) {
}
