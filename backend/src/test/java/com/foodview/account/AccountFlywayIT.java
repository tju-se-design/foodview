package com.foodview.account;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.foodview.account.entity.AccountEntity;
import com.foodview.account.entity.UserSessionEntity;
import com.foodview.account.enums.NotificationBizType;
import com.foodview.account.mapper.AccountMapper;
import com.foodview.account.mapper.UserSessionMapper;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.account.security.JwtService;
import com.foodview.account.service.NotificationService;
import com.foodview.account.service.StubWeChatAuthClient;
import com.foodview.account.service.WeChatAuthClient;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 依赖真实 MySQL 8.4 的空库 Flyway 迁移与鉴权闭环集成测试（Failsafe *IT 命名，与纯单测分层执行）。
 * 验证 TC-AUTH-01～05 的账号与鉴权部分、TC-AUTH-07、TC-NFR-03 及并发事务顺序。菜品写接口需 P2 联调。
 */
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
@ActiveProfiles("it")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestPropertySource(properties = {
        "foodview.wechat.stub-enabled=true",
        "foodview.bootstrap.operator-username=it_root_op",
        "foodview.bootstrap.operator-password=ItRootOp#2026",
        "foodview.bootstrap.operator-nickname=集成测试运营"
})
class AccountFlywayIT {

    @TestConfiguration
    static class WechatFixture {
        @Bean
        WeChatAuthClient testWechat() {
            return new StubWeChatAuthClient();
        }
    }

    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4")
            .withDatabaseName("foodview_it")
            .withEnv("TZ", "Asia/Shanghai");

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        configureDatabase(registry, mysql);
    }

    static void configureDatabase(DynamicPropertyRegistry registry, MySQLContainer mysql) {
        // 连接及迁移均使用本次测试容器，避免继承开发库设置。
        for (String prefix : List.of("spring.datasource.", "spring.flyway.")) {
            registry.add(prefix + "url", mysql::getJdbcUrl);
            registry.add(prefix + "password", mysql::getPassword);
        }
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.flyway.user", mysql::getUsername);
        String testKey = java.util.UUID.randomUUID().toString();
        registry.add("foodview.jwt.secret", () -> testKey);
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private AccountMapper accountMapper;

    @Autowired
    private UserSessionMapper userSessionMapper;

    @MockitoSpyBean
    private PasswordEncoder passwordEncoder;

    @MockitoSpyBean
    private JwtService jwtService;

    @MockitoSpyBean
    private DataScopeChecker dataScopeChecker;

    // V3 尚未合入时，仅在本次隔离容器中模拟 SDS §4.2.2 需要的列。
    @BeforeAll
    static void seedScope(@Autowired JdbcTemplate db) {
        if (db.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '3'", Integer.class) == 0) {
            db.execute("CREATE TABLE canteen (id BIGINT PRIMARY KEY, name VARCHAR(64) NOT NULL)");
            db.execute("CREATE TABLE stall (id BIGINT PRIMARY KEY, canteen_id BIGINT NOT NULL,"
                    + " name VARCHAR(64) NOT NULL, status VARCHAR(16) NOT NULL)");
        }
        // V3 creates the real tables without seed rows. Both schemas need the same scope fixtures.
        db.execute("INSERT INTO canteen (id, name) VALUES (1, '食堂甲'), (2, '食堂乙')");
        db.execute("""
                INSERT INTO stall (id, canteen_id, name, status) VALUES
                (1, 1, '档口甲', 'ACTIVE'), (2, 2, '档口乙', 'ACTIVE'), (3, 1, '停用档口', 'INACTIVE')
                """);
    }

    @AfterEach
    void resetSpies() {
        Mockito.reset(passwordEncoder, jwtService, dataScopeChecker);
    }

    @Test
    @Order(1)
    void fullAccountLifecycleAgainstRealMysqlAndFlywayV2() throws Exception {
        // 1. Actuator 健康检查公开、未暴露端点返回 404（TC-NFR-03）
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/env"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));

        // 2. 匿名访问受保护接口返回 401 统一信封（TC-AUTH-03）
        mockMvc.perform(get("/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        mockMvc.perform(post("/reviews")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/dishes/1/want-vote"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(401));

        mockMvc.perform(post("/auth/internal-login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"test\",\"password\":\"test\",\"clientType\":\"UNKNOWN\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400));

        // 3. 学生微信登录成功与失败降级（TC-AUTH-01 / TC-AUTH-02）
        MvcResult wxRes = mockMvc.perform(post("/auth/wechat-login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"it_wx_code_01\",\"nickname\":\"集测同学\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.account.role").value("STUDENT"))
                .andReturn();
        JsonNode wxData = objectMapper.readTree(wxRes.getResponse().getContentAsString()).path("data");
        String studentToken = wxData.path("token").asText();
        long studentId = wxData.path("account").path("id").asLong();

        mockMvc.perform(post("/auth/wechat-login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"fail\"}"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value(1001));

        // 4. 初始运营账号登录 + 首登强制改密拦截（403/1004）+ 改密（输错原密码 401/1002，正确改密清除 mustChangePassword）
        MvcResult opLoginRes = mockMvc.perform(post("/auth/internal-login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"it_root_op\",\"password\":\"ItRootOp#2026\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.account.role").value("OPERATOR"))
                .andExpect(jsonPath("$.data.account.mustChangePassword").value(true))
                .andReturn();
        String opToken = objectMapper.readTree(opLoginRes.getResponse().getContentAsString())
                .path("data").path("token").asText();

        mockMvc.perform(get("/notifications").header("Authorization", "Bearer " + opToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(1004));

        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + opToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mustChangePassword").value(true));

        mockMvc.perform(post("/auth/change-password")
                        .header("Authorization", "Bearer " + opToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"WrongOld#1\",\"newPassword\":\"ItRootOp#2027\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(1002));

        mockMvc.perform(post("/auth/change-password")
                        .header("Authorization", "Bearer " + opToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"ItRootOp#2026\",\"newPassword\":\"ItRootOp#2027\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + opToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mustChangePassword").value(false));

        mockMvc.perform(get("/notifications?page=invalid").header("Authorization", "Bearer " + opToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        // 内部账号状态接口拒绝学生账号 ID（§2.1），同时验证小程序主调 POST 与兼容 PATCH
        mockMvc.perform(post("/admin/accounts/" + studentId + "/status")
                        .header("Authorization", "Bearer " + opToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
        mockMvc.perform(patch("/admin/accounts/" + studentId + "/status")
                        .header("Authorization", "Bearer " + opToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk());

        // 5. 运营创建档口员工（缺范围 400、合法 200、重名 409）与停用即吊销会话（TC-AUTH-04 / TC-AUTH-05）
        mockMvc.perform(post("/admin/accounts")
                        .header("Authorization", "Bearer " + opToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"it_bad_staff\",\"role\":\"STALL_STAFF\",\"nickname\":\"缺档口\",\"boundCanteenId\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        for (String binding : List.of("99,1", "1,99", "1,2", "1,3")) {
            String[] ids = binding.split(",");
            mockMvc.perform(post("/admin/accounts").header("Authorization", "Bearer " + opToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"username":"it_invalid","nickname":"invalid","role":"STALL_STAFF",
                                     "boundCanteenId":%s,"boundStallId":%s}
                                    """.formatted(ids[0], ids[1])))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400));
        }
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM account WHERE username='it_invalid'", Integer.class));

        MvcResult staffCreateRes = mockMvc.perform(post("/admin/accounts")
                        .header("Authorization", "Bearer " + opToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"it_staff_01\",\"role\":\"STALL_STAFF\",\"nickname\":\"集测档口员工\",\"boundCanteenId\":1,\"boundStallId\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role").value("STALL_STAFF"))
                .andReturn();
        JsonNode staff = objectMapper.readTree(staffCreateRes.getResponse().getContentAsString()).path("data");
        long staffId = staff.path("id").asLong();
        String initial = staff.path("initialPassword").asText();
        assertTrue(initial.length() >= 16);
        assertTrue(passwordEncoder.matches(initial, accountMapper.selectById(staffId).getPasswordHash()));

        mockMvc.perform(post("/admin/accounts")
                        .header("Authorization", "Bearer " + opToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"it_staff_01\",\"role\":\"STALL_STAFF\",\"nickname\":\"重名\",\"boundCanteenId\":1,\"boundStallId\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(1005));

        MvcResult staffLoginRes = mockMvc.perform(post("/auth/internal-login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"it_staff_01\",\"password\":\"" + initial + "\",\"clientType\":\"MP_WEIXIN\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertEquals("MP_WEIXIN", sessionsOf(staffId).getFirst().getClientType());
        assertFalse(staffLoginRes.getResponse().getContentAsString().contains(initial));
        String staffToken = objectMapper.readTree(staffLoginRes.getResponse().getContentAsString())
                .path("data").path("token").asText();

        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.initialPassword").doesNotExist());

        jdbc.update("UPDATE user_session SET expired_at = '2001-01-01 00:00:00' WHERE account_id = ?", staffId);
        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value(401));
        jdbc.update("UPDATE user_session SET expired_at = DATE_ADD(issued_at, INTERVAL 7 DAY) WHERE account_id = ?", staffId);

        // 停用走 POST（小程序主调）、复启走 PATCH（兼容保留），两种 HTTP 方法均须一致生效
        mockMvc.perform(post("/admin/accounts/" + staffId + "/status")
                        .header("Authorization", "Bearer " + opToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(1003));

        mockMvc.perform(patch("/admin/accounts/" + staffId + "/status")
                        .header("Authorization", "Bearer " + opToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/notifications").header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));

        // 6. 站内通知契约 notify(...)、分页未读数、跨用户 403 与本人标已读（TC-AUTH-07）
        notificationService.notify(studentId, 9001L, NotificationBizType.TICKET_REPLIED, "集成测试通知", "反馈已回复");

        MvcResult notiListRes = mockMvc.perform(get("/notifications?page=1&size=10")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(1))
                .andReturn();
        long notiId = objectMapper.readTree(notiListRes.getResponse().getContentAsString())
                .path("data").path("records").get(0).path("id").asLong();

        // 通知标读同时验证 POST（小程序主调）与 PATCH（兼容保留）
        mockMvc.perform(post("/notifications/" + notiId + "/read")
                        .header("Authorization", "Bearer " + opToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));

        mockMvc.perform(post("/notifications/" + notiId + "/read")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // 幂等重复标读通过兼容 PATCH 也须返回 200/0 且未读数保持 0
        mockMvc.perform(patch("/notifications/" + notiId + "/read")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(get("/notifications?page=1&size=10")
                        .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(0));
    }

    @Test
    @Order(2)
    void deterministicConcurrencyInvariantsForLoginDisableChangePasswordAndWechat() throws Exception {
        String opToken = loginOperatorForConcurrentTest();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            // =========================================================================
            // 场景 A1：登录先取得行锁并签发会话，停用阻塞在 FOR UPDATE 后提交
            // =========================================================================
            JsonNode loginFirstCreated = createCanteenAdmin(opToken, "it_det_login_first");
            long loginFirstAccId = loginFirstCreated.path("id").asLong();
            String loginFirstPassword = loginFirstCreated.path("initialPassword").asText();
            CountDownLatch loginHoldsLock = new CountDownLatch(1);
            doAnswer(inv -> {
                Object issued = inv.callRealMethod();
                loginHoldsLock.countDown();
                Thread.sleep(200);
                return issued;
            }).when(jwtService).issueToken(eq(loginFirstAccId), any());

            Future<MvcResult> a1Login = pool.submit(() -> mockMvc.perform(post("/auth/internal-login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"it_det_login_first\",\"password\":\"" + loginFirstPassword + "\"}"))
                    .andReturn());
            Future<MvcResult> a1Disable = pool.submit(() -> {
                assertTrue(loginHoldsLock.await(5, TimeUnit.SECONDS));
                return mockMvc.perform(patch("/admin/accounts/" + loginFirstAccId + "/status")
                                .header("Authorization", "Bearer " + opToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"DISABLED\"}"))
                        .andReturn();
            });

            MvcResult a1LoginRes = a1Login.get(15, TimeUnit.SECONDS);
            MvcResult a1DisableRes = a1Disable.get(15, TimeUnit.SECONDS);
            assertStatusAndCode(a1LoginRes, 200, 0);
            assertStatusAndCode(a1DisableRes, 200, 0);

            String a1Token = objectMapper.readTree(a1LoginRes.getResponse().getContentAsString())
                    .path("data").path("token").asText();
            AccountEntity a1Acc = accountMapper.selectById(loginFirstAccId);
            assertEquals("DISABLED", a1Acc.getStatus());
            assertTrue(a1Acc.getMustChangePassword());
            List<UserSessionEntity> a1Sessions = sessionsOf(loginFirstAccId);
            assertEquals(1, a1Sessions.size());
            assertNotNull(a1Sessions.get(0).getRevokedAt(), "登录先提交的会话必须被随后的停用事务吊销");

            // 复启后，旧会话仍因 revoked_at 返回 401/401
            mockMvc.perform(patch("/admin/accounts/" + loginFirstAccId + "/status")
                            .header("Authorization", "Bearer " + opToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\":\"ACTIVE\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0));
            mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + a1Token))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(401));
            Mockito.reset(jwtService);

            // =========================================================================
            // 场景 A2：登录校验密码后暂停，停用先取得行锁提交 -> 登录必须返 403/1003 且 0 会话写入
            // =========================================================================
            JsonNode disableFirstCreated = createCanteenAdmin(opToken, "it_det_dis_first");
            long disableFirstAccId = disableFirstCreated.path("id").asLong();
            String disableFirstPassword = disableFirstCreated.path("initialPassword").asText();
            CountDownLatch a2PwdVerified = new CountDownLatch(1);
            CountDownLatch a2DisableDone = new CountDownLatch(1);
            doAnswer(inv -> {
                boolean matched = (Boolean) inv.callRealMethod();
                a2PwdVerified.countDown();
                assertTrue(a2DisableDone.await(5, TimeUnit.SECONDS));
                return matched;
            }).when(passwordEncoder).matches(eq(disableFirstPassword), any());

            Future<MvcResult> a2Login = pool.submit(() -> mockMvc.perform(post("/auth/internal-login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"it_det_dis_first\",\"password\":\"" + disableFirstPassword + "\"}"))
                    .andReturn());
            Future<MvcResult> a2Disable = pool.submit(() -> {
                assertTrue(a2PwdVerified.await(5, TimeUnit.SECONDS));
                MvcResult res = mockMvc.perform(patch("/admin/accounts/" + disableFirstAccId + "/status")
                                .header("Authorization", "Bearer " + opToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"DISABLED\"}"))
                        .andReturn();
                a2DisableDone.countDown();
                return res;
            });

            assertStatusAndCode(a2Disable.get(15, TimeUnit.SECONDS), 200, 0);
            assertStatusAndCode(a2Login.get(15, TimeUnit.SECONDS), 403, 1003);
            assertEquals("DISABLED", accountMapper.selectById(disableFirstAccId).getStatus());
            assertEquals(0, sessionsOf(disableFirstAccId).size(), "停用先提交时登录不得写入任何会话");
            Mockito.reset(passwordEncoder);

            // =========================================================================
            // 场景 B1（第 3 项核心）：旧密码登录完成校验后暂停 -> 改密提交 -> 旧密码登录返 401/1002 且不新增会话
            // =========================================================================
            JsonNode pwdFirstCreated = createCanteenAdmin(opToken, "it_det_pwd_first");
            long pwdFirstAccId = pwdFirstCreated.path("id").asLong();
            String pwdFirstPassword = pwdFirstCreated.path("initialPassword").asText();
            String b1ActiveToken = internalLoginAndGetToken("it_det_pwd_first", pwdFirstPassword);
            assertEquals(1, sessionsOf(pwdFirstAccId).size());

            CountDownLatch b1LoginVerified = new CountDownLatch(1);
            CountDownLatch b1ChangePwdDone = new CountDownLatch(1);
            AtomicReference<Thread> b1PausedThread = new AtomicReference<>();
            doAnswer(inv -> {
                boolean matched = (Boolean) inv.callRealMethod();
                if (Thread.currentThread() == b1PausedThread.get() && b1LoginVerified.getCount() > 0) {
                    b1LoginVerified.countDown();
                    assertTrue(b1ChangePwdDone.await(5, TimeUnit.SECONDS));
                }
                return matched;
            }).when(passwordEncoder).matches(eq(pwdFirstPassword), any());

            Future<MvcResult> b1OldLogin = pool.submit(() -> {
                b1PausedThread.set(Thread.currentThread());
                return mockMvc.perform(post("/auth/internal-login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"username\":\"it_det_pwd_first\",\"password\":\"" + pwdFirstPassword + "\"}"))
                        .andReturn();
            });
            Future<MvcResult> b1ChangePwd = pool.submit(() -> {
                assertTrue(b1LoginVerified.await(5, TimeUnit.SECONDS));
                MvcResult res = mockMvc.perform(post("/auth/change-password")
                                .header("Authorization", "Bearer " + b1ActiveToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"oldPassword\":\"" + pwdFirstPassword + "\",\"newPassword\":\"NewPwd#302\"}"))
                        .andReturn();
                b1ChangePwdDone.countDown();
                return res;
            });

            assertStatusAndCode(b1ChangePwd.get(15, TimeUnit.SECONDS), 200, 0);
            assertStatusAndCode(b1OldLogin.get(15, TimeUnit.SECONDS), 401, 1002);
            Mockito.reset(passwordEncoder);

            AccountEntity b1Acc = accountMapper.selectById(pwdFirstAccId);
            assertTrue(passwordEncoder.matches("NewPwd#302", b1Acc.getPasswordHash()), "密码摘要应已更新为新密码");
            assertFalse(b1Acc.getMustChangePassword(), "改密后 mustChangePassword 必须置为 false");
            assertEquals(1, sessionsOf(pwdFirstAccId).size(), "旧密码并发登录失败不得新增会话");

            // 新密码应能正常登录并新增 1 条会话
            String b1NewToken = internalLoginAndGetToken("it_det_pwd_first", "NewPwd#302");
            assertNotNull(b1NewToken);
            assertEquals(2, sessionsOf(pwdFirstAccId).size());

            // =========================================================================
            // 场景 B2（第 3 项反向顺序）：登录先取得行锁提交 -> 改密随后提交；区分既有会话与改密后新会话
            // =========================================================================
            JsonNode loginBeforePwdCreated = createCanteenAdmin(opToken, "it_det_login_b_pwd");
            long loginBeforePwdAccId = loginBeforePwdCreated.path("id").asLong();
            String loginBeforePwdPassword = loginBeforePwdCreated.path("initialPassword").asText();
            String b2ExistingToken = internalLoginAndGetToken("it_det_login_b_pwd", loginBeforePwdPassword);
            CountDownLatch b2LoginHoldsLock = new CountDownLatch(1);
            doAnswer(inv -> {
                Object issued = inv.callRealMethod();
                b2LoginHoldsLock.countDown();
                Thread.sleep(200);
                return issued;
            }).when(jwtService).issueToken(eq(loginBeforePwdAccId), any());

            Future<MvcResult> b2ConcurrentLogin = pool.submit(() -> mockMvc.perform(post("/auth/internal-login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"it_det_login_b_pwd\",\"password\":\"" + loginBeforePwdPassword + "\"}"))
                    .andReturn());
            Future<MvcResult> b2ChangePwd = pool.submit(() -> {
                assertTrue(b2LoginHoldsLock.await(5, TimeUnit.SECONDS));
                return mockMvc.perform(post("/auth/change-password")
                                .header("Authorization", "Bearer " + b2ExistingToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"oldPassword\":\"" + loginBeforePwdPassword + "\",\"newPassword\":\"NewPwd#402\"}"))
                        .andReturn();
            });

            MvcResult b2LoginRes = b2ConcurrentLogin.get(15, TimeUnit.SECONDS);
            MvcResult b2ChangePwdRes = b2ChangePwd.get(15, TimeUnit.SECONDS);
            assertStatusAndCode(b2LoginRes, 200, 0);
            assertStatusAndCode(b2ChangePwdRes, 200, 0);
            Mockito.reset(jwtService);

            String b2PreChangeToken = objectMapper.readTree(b2LoginRes.getResponse().getContentAsString())
                    .path("data").path("token").asText();
            AccountEntity b2Acc = accountMapper.selectById(loginBeforePwdAccId);
            assertTrue(passwordEncoder.matches("NewPwd#402", b2Acc.getPasswordHash()));
            assertFalse(b2Acc.getMustChangePassword());
            List<UserSessionEntity> b2PreSessions = sessionsOf(loginBeforePwdAccId);
            assertEquals(2, b2PreSessions.size());
            assertNull(b2PreSessions.get(0).getRevokedAt());
            assertNull(b2PreSessions.get(1).getRevokedAt());

            // 既有会话（改密前签发）可访问且观察到 mustChangePassword=false
            mockMvc.perform(get("/auth/me").header("Authorization", "Bearer " + b2PreChangeToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0))
                    .andExpect(jsonPath("$.data.mustChangePassword").value(false));
            // 改密后用旧密码再次登录必须拒绝（401/1002），会话数不变
            mockMvc.perform(post("/auth/internal-login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"it_det_login_b_pwd\",\"password\":\"" + loginBeforePwdPassword + "\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(1002));
            assertEquals(2, sessionsOf(loginBeforePwdAccId).size());
            // 改密后用新密码签发独立新会话
            String b2PostChangeToken = internalLoginAndGetToken("it_det_login_b_pwd", "NewPwd#402");
            assertNotEquals(b2PreChangeToken, b2PostChangeToken);
            assertEquals(3, sessionsOf(loginBeforePwdAccId).size());

            // =========================================================================
            // 场景 C1：改密先取得行锁提交 -> 停用随后提交（密码更新保留 + 终态 DISABLED + 会话吊销）
            // =========================================================================
            JsonNode c1Created = createCanteenAdmin(opToken, "it_det_chgpwd_first");
            long c1AccId = c1Created.path("id").asLong();
            String c1Password = c1Created.path("initialPassword").asText();
            String c1Token = internalLoginAndGetToken("it_det_chgpwd_first", c1Password);
            CountDownLatch c1ChgPwdHoldsLock = new CountDownLatch(1);
            doAnswer(inv -> {
                Object encoded = inv.callRealMethod();
                c1ChgPwdHoldsLock.countDown();
                Thread.sleep(200);
                return encoded;
            }).when(passwordEncoder).encode(eq("NextPwd#502"));

            Future<MvcResult> c1ChangePwd = pool.submit(() -> mockMvc.perform(post("/auth/change-password")
                            .header("Authorization", "Bearer " + c1Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"oldPassword\":\"" + c1Password + "\",\"newPassword\":\"NextPwd#502\"}"))
                    .andReturn());
            Future<MvcResult> c1Disable = pool.submit(() -> {
                assertTrue(c1ChgPwdHoldsLock.await(5, TimeUnit.SECONDS));
                return mockMvc.perform(patch("/admin/accounts/" + c1AccId + "/status")
                                .header("Authorization", "Bearer " + opToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"DISABLED\"}"))
                        .andReturn();
            });

            assertStatusAndCode(c1ChangePwd.get(15, TimeUnit.SECONDS), 200, 0);
            assertStatusAndCode(c1Disable.get(15, TimeUnit.SECONDS), 200, 0);
            Mockito.reset(passwordEncoder);

            AccountEntity c1Acc = accountMapper.selectById(c1AccId);
            assertEquals("DISABLED", c1Acc.getStatus());
            assertTrue(passwordEncoder.matches("NextPwd#502", c1Acc.getPasswordHash()));
            assertFalse(c1Acc.getMustChangePassword());
            List<UserSessionEntity> c1Sessions = sessionsOf(c1AccId);
            assertEquals(1, c1Sessions.size());
            assertNotNull(c1Sessions.get(0).getRevokedAt());

            // =========================================================================
            // 场景 C2：改密会话校验后暂停 -> 停用先提交 -> 改密必须返 403/1003 且密码与首登标记均未变更
            // =========================================================================
            JsonNode c2Created = createCanteenAdmin(opToken, "it_det_dis_b_chgpwd");
            long c2AccId = c2Created.path("id").asLong();
            String c2Password = c2Created.path("initialPassword").asText();
            String c2Token = internalLoginAndGetToken("it_det_dis_b_chgpwd", c2Password);
            CountDownLatch c2SessionChecked = new CountDownLatch(1);
            CountDownLatch c2DisableDone = new CountDownLatch(1);
            doAnswer(inv -> {
                Object acc = inv.callRealMethod();
                c2SessionChecked.countDown();
                assertTrue(c2DisableDone.await(5, TimeUnit.SECONDS));
                return acc;
            }).when(dataScopeChecker).requireActiveSessionAllowPasswordChange(eq(c2AccId), any());

            Future<MvcResult> c2ChangePwd = pool.submit(() -> mockMvc.perform(post("/auth/change-password")
                            .header("Authorization", "Bearer " + c2Token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"oldPassword\":\"" + c2Password + "\",\"newPassword\":\"NextPwd#602\"}"))
                    .andReturn());
            Future<MvcResult> c2Disable = pool.submit(() -> {
                assertTrue(c2SessionChecked.await(5, TimeUnit.SECONDS));
                MvcResult res = mockMvc.perform(patch("/admin/accounts/" + c2AccId + "/status")
                                .header("Authorization", "Bearer " + opToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"DISABLED\"}"))
                        .andReturn();
                c2DisableDone.countDown();
                return res;
            });

            assertStatusAndCode(c2Disable.get(15, TimeUnit.SECONDS), 200, 0);
            assertStatusAndCode(c2ChangePwd.get(15, TimeUnit.SECONDS), 403, 1003);
            Mockito.reset(dataScopeChecker);

            AccountEntity c2Acc = accountMapper.selectById(c2AccId);
            assertEquals("DISABLED", c2Acc.getStatus());
            assertTrue(passwordEncoder.matches(c2Password, c2Acc.getPasswordHash()), "停用先提交时密码不得被修改");
            assertTrue(c2Acc.getMustChangePassword(), "停用先提交时首登标记不得被清除");
            List<UserSessionEntity> c2Sessions = sessionsOf(c2AccId);
            assertEquals(1, c2Sessions.size());
            assertNotNull(c2Sessions.get(0).getRevokedAt());

            // =========================================================================
            // 场景 D：同一模拟微信身份并发首次登录 -> 双方 200/0、同 account.id、仅 1 条账号、2 条有效会话
            // =========================================================================
            String raceCode = "it_wx_concurrent_01";
            CountDownLatch wxGate = new CountDownLatch(1);
            List<Future<MvcResult>> wxFutures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                wxFutures.add(pool.submit(() -> {
                    wxGate.await(5, TimeUnit.SECONDS);
                    return mockMvc.perform(post("/auth/wechat-login")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"code\":\"" + raceCode + "\",\"nickname\":\"并发微信\"}"))
                            .andReturn();
                }));
            }
            wxGate.countDown();

            MvcResult wx1 = wxFutures.get(0).get(15, TimeUnit.SECONDS);
            MvcResult wx2 = wxFutures.get(1).get(15, TimeUnit.SECONDS);
            assertStatusAndCode(wx1, 200, 0);
            assertStatusAndCode(wx2, 200, 0);
            long id1 = objectMapper.readTree(wx1.getResponse().getContentAsString()).path("data").path("account").path("id").asLong();
            long id2 = objectMapper.readTree(wx2.getResponse().getContentAsString()).path("data").path("account").path("id").asLong();
            assertEquals(id1, id2);
            Long accCount = accountMapper.selectCount(
                    new LambdaQueryWrapper<AccountEntity>().eq(AccountEntity::getWechatOpenid, "dev_openid_" + raceCode)
            );
            assertEquals(1L, accCount);
            List<UserSessionEntity> wxSessions = sessionsOf(id1);
            assertEquals(2, wxSessions.size());
            assertNull(wxSessions.get(0).getRevokedAt());
            assertNull(wxSessions.get(1).getRevokedAt());
        } finally {
            pool.shutdownNow();
        }
    }

    private JsonNode createCanteenAdmin(String opToken, String username) throws Exception {
        MvcResult created = mockMvc.perform(post("/admin/accounts")
                        .header("Authorization", "Bearer " + opToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username
                                + "\",\"role\":\"CANTEEN_ADMIN\",\"nickname\":\"并发测试\",\"boundCanteenId\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        return objectMapper.readTree(created.getResponse().getContentAsString()).path("data");
    }

    private String internalLoginAndGetToken(String username, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/auth/internal-login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .path("data").path("token").asText();
    }

    @Test
    @Order(3)
    void failedResponseChecksDoNotPrintLoginData() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.getWriter().write("""
                {"code":0,"data":{"token":"synthetic-login-marker"}}
                """);
        MvcResult result = Mockito.mock(MvcResult.class);
        Mockito.when(result.getResponse()).thenReturn(response);

        AssertionError http = assertThrows(AssertionError.class, () -> assertStatusAndCode(result, 403, 0));
        AssertionError business = assertThrows(AssertionError.class, () -> assertStatusAndCode(result, 200, 1003));
        assertTrue(http.getMessage().contains("HTTP status"));
        assertTrue(business.getMessage().contains("Business code"));
        for (AssertionError failure : List.of(http, business)) {
            assertFalse(failure.getMessage().contains("synthetic-login-marker"));
        }
    }

    private void assertStatusAndCode(MvcResult result, int expectedHttpStatus, int expectedBizCode) throws Exception {
        assertEquals(expectedHttpStatus, result.getResponse().getStatus(), "HTTP status");
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        assertEquals(expectedBizCode, root.path("code").asInt(-1), "Business code");
    }

    private List<UserSessionEntity> sessionsOf(Long accountId) {
        return userSessionMapper.selectList(
                new LambdaQueryWrapper<UserSessionEntity>().eq(UserSessionEntity::getAccountId, accountId)
        );
    }

    private String loginOperatorForConcurrentTest() throws Exception {
        MvcResult firstTry = mockMvc.perform(post("/auth/internal-login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"it_root_op\",\"password\":\"ItRootOp#2027\"}"))
                .andReturn();
        if (firstTry.getResponse().getStatus() == 200) {
            return objectMapper.readTree(firstTry.getResponse().getContentAsString())
                    .path("data").path("token").asText();
        }
        MvcResult initTry = mockMvc.perform(post("/auth/internal-login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"it_root_op\",\"password\":\"ItRootOp#2026\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String token = objectMapper.readTree(initTry.getResponse().getContentAsString())
                .path("data").path("token").asText();
        mockMvc.perform(post("/auth/change-password")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"oldPassword\":\"ItRootOp#2026\",\"newPassword\":\"ItRootOp#2027\"}"))
                .andExpect(status().isOk());
        return token;
    }
}
