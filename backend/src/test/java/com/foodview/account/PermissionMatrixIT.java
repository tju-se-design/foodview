package com.foodview.account;

import com.foodview.account.enums.AccountRole;
import com.foodview.account.enums.NotificationBizType;
import com.foodview.account.security.JwtService;
import com.foodview.account.service.NotificationService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.ClassUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * UC-NFR-02. Two students share a role but own different resources.
 * Optional domain tests run only when their controllers are present.
 */
@SpringBootTest(properties = "foodview.wechat.stub-enabled=true")
@Import(AccountFlywayIT.WechatFixture.class)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("it")
@Testcontainers
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PermissionMatrixIT {
    enum Actor {
        GUEST(0, null), AUTHOR(11, AccountRole.STUDENT), PEER(12, AccountRole.STUDENT),
        STAFF(13, AccountRole.STALL_STAFF), MANAGER(14, AccountRole.CANTEEN_ADMIN),
        SCHOOL(15, AccountRole.SCHOOL_ADMIN), OPERATOR(16, AccountRole.OPERATOR);

        final long id;
        final AccountRole role;

        Actor(long id, AccountRole role) {
            this.id = id;
            this.role = role;
        }
    }

    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4")
            .withDatabaseName("permission_it").withEnv("TZ", "Asia/Shanghai");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        AccountFlywayIT.configureDatabase(registry, mysql);
    }

    @Autowired
    private JdbcTemplate db;
    @Autowired
    private JwtService jwt;
    @Autowired
    private PasswordEncoder encoder;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper mapper;
    @Autowired
    private NotificationService notifications;

    @BeforeAll
    static void seed(@Autowired JdbcTemplate db) {
        for (Actor actor : Actor.values()) {
            if (actor != Actor.GUEST) {
                db.update("""
                        INSERT INTO account(id,account_type,role,nickname,bound_stall_id,bound_canteen_id)
                        VALUES (?,?,?,?,?,?)
                        """, actor.id, actor.role == AccountRole.STUDENT ? "STUDENT" : "INTERNAL",
                        actor.role.name(), actor.name(), actor == Actor.STAFF ? 1 : null,
                        actor == Actor.STAFF || actor == Actor.MANAGER ? 1 : null);
            }
        }
    }

    private String session(long id, AccountRole role) {
        return session(id, role, "H5");
    }

    private String session(long id, AccountRole role, String clientType) {
        var issued = jwt.issueToken(id, role);
        db.update("""
                INSERT INTO user_session(account_id,jti,client_type,issued_at,expired_at)
                VALUES (?,?,?,?,?)
                """, id, issued.jti(), clientType, issued.issuedAt(), issued.expiredAt());
        return "Bearer " + issued.token();
    }

    private MockHttpServletRequestBuilder as(Actor actor, MockHttpServletRequestBuilder request) {
        return actor == Actor.GUEST ? request : request.header("Authorization", session(actor.id, actor.role));
    }

    private void expect(MockHttpServletRequestBuilder request, int http, int code) throws Exception {
        mvc.perform(request).andExpect(status().is(http)).andExpect(jsonPath("$.code").value(code));
    }

    private MockHttpServletRequestBuilder json(String path, String body) {
        return post(path).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private JsonNode data(MockHttpServletRequestBuilder request) throws Exception {
        var result = mvc.perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        return mapper.readTree(result.andReturn().getResponse().getContentAsByteArray()).path("data");
    }

    @ParameterizedTest
    @EnumSource(Actor.class)
    void onlyPublicAccountFieldsAreReturnedToTheSessionOwner(Actor actor) throws Exception {
        if (actor == Actor.GUEST) {
            expect(get("/auth/me"), 401, 401);
            return;
        }
        JsonNode me = data(as(actor, get("/auth/me")));
        assertEquals(actor.id, me.path("id").asLong());
        assertEquals(actor.role.name(), me.path("role").asString());
        assertEquals(Set.of("id", "accountType", "role", "username", "nickname", "mustChangePassword",
                "boundCanteenId", "boundStallId", "status"), Set.copyOf(me.propertyNames()));
    }

    @ParameterizedTest
    @EnumSource(Actor.class)
    void sec02And12OnlyTheRecipientCanSeeOrMarkTheirNotification(Actor actor) throws Exception {
        // A fresh unread row per invocation catches writes made before a 403.
        int id = 1000 * (1 + actor.ordinal());
        db.update("""
                INSERT INTO notification(id,receiver_id,biz_type,title,content)
                VALUES (?,11,'TICKET_REPLIED','private','author only')
                """, id);
        String mark = "/notifications/" + id + "/read";
        if (actor == Actor.GUEST) {
            expect(get("/notifications"), 401, 401);
            expect(post(mark), 401, 401);
            expect(post("/reviews"), 401, 401);
            assertEquals(0, number("SELECT is_read FROM notification WHERE id=" + id));
            return;
        }
        boolean owner = actor == Actor.AUTHOR;
        JsonNode page = data(as(actor, get("/notifications")));
        assertEquals(Set.of("records", "total", "page", "size", "unreadCount"), Set.copyOf(page.propertyNames()));
        boolean found = false;
        for (JsonNode row : page.path("records")) {
            assertEquals(Set.of("id", "ticketId", "bizType", "title", "content", "isRead", "createdAt"),
                    Set.copyOf(row.propertyNames()));
            found |= row.path("id").asLong() == id;
        }
        assertEquals(owner, found);
        expect(as(actor, post(mark)), owner ? 200 : 403, owner ? 0 : 403);
        assertEquals(owner ? 1 : 0, number("SELECT is_read FROM notification WHERE id=" + id));
    }

    @ParameterizedTest
    @EnumSource(value = Actor.class, names = "OPERATOR", mode = EnumSource.Mode.EXCLUDE)
    void sec03RejectsBeforeBodyValidation(Actor actor) throws Exception {
        int denied = actor == Actor.GUEST ? 401 : 403;
        for (String path : List.of("/admin/accounts", "/ops/proposals/1/audit")) {
            expect(as(actor, json(path, "{")), denied, denied);
        }
    }

    @Test
    void sec12ReadStateIsSharedAcrossClientsButPrivateToTheRecipient() throws Exception {
        db.update("INSERT INTO account(id,account_type,role,nickname) VALUES (41,'STUDENT','STUDENT','recipient')");
        String h5 = session(41, AccountRole.STUDENT);
        String mini = session(41, AccountRole.STUDENT, "MP_WEIXIN");
        notifications.notify(41L, null, NotificationBizType.TICKET_REPLIED, "reply", "private");
        int id = number("SELECT id FROM notification WHERE receiver_id=41");
        String mark = "/notifications/" + id + "/read";

        expect(as(Actor.PEER, post(mark)), 403, 403);
        JsonNode unread = data(get("/notifications").param("isRead", "false").header("Authorization", h5));
        assertEquals(1, unread.path("total").asInt());
        assertEquals(1, unread.path("unreadCount").asInt());
        assertEquals(id, unread.path("records").get(0).path("id").asInt());

        expect(post(mark).header("Authorization", mini), 200, 0);
        expect(post(mark).header("Authorization", h5), 200, 0);
        JsonNode after = data(get("/notifications").param("isRead", "false").header("Authorization", h5));
        assertEquals(0, after.path("total").asInt(-1));
        assertEquals(0, after.path("unreadCount").asInt(-1));
        assertTrue(after.path("records").isArray() && after.path("records").isEmpty());
        JsonNode read = data(get("/notifications").param("isRead", "true").header("Authorization", mini));
        assertEquals(id, read.path("records").get(0).path("id").asInt());
        assertEquals(1, number("SELECT COUNT(*) FROM notification WHERE receiver_id=41 AND is_read=1"));
    }

    @Test
    void sec04And06DisableRevokesSessionsPermanently() throws Exception {
        String disable = "{\"status\":\"DISABLED\"}";
        for (long id : new long[]{Actor.OPERATOR.id, Actor.AUTHOR.id}) {
            expect(as(Actor.OPERATOR, json("/admin/accounts/" + id + "/status", disable)), 400, 400);
            assertEquals("ACTIVE", db.queryForObject("SELECT status FROM account WHERE id=?", String.class, id));
        }
        db.update("INSERT INTO account(id,account_type,role,nickname) VALUES (21,'INTERNAL','SCHOOL_ADMIN','status')");
        String old = session(21, AccountRole.SCHOOL_ADMIN);
        String path = "/admin/accounts/21/status";
        expect(as(Actor.OPERATOR, json(path, disable)), 200, 0);
        expect(get("/auth/me").header("Authorization", old), 403, 1003);
        assertEquals(0, number("SELECT COUNT(*) FROM user_session WHERE account_id=21 AND revoked_at IS NULL"));
        expect(as(Actor.OPERATOR, json(path, "{\"status\":\"ACTIVE\"}")), 200, 0);
        expect(get("/auth/me").header("Authorization", old), 401, 401);
    }

    @Test
    void sec05And14FirstLoginChecksUtf8LimitWithoutLosingSession() throws Exception {
        String original = UUID.randomUUID().toString();
        db.update("""
                INSERT INTO account(id,account_type,role,nickname,username,password_hash,must_change_password)
                VALUES (22,'INTERNAL','SCHOOL_ADMIN','first','first_login',?,1)
                """, encoder.encode(original));
        String auth = session(22, AccountRole.SCHOOL_ADMIN);
        String boundary = "餐".repeat(24);
        String change = "{\"oldPassword\":\"%s\",\"newPassword\":\"%s\"}";
        String path = "/auth/change-password";
        expect(get("/notifications").header("Authorization", auth), 403, 1004);
        expect(json(path, change.formatted("incorrect", boundary)).header("Authorization", auth), 401, 1002);
        expect(get("/auth/me").header("Authorization", auth), 200, 0);
        expect(json(path, change.formatted(original, boundary + "x")).header("Authorization", auth), 400, 400);
        assertEquals(1, number("SELECT must_change_password FROM account WHERE id=22"));
        expect(json(path, change.formatted(original, boundary)).header("Authorization", auth), 200, 0);
        assertEquals(0, number("SELECT must_change_password FROM account WHERE id=22"));
        expect(json("/auth/internal-login", "{\"username\":\"first_login\",\"password\":\"" + boundary + "\"}"), 200, 0);
    }

    @Test
    void sec13OnlyHealthIsPublicOutsideDev() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        for (String path : List.of("/actuator", "/actuator/", "/actuator/env", "/actuator/beans")) {
            expect(get(path), 404, 404);
        }
        expect(post("/auth/dev-login"), 404, 404);
    }

    @Test
    void notificationPreservesWholeUnicodeCodePointsInMysql() {
        String title = "🍚".repeat(120);
        String content = "🍲".repeat(500);
        notifications.notify(Actor.SCHOOL.id, null, NotificationBizType.PROPOSAL_AUDITED, title, content);
        notifications.notify(Actor.SCHOOL.id, null, NotificationBizType.PROPOSAL_AUDITED, title + "x", content + "y");
        assertEquals(List.of(title, "🍚".repeat(117) + "..."),
                db.queryForList("SELECT title FROM notification WHERE receiver_id=15 ORDER BY id", String.class));
        assertEquals(List.of(content, "🍲".repeat(497) + "..."),
                db.queryForList("SELECT content FROM notification WHERE receiver_id=15 ORDER BY id", String.class));
    }

    private int number(String sql) {
        return db.queryForObject(sql, Integer.class);
    }

    static boolean hasDish() {
        return ClassUtils.isPresent("com.foodview.dish.controller.DishController", PermissionMatrixIT.class.getClassLoader());
    }

    @Test
    @EnabledIf("hasDish")
    void sec01And07And08RequireRealV3AndCurrentAssignments() throws Exception {
        assertEquals(1, number("SELECT COUNT(*) FROM flyway_schema_history WHERE version='3' AND success=1"));
        db.update("INSERT INTO canteen(id,name) VALUES (1,'A'),(2,'B')");
        db.update("INSERT INTO stall(id,canteen_id,name) VALUES (1,1,'A'),(2,2,'B')");
        db.update("INSERT INTO dish_archive(id,dish_name,category) VALUES (1,'Rice','Rice')");
        db.update("INSERT INTO stall_dish(id,stall_id,dish_archive_id,price_cents) VALUES (1,1,1,500),(2,2,1,600)");
        expect(get("/stall-dishes/1"), 200, 0);
        JsonNode bands = data(get("/canteens/1")).path("priceBands");
        assertEquals(1, bands.size());
        assertEquals(500, bands.get(0).path("minPriceCents").asInt());
        assertEquals(999, bands.get(0).path("maxPriceCents").asInt());
        assertEquals(1, bands.get(0).path("count").asInt());
        String auth = session(Actor.STAFF.id, Actor.STAFF.role);
        String price = "{\"newPriceCents\":700}";
        String path = "/staff/stall-dishes/1/price";
        expect(post(path), 401, 401);
        expect(json(path, price).header("Authorization", auth), 200, 0);
        assertEquals(700, number("SELECT price_cents FROM stall_dish WHERE id=1"));
        assertEquals(1, number("SELECT version FROM stall_dish WHERE id=1"));
        assertEquals(1, number("""
                SELECT COUNT(*) FROM price_history WHERE stall_dish_id=1 AND operator_id=13
                AND old_price_cents=500 AND new_price_cents=700
                """));
        db.update("UPDATE account SET bound_canteen_id=2,bound_stall_id=2 WHERE id=13");
        expect(json(path, "{\"newPriceCents\":800}").header("Authorization", auth), 403, 1006);
        assertEquals(700, number("SELECT price_cents FROM stall_dish WHERE id=1"));
        assertEquals(1, number("SELECT COUNT(*) FROM price_history"));
        expect(json("/staff/stall-dishes/2/price", price).header("Authorization", auth), 200, 0);
        String hide = "{\"listingStatus\":\"OFF_SHELF\"}";
        expect(as(Actor.MANAGER, json("/admin/stall-dishes/2/listing", hide)), 403, 1006);
        expect(get("/stall-dishes/2"), 200, 0);
        expect(as(Actor.MANAGER, json("/admin/stall-dishes/1/listing", hide)), 200, 0);
        expect(get("/stall-dishes/1"), 404, 2003);
        JsonNode after = data(get("/canteens/1")).path("priceBands");
        assertTrue(after.isArray() && after.isEmpty());
    }

    @Test
    @EnabledIf("hasDish")
    void disabledStallAndRevokedSessionCannotChangeSupply() throws Exception {
        db.update("INSERT INTO canteen(id,name) VALUES (51,'Supply')");
        db.update("INSERT INTO stall(id,canteen_id,name) VALUES (51,51,'Supply')");
        db.update("INSERT INTO dish_archive(id,dish_name,category) VALUES (51,'Noodles','Test')");
        db.update("INSERT INTO stall_dish(id,stall_id,dish_archive_id,price_cents) VALUES (51,51,51,800)");
        db.update("""
                INSERT INTO account(id,account_type,role,nickname,bound_canteen_id,bound_stall_id)
                VALUES (51,'INTERNAL','STALL_STAFF','Supply',51,51)
                """);
        String staff = session(51, AccountRole.STALL_STAFF, "MP_WEIXIN");
        String path = "/staff/stall-dishes/51/supply";
        String soldOut = "{\"supplyStatus\":\"SOLD_OUT\"}";
        String available = "{\"supplyStatus\":\"AVAILABLE\"}";
        expect(json(path, soldOut).header("Authorization", staff), 200, 0);
        db.update("UPDATE stall SET status='INACTIVE' WHERE id=51");
        expect(json(path, available).header("Authorization", staff), 403, 403);
        db.update("UPDATE stall SET status='ACTIVE' WHERE id=51");
        String status = "/admin/accounts/51/status";
        expect(as(Actor.OPERATOR, json(status, "{\"status\":\"DISABLED\"}")), 200, 0);
        expect(json(path, available).header("Authorization", staff), 403, 1003);
        expect(as(Actor.OPERATOR, json(status, "{\"status\":\"ACTIVE\"}")), 200, 0);
        expect(json(path, available).header("Authorization", staff), 401, 401);
        assertEquals(1, number("SELECT COUNT(*) FROM stall_dish WHERE id=51 AND supply_status='SOLD_OUT' AND version=1"));
        expect(json(path, available).header("Authorization", session(51, AccountRole.STALL_STAFF)), 200, 0);
        assertEquals(1, number("SELECT COUNT(*) FROM stall_dish WHERE id=51 AND supply_status='AVAILABLE' AND version=2"));
    }

    @Test
    void ticketNotificationsKeepRecipientScopeAcrossPagesAndReadFilters() throws Exception {
        db.update("""
                INSERT INTO account(id,account_type,role,nickname)
                VALUES (52,'STUDENT','STUDENT','A'), (53,'STUDENT','STUDENT','B')
                """);
        notifications.notify(52L, 101L, NotificationBizType.TICKET_REPLIED, "reply", "first");
        notifications.notify(53L, 102L, NotificationBizType.TICKET_REPLIED, "reply", "private");
        notifications.notify(52L, 103L, NotificationBizType.TICKET_REJECTED, "rejected", "last");
        String owner = session(52, AccountRole.STUDENT);
        String path = "/notifications?size=1";
        JsonNode second = data(get(path + "&page=2").header("Authorization", owner));
        assertEquals(2, second.required("total").asInt());
        assertEquals(2, second.required("unreadCount").asInt());
        assertEquals(101, second.required("records").required(0).required("ticketId").asInt());
        long id = second.required("records").required(0).required("id").asLong();
        expect(post("/notifications/" + id + "/read").header("Authorization", owner), 200, 0);
        JsonNode read = data(get(path + "&isRead=true").header("Authorization", owner));
        assertEquals(1, read.required("total").asInt());
        assertEquals(1, read.required("unreadCount").asInt());
        assertEquals(101, read.required("records").required(0).required("ticketId").asInt());
        JsonNode unread = data(get(path + "&isRead=false").header("Authorization", owner));
        assertEquals(1, unread.required("total").asInt());
        assertEquals(103, unread.required("records").required(0).required("ticketId").asInt());
    }

    @Test
    void ticketNotificationJoinsCallingTransaction(@Autowired TransactionTemplate transaction) {
        String count = "SELECT COUNT(*) FROM notification WHERE receiver_id=12 AND ticket_id=104";
        assertEquals(0, number(count));
        transaction.executeWithoutResult(status -> {
            notifications.notify(12L, 104L, NotificationBizType.TICKET_REPLIED, "reply", "rollback");
            assertEquals(1, number(count));
            status.setRollbackOnly();
        });
        assertEquals(0, number(count));
    }

    static boolean hasReview() {
        return ClassUtils.isPresent("com.foodview.cocreation.controller.ProposalReviewController",
                PermissionMatrixIT.class.getClassLoader());
    }

    @Test
    @EnabledIf("hasReview")
    void staleOperatorSessionCannotAuditOrNotifyAfterRoleChange() throws Exception {
        prepareProposal(32, Actor.AUTHOR.id);
        db.update("INSERT INTO account(id,account_type,role,nickname) VALUES (42,'INTERNAL','OPERATOR','reviewer')");
        String old = session(42, AccountRole.OPERATOR);
        db.update("UPDATE account SET role='SCHOOL_ADMIN' WHERE id=42");
        int before = number("SELECT COUNT(*) FROM notification WHERE receiver_id=11");
        expect(json("/ops/proposals/32/audit", "{\"decision\":\"APPROVED\"}").header("Authorization", old), 403, 403);
        assertEquals(1, number("""
                SELECT COUNT(*) FROM dish_proposal WHERE id=32 AND review_status='PENDING'
                AND auditor_id IS NULL AND audited_at IS NULL
                """));
        assertEquals(before, number("SELECT COUNT(*) FROM notification WHERE receiver_id=11"));
    }

    @Test
    @Order(1) // Run before any mapper fixture can create dish_proposal.
    @EnabledIf("hasReview")
    void missingProposalTableReturns501WithoutNotification() throws Exception {
        assumeTrue(number("SELECT COUNT(*) FROM flyway_schema_history WHERE version='5'") == 0,
                "V5 installed, missing-table fallback no longer applies");
        assertEquals(0, number("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema=DATABASE() AND table_name='dish_proposal'
                """));
        int before = number("SELECT COUNT(*) FROM notification");
        expect(as(Actor.OPERATOR, json("/ops/proposals/31/audit", "{\"decision\":\"APPROVED\"}")), 501, 501);
        assertEquals(before, number("SELECT COUNT(*) FROM notification"));
    }

    private void prepareProposal(long id, long studentId) {
        // Before V5 exists this tests the mapper contract only, never a replacement migration.
        if (number("SELECT COUNT(*) FROM flyway_schema_history WHERE version='5'") == 0) {
            db.execute("""
                    CREATE TABLE IF NOT EXISTS dish_proposal (
                        id BIGINT PRIMARY KEY, student_id BIGINT NOT NULL, expected_stall_id BIGINT,
                        proposed_name VARCHAR(64), description VARCHAR(500), review_status VARCHAR(16),
                        reject_reason VARCHAR(500), auditor_id BIGINT, audited_at DATETIME,
                        created_at DATETIME DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME DEFAULT CURRENT_TIMESTAMP
                    )
                    """);
        }
        db.update("""
                INSERT INTO dish_proposal(id,student_id,proposed_name,description,review_status)
                VALUES (?,?,'Rice','Test','PENDING')
                """, id, studentId);
    }

    @Test
    @EnabledIf("hasReview")
    void proposalAuditAndNotificationCommitTogetherEvenUnderContention() throws Exception {
        prepareProposal(31, Actor.AUTHOR.id);
        String path = "/ops/proposals/31/audit";
        String body = "{\"decision\":\"REJECTED\",\"rejectReason\":\"重复\"}";
        String count = "SELECT COUNT(*) FROM notification WHERE receiver_id=11 AND biz_type='PROPOSAL_AUDITED'";
        db.execute("""
                ALTER TABLE notification ADD CONSTRAINT fixture_fail
                CHECK (biz_type <> 'PROPOSAL_AUDITED' OR receiver_id <> 11)
                """);
        try {
            expect(as(Actor.OPERATOR, json(path, body)), 500, 500);
            assertEquals(1, number("""
                    SELECT COUNT(*) FROM dish_proposal WHERE id=31 AND review_status='PENDING'
                    AND auditor_id IS NULL AND audited_at IS NULL AND reject_reason IS NULL
                    """));
            assertEquals(0, number(count));
        } finally {
            db.execute("ALTER TABLE notification DROP CHECK fixture_fail");
        }
        String operator = session(Actor.OPERATOR.id, Actor.OPERATOR.role);
        raceAudits(json(path, body).header("Authorization", operator),
                json(path, body).header("Authorization", operator));
        assertEquals(1, number("""
                SELECT COUNT(*) FROM dish_proposal WHERE id=31 AND review_status='REJECTED'
                AND auditor_id=16 AND audited_at IS NOT NULL AND reject_reason='重复'
                """));
        assertEquals(1, number(count));
    }

    @Test
    @EnabledIf("hasReview")
    void oppositeDecisionsPersistOnlyTheWinningOperatorAndNotification() throws Exception {
        db.update("""
                INSERT INTO account(id,account_type,role,nickname)
                VALUES (43,'STUDENT','STUDENT','submitter'),(44,'INTERNAL','OPERATOR','other')
                """);
        prepareProposal(33, 43);
        String path = "/ops/proposals/33/audit";
        int before = number("SELECT COUNT(*) FROM notification");
        boolean approved = raceAudits(
                as(Actor.OPERATOR, json(path, "{\"decision\":\"APPROVED\"}")),
                json(path, "{\"decision\":\"REJECTED\",\"rejectReason\":\" 重复 \"}")
                        .header("Authorization", session(44, AccountRole.OPERATOR)));
        var row = db.queryForMap("SELECT * FROM dish_proposal WHERE id=33 AND audited_at IS NOT NULL");
        assertEquals(approved ? Actor.OPERATOR.id : 44L, row.get("auditor_id"));
        assertEquals(approved ? "APPROVED" : "REJECTED", row.get("review_status"));
        assertEquals(approved ? null : "重复", row.get("reject_reason"));
        assertEquals(before + 1, number("SELECT COUNT(*) FROM notification"));
        var notice = db.queryForMap("""
                SELECT title,content FROM notification WHERE receiver_id=43
                AND biz_type='PROPOSAL_AUDITED' AND ticket_id IS NULL AND is_read=0
                """);
        assertEquals("新品建议「Rice」" + (approved ? "已通过" : "已驳回"), notice.get("title"));
        assertEquals(approved ? "你的新品建议已通过审核。" : "重复", notice.get("content"));
    }

    // True if the first request won. Compare the persisted result against the HTTP winner.
    private boolean raceAudits(MockHttpServletRequestBuilder first, MockHttpServletRequestBuilder second)
            throws Exception {
        var start = new CountDownLatch(1);
        var ready = new CountDownLatch(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var left = pool.submit(() -> auditWhenReady(first, ready, start));
            var right = pool.submit(() -> auditWhenReady(second, ready, start));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            var statuses = List.of(left.get(20, TimeUnit.SECONDS), right.get(20, TimeUnit.SECONDS));
            assertEquals(List.of(200, 409), statuses.stream().sorted().toList());
            return statuses.getFirst() == 200;
        }
    }

    private int auditWhenReady(MockHttpServletRequestBuilder request, CountDownLatch ready, CountDownLatch start)
            throws Exception {
        ready.countDown();
        assertTrue(start.await(10, TimeUnit.SECONDS));
        var result = mvc.perform(request);
        int http = result.andReturn().getResponse().getStatus();
        result.andExpect(jsonPath("$.code").value(http == 200 ? 0 : 409));
        return http;
    }
}
