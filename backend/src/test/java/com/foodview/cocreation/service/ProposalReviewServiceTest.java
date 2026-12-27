package com.foodview.cocreation.service;

import com.foodview.account.enums.NotificationBizType;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.account.service.NotificationService;
import com.foodview.cocreation.entity.DishProposalEntity;
import com.foodview.cocreation.enums.ProposalDecision;
import com.foodview.cocreation.mapper.DishProposalMapper;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.BadSqlGrammarException;

import java.sql.SQLException;

import static com.foodview.cocreation.enums.ProposalDecision.APPROVED;
import static com.foodview.cocreation.enums.ProposalDecision.REJECTED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ProposalReviewServiceTest {
    private final DishProposalMapper proposals = mock(DishProposalMapper.class);
    private final DataScopeChecker scope = mock(DataScopeChecker.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final ProposalReviewService service = new ProposalReviewService(proposals, scope, notifications);

    private void existingProposal() {
        DishProposalEntity proposal = new DishProposalEntity();
        proposal.setStudentId(12L);
        proposal.setProposedName("番茄牛腩");
        when(proposals.selectById(42L)).thenReturn(proposal);
    }

    @Test
    void approvalClearsStaleReasonAndNotifiesAuthor() {
        existingProposal();
        when(proposals.auditPending(42L, 7L, "APPROVED", null)).thenReturn(1);
        service.audit(7L, "session", 42L, APPROVED, "旧理由");
        verify(scope).assertOperator(7L, "session");
        verify(notifications).notify(12L, null, NotificationBizType.PROPOSAL_AUDITED,
                "新品建议「番茄牛腩」已通过", "你的新品建议已通过审核。");
    }

    @ParameterizedTest
    @ValueSource(strings = {"菜", "🍜"})
    void rejectionStoresAndSendsTrimmedReasonAtCodePointLimit(String lastCharacter) {
        existingProposal();
        String reason = "菜".repeat(499) + lastCharacter;
        when(proposals.auditPending(42L, 7L, "REJECTED", reason)).thenReturn(1);
        service.audit(7L, "session", 42L, REJECTED, " " + reason + " ");
        verify(notifications).notify(12L, null, NotificationBizType.PROPOSAL_AUDITED,
                "新品建议「番茄牛腩」已驳回", reason);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "\t\n", "　"})
    void rejectionNeedsReason(String reason) {
        assertFailure(REJECTED, reason, ErrorCode.INVALID_PARAM);
        verifyNoInteractions(proposals);
    }

    @ParameterizedTest
    @ValueSource(strings = {"菜", "🍜"})
    void rejectsOversizedReason(String lastCharacter) {
        assertFailure(REJECTED, "菜".repeat(500) + lastCharacter, ErrorCode.INVALID_PARAM);
        verifyNoInteractions(proposals);
    }

    @Test
    void requiresDecision() {
        assertFailure(null, null, ErrorCode.INVALID_PARAM);
        verifyNoInteractions(proposals);
    }

    @Test
    void forbidsNonOperatorBeforeReadingProposal() {
        when(scope.assertOperator(7L, "session")).thenThrow(new BizException(ErrorCode.FORBIDDEN));
        assertFailure(APPROVED, null, ErrorCode.FORBIDDEN);
        verifyNoInteractions(proposals);
    }

    @Test
    void missingProposalReturnsNotFound() {
        assertFailure(APPROVED, null, ErrorCode.NOT_FOUND);
    }

    @Test
    void unexpectedSqlErrorsAreNotTreatedAsMissingTable() {
        when(proposals.selectById(42L)).thenThrow(new BadSqlGrammarException("select", "dish_proposal",
                new SQLException("Unknown column", "42S22", 1054)));
        assertThrows(BadSqlGrammarException.class,
                () -> service.audit(7L, "session", 42L, APPROVED, null));
        verifyNoInteractions(notifications);
    }

    @ParameterizedTest
    @EnumSource(ProposalDecision.class)
    void losingConcurrentAuditDoesNotNotify(ProposalDecision decision) {
        existingProposal();
        String reason = decision == REJECTED ? "已有同类菜品" : null;
        when(proposals.auditPending(42L, 7L, decision.name(), reason)).thenReturn(0);
        assertFailure(decision, reason, ErrorCode.CONFLICT);
        verify(proposals).auditPending(42L, 7L, decision.name(), reason);
    }

    private void assertFailure(ProposalDecision decision, String reason, ErrorCode expected) {
        BizException error = assertThrows(BizException.class,
                () -> service.audit(7L, "session", 42L, decision, reason));
        assertEquals(expected, error.getErrorCode());
        verifyNoInteractions(notifications);
    }
}
