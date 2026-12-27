package com.foodview.account.security;

import com.foodview.account.controller.AdminAccountController;
import com.foodview.account.controller.AuthController;
import com.foodview.account.controller.NotificationController;
import com.foodview.account.enums.AccountRole;
import com.foodview.account.service.AdminAccountService;
import com.foodview.account.service.AuthService;
import com.foodview.account.service.NotificationService;
import com.foodview.account.vo.AccountVO;
import com.foodview.account.vo.CreatedAccountVO;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import com.foodview.common.exception.GlobalExceptionHandler;
import com.foodview.common.web.PingController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@WebMvcTest(controllers = {PingController.class, AuthController.class, AdminAccountController.class, NotificationController.class})
@Import({SecurityConfig.class, JwtService.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "foodview.jwt.secret=security-slice-test-secret-key-at-least-32-bytes",
        "foodview.jwt.expiration-days=7",
        "foodview.dev-login.enabled=false"
})
class SecurityFilterChainTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private AdminAccountService adminAccountService;

    @MockitoBean
    private NotificationService notificationService;

    @Test
    void publicPingIsAccessibleWithoutToken() throws Exception {
        mockMvc.perform(get("/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("up"));
    }

    @Test
    void protectedEndpointReturns401JsonEnvelopeWhenAnonymous() throws Exception {
        mockMvc.perform(get("/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.message").value("请先登录"))
                .andExpect(jsonPath("$.data").doesNotExist());

        mockMvc.perform(get("/notifications"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    void wechatLoginFailureReturnsStandardErrorEnvelopeForVisitorFallback() throws Exception {
        when(authService.wechatLogin(any()))
                .thenThrow(new BizException(ErrorCode.WECHAT_LOGIN_FAILED, "登录暂不可用"));

        mockMvc.perform(post("/auth/wechat-login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"bad_wx_code\"}"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value(1001))
                .andExpect(jsonPath("$.message").value("登录暂不可用"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void accountCreationChecksUsernameLengthAfterTrimming() throws Exception {
        String token = jwtService.issueToken(1L, AccountRole.OPERATOR).token();
        for (String username : new String[]{" x ", " ab ", "x".repeat(65)}) {
            mockMvc.perform(post("/admin/accounts")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"username":"%s","role":"SCHOOL_ADMIN","nickname":"校方"}
                                    """.formatted(username)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(400));
        }
        org.mockito.Mockito.verifyNoInteractions(adminAccountService);

        for (String username : new String[]{"abc", "x".repeat(64)}) {
            mockMvc.perform(post("/admin/accounts")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"username":" %s ","role":"SCHOOL_ADMIN","nickname":"校方"}
                                    """.formatted(username)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0));
            org.mockito.Mockito.verify(adminAccountService).createInternalAccount(eq(1L), any(),
                    org.mockito.ArgumentMatchers.argThat(dto -> username.equals(dto.username())));
        }
    }

    @Test
    void validJwtPassesAuthenticationAndMapsRoleForPreAuthorize() throws Exception {
        String studentToken = jwtService.issueToken(101L, AccountRole.STUDENT).token();
        when(authService.getCurrentAccount(eq(101L), any())).thenReturn(
                new AccountVO(101L, "STUDENT", "STUDENT", null, "食客小王", false, null, null, "ACTIVE")
        );

        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.nickname").value("食客小王"));

        // 学生角色调用运营接口 -> 返回 HTTP 403 统一信封
        mockMvc.perform(post("/admin/accounts")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"stall_u1\",\"role\":\"STALL_STAFF\",\"nickname\":\"窗口1\",\"boundCanteenId\":1,\"boundStallId\":1}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        // 运营角色携带有效 JWT 调用创建账号接口 -> 放行通过
        String operatorToken = jwtService.issueToken(1L, AccountRole.OPERATOR).token();
        when(adminAccountService.createInternalAccount(eq(1L), any(), any())).thenReturn(
                new CreatedAccountVO(new AccountVO(55L, "INTERNAL", "STALL_STAFF", "stall_u1", "窗口1", true, 1L, 1L, "ACTIVE"), "temporary")
        );
        mockMvc.perform(post("/admin/accounts")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"stall_u1\",\"role\":\"STALL_STAFF\",\"nickname\":\"窗口1\",\"boundCanteenId\":1,\"boundStallId\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(55))
                .andExpect(jsonPath("$.data.initialPassword").value("temporary"));

        // 账号启停同时支持 POST（微信小程序主调）与 PATCH（兼容保留），且非运营角色均在过滤层返 403
        when(adminAccountService.updateAccountStatus(eq(1L), any(), eq(55L), any())).thenReturn(
                new AccountVO(55L, "INTERNAL", "STALL_STAFF", "stall_u1", "窗口1", true, 1L, 1L, "DISABLED")
        );
        mockMvc.perform(post("/admin/accounts/55/status")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"INVALID\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        mockMvc.perform(post("/admin/accounts/55/status")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("DISABLED"));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/admin/accounts/55/status")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // 通知标读同时支持 POST（微信小程序主调）与 PATCH（兼容保留）
        mockMvc.perform(post("/notifications/88/read")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/notifications/88/read")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void devLoginEndpointIsNotRegisteredOutsideDevProfile() throws Exception {
        mockMvc.perform(post("/auth/dev-login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mockAccountKey\":\"student_demo\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));
    }

    @Test
    void rejectsOversizedPasswordsBeforeTheService() throws Exception {
        String token = jwtService.issueToken(1L, AccountRole.OPERATOR).token();
        String body = "{\"oldPassword\":\"placeholder\",\"newPassword\":\"%s\"}";
        for (String invalid : new String[]{"餐".repeat(24) + "a", "餐".repeat(25), "a".repeat(65), "a".repeat(7)}) {
            mockMvc.perform(post("/auth/change-password").header("Authorization", "Bearer " + token)
                            .contentType("application/json").content(body.formatted(invalid)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(400));
        }
        org.mockito.Mockito.verifyNoInteractions(authService);
        mockMvc.perform(post("/auth/change-password").header("Authorization", "Bearer " + token)
                        .contentType("application/json").content(body.formatted("餐".repeat(24))))
                .andExpect(status().isOk());
        org.mockito.Mockito.verify(authService).changePassword(eq(1L), any(), any());
    }

    @Test
    void unexposedActuatorEndpointReturns404InsteadOf401() throws Exception {
        for (String path : new String[]{"/actuator", "/actuator/", "/actuator/beans"}) {
            mockMvc.perform(get(path)).andExpect(status().isNotFound());
        }
        mockMvc.perform(get("/actuator/env"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));
    }

    @Test
    void invalidQueryAndPathParamTypesReturn400InsteadOf500() throws Exception {
        String studentToken = jwtService.issueToken(101L, AccountRole.STUDENT).token();
        mockMvc.perform(get("/notifications?page=invalid")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(post("/notifications/not-a-number/read")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/notifications/not-a-number/read")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void operatorOpsRoutesRequireOperatorRoleAtFilterLayer() throws Exception {
        mockMvc.perform(post("/ops/proposals/1/audit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        String studentToken = jwtService.issueToken(101L, AccountRole.STUDENT).token();
        mockMvc.perform(post("/ops/proposals/not-a-number/audit")
                        .header("Authorization", "Bearer " + studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        String canteenAdminToken = jwtService.issueToken(202L, AccountRole.CANTEEN_ADMIN).token();
        mockMvc.perform(post("/ops/reports/1/audit")
                        .header("Authorization", "Bearer " + canteenAdminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        String operatorToken = jwtService.issueToken(1L, AccountRole.OPERATOR).token();
        mockMvc.perform(post("/ops/proposals/1/audit")
                        .header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));
    }
}
