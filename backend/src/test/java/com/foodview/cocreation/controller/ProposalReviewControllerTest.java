package com.foodview.cocreation.controller;

import com.foodview.account.enums.AccountRole;
import com.foodview.account.enums.NotificationBizType;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.account.security.JwtService;
import com.foodview.account.security.SecurityConfig;
import com.foodview.account.service.NotificationService;
import com.foodview.cocreation.entity.DishProposalEntity;
import com.foodview.cocreation.mapper.DishProposalMapper;
import com.foodview.cocreation.service.ProposalReviewService;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import com.foodview.common.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.SQLException;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProposalReviewController.class)
@Import({SecurityConfig.class, JwtService.class, GlobalExceptionHandler.class, ProposalReviewService.class})
@TestPropertySource(properties = "foodview.jwt.secret=proposal-review-test-only-key-at-least-32-bytes")
class ProposalReviewControllerTest {
    private static final String APPROVE = "{\"decision\":\"APPROVED\"}";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JwtService tokens;
    @MockitoBean
    private DataScopeChecker scope;
    @MockitoBean
    private DishProposalMapper proposals;
    @MockitoBean
    private NotificationService notifications;

    private MockHttpServletRequestBuilder audit(long id, String body) {
        return post("/ops/proposals/{id}/audit", id).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletRequestBuilder asOperator(String body) {
        return audit(42, body).header("Authorization", "Bearer " + tokens.issueToken(7L, AccountRole.OPERATOR).token());
    }

    private void existingProposal() {
        DishProposalEntity proposal = new DishProposalEntity();
        proposal.setStudentId(12L);
        proposal.setProposedName("番茄牛腩");
        when(proposals.selectById(42L)).thenReturn(proposal);
    }

    @Test
    void approvalUsesOperatorAndSessionFromToken() throws Exception {
        var token = tokens.issueToken(7L, AccountRole.OPERATOR);
        existingProposal();
        when(proposals.auditPending(42L, 7L, "APPROVED", null)).thenReturn(1);

        mvc.perform(audit(42, APPROVE).header("Authorization", "Bearer " + token.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").doesNotExist());
        verify(scope).assertOperator(7L, token.jti());
        verify(notifications).notify(12L, null, NotificationBizType.PROPOSAL_AUDITED,
                "新品建议「番茄牛腩」已通过", "你的新品建议已通过审核。");
    }

    @Test
    void rejectionSendsReasonToStudent() throws Exception {
        existingProposal();
        when(proposals.auditPending(42L, 7L, "REJECTED", "已有同类菜品")).thenReturn(1);
        mvc.perform(asOperator("""
                {"decision":"REJECTED","rejectReason":" 已有同类菜品 "}
                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        verify(notifications).notify(12L, null, NotificationBizType.PROPOSAL_AUDITED,
                "新品建议「番茄牛腩」已驳回", "已有同类菜品");
    }

    @Test
    void anonymousCannotAudit() throws Exception {
        mvc.perform(audit(42, APPROVE))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
        verifyNoInteractions(scope, proposals, notifications);
    }

    @ParameterizedTest
    @EnumSource(value = AccountRole.class, mode = EnumSource.Mode.EXCLUDE, names = "OPERATOR")
    void onlyOperatorsCanAudit(AccountRole role) throws Exception {
        var token = tokens.issueToken(7L, role);
        mvc.perform(audit(42, APPROVE).header("Authorization", "Bearer " + token.token()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        verifyNoInteractions(scope, proposals, notifications);
    }

    @ParameterizedTest
    @CsvSource({
            "UNAUTHORIZED, 401, 401",
            "FORBIDDEN, 403, 403",
            "ACCOUNT_DISABLED, 403, 1003",
            "MUST_CHANGE_PASSWORD, 403, 1004"
    })
    void failedOperatorCheckStopsBeforeReadingProposal(ErrorCode error, int httpStatus, int code) throws Exception {
        var token = tokens.issueToken(7L, AccountRole.OPERATOR);
        when(scope.assertOperator(7L, token.jti())).thenThrow(new BizException(error));
        mvc.perform(audit(42, APPROVE).header("Authorization", "Bearer " + token.token()))
                .andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.code").value(code));
        verifyNoInteractions(proposals, notifications);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"decision\":null}", "{\"decision\":\"PENDING\"}",
            "{\"decision\":0}", "{\"decision\":1}", "{\"decision\":\"0\"}",
            "{\"decision\":\"REJECTED\"}", "{\"decision\":\"REJECTED\",\"rejectReason\":\"   \"}"})
    void invalidAuditIsRejectedBeforeReadingProposal(String body) throws Exception {
        mvc.perform(asOperator(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
        verifyNoInteractions(proposals, notifications);
    }

    @Test
    void invalidIdIsRejected() throws Exception {
        var token = tokens.issueToken(7L, AccountRole.OPERATOR);
        mvc.perform(audit(0, APPROVE).header("Authorization", "Bearer " + token.token()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
        verifyNoInteractions(proposals, notifications);
    }

    @Test
    void missingProposalReturns404() throws Exception {
        mvc.perform(asOperator(APPROVE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));
        verifyNoInteractions(notifications);
    }

    @Test
    void repeatAuditReturns409WithoutAnotherNotification() throws Exception {
        existingProposal();
        when(proposals.auditPending(42L, 7L, "APPROVED", null)).thenReturn(0);
        mvc.perform(asOperator(APPROVE))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(409));
        verifyNoInteractions(notifications);
    }

    @Test
    void auditIsUnavailableBeforeV5() throws Exception {
        when(proposals.selectById(42L)).thenThrow(new BadSqlGrammarException("select", "dish_proposal",
                new SQLException("Missing table", "42S02", 1146)));
        mvc.perform(asOperator(APPROVE))
                .andExpect(status().isNotImplemented())
                .andExpect(jsonPath("$.code").value(501));
        verifyNoInteractions(notifications);
    }
}
