package com.foodview.cocreation.service;

import com.foodview.account.enums.NotificationBizType;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.account.service.NotificationService;
import com.foodview.cocreation.entity.DishProposalEntity;
import com.foodview.cocreation.enums.ProposalDecision;
import com.foodview.cocreation.mapper.DishProposalMapper;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProposalReviewService {
    private final DishProposalMapper proposals;
    private final DataScopeChecker scope;
    private final NotificationService notifications;

    public ProposalReviewService(DishProposalMapper proposals, DataScopeChecker scope,
                                 NotificationService notifications) {
        this.proposals = proposals;
        this.scope = scope;
        this.notifications = notifications;
    }

    @Transactional(rollbackFor = Exception.class)
    public void audit(Long operatorId, String jti, Long proposalId, ProposalDecision decision, String rejectReason) {
        scope.assertOperator(operatorId, jti);
        if (decision == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "请选择审核结果");
        }
        String reason = null;
        if (decision == ProposalDecision.REJECTED) {
            reason = rejectReason == null ? "" : rejectReason.strip();
            if (reason.isEmpty() || reason.codePointCount(0, reason.length()) > 500) {
                throw new BizException(ErrorCode.INVALID_PARAM, "驳回理由须为 1 至 500 个字符");
            }
        }

        DishProposalEntity proposal = requireProposal(proposalId);
        // 由数据库裁决并发审核，只有实际完成状态变更的一方发送通知。
        if (proposals.auditPending(proposalId, operatorId, decision.name(), reason) != 1) {
            throw new BizException(ErrorCode.CONFLICT, "该建议已审核，请刷新后查看");
        }

        boolean approved = decision == ProposalDecision.APPROVED;
        String title = "新品建议「" + proposal.getProposedName() + "」" + (approved ? "已通过" : "已驳回");
        notifications.notify(proposal.getStudentId(), null, NotificationBizType.PROPOSAL_AUDITED,
                title, approved ? "你的新品建议已通过审核。" : reason);
    }

    private DishProposalEntity requireProposal(Long id) {
        try {
            DishProposalEntity proposal = proposals.selectById(id);
            if (proposal == null) {
                throw new BizException(ErrorCode.NOT_FOUND, "新品建议不存在");
            }
            return proposal;
        } catch (BadSqlGrammarException ex) {
            // V5 单独交付。仅将 MySQL 缺表错误映射为暂未启用，其他 SQL 异常照常抛出。
            if (ex.getSQLException().getErrorCode() == 1146) {
                throw new BizException(ErrorCode.NOT_IMPLEMENTED, "新品建议表尚未就绪，暂不能审核");
            }
            throw ex;
        }
    }
}
