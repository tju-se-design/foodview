package com.foodview.account;

import com.foodview.account.enums.AccountRole;
import com.foodview.account.security.JwtService;
import com.foodview.cocreation.service.TrialExpiryJob;
import com.foodview.cocreation.service.TrialService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"foodview.wechat.stub-enabled=true", "foodview.trials.schedule=false"})
@Import(AccountFlywayIT.WechatFixture.class)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("it")
@Testcontainers
class TrialFlowIT {
    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4")
            .withDatabaseName("trial_it").withEnv("TZ", "Asia/Shanghai");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        AccountFlywayIT.configureDatabase(registry, mysql);
    }


    @Autowired JdbcTemplate db;
    @Autowired JwtService jwt;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired TrialService trials;
    private String admin;
    private String student;
    private LocalDateTime now;
    private static final String FEEDBACK = """
            {"tasteScore":5,"priceScore":4,"portionScore":3,"supplyScore":2,"hygieneScore":1,"wantPromote":false}
            """;

    @BeforeEach
    void seed() {
        for (var table : new String[]{"trial_feedback", "trial_supply", "stall_dish", "dish_archive",
                "stall", "canteen", "user_session", "account"}) {
            db.update("DELETE FROM " + table);
        }
        db.update("INSERT INTO canteen(id,name) VALUES (1,'A'),(2,'B')");
        db.update("INSERT INTO stall(id,canteen_id,name) VALUES (1,1,'A'),(2,2,'B')");
        db.update("INSERT INTO dish_archive(id,dish_name,category) VALUES (1,'Rice','Main')");
        db.update("INSERT INTO stall_dish(id,stall_id,dish_archive_id,price_cents) VALUES (1,1,1,500),(2,2,1,600)");
        admin = session(11, AccountRole.CANTEEN_ADMIN);
        student = session(12, AccountRole.STUDENT);
        now = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).withNano(0);
    }

    private String session(long id, AccountRole role) {
        db.update("INSERT INTO account(id,account_type,role,nickname,bound_canteen_id) VALUES (?,?,?,?,?)",
                id, role == AccountRole.STUDENT ? "STUDENT" : "INTERNAL", role.name(), "test" + id, role == AccountRole.STUDENT ? null : 1);
        var issued = jwt.issueToken(id, role);
        db.update("""
                INSERT INTO user_session(account_id,jti,client_type,issued_at,expired_at) VALUES (?,?,'H5',?,?)
                """, id, issued.jti(), issued.issuedAt(), issued.expiredAt());
        return "Bearer " + issued.token();
    }

    private void expect(MockHttpServletRequestBuilder request, int http, int code) throws Exception {
        mvc.perform(request).andExpect(status().is(http)).andExpect(jsonPath("$.code").value(code));
    }


    private MockHttpServletRequestBuilder send(String path, String token, String body) {
        return post("/trials" + path).contentType(MediaType.APPLICATION_JSON).content(body).header("Authorization", token);
    }

    private String form(int dish, int hour, int duration) {
        var start = now.plusHours(hour);
        var format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        return """
                {"stallDishId":%d,"startAt":"%s","endAt":"%s","description":"new"}
                """.formatted(dish, format.format(start), format.format(start.plusHours(duration)));
    }

    private long create(int hour) throws Exception {
        var result = mvc.perform(send("", admin, form(1, hour, 24))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS")).andReturn();
        return mapper.readTree(result.getResponse().getContentAsByteArray()).at("/data/trialId").asLong();
    }

    private String supply(int id) {
        return db.queryForObject("SELECT supply_status FROM stall_dish WHERE id=?", String.class, id);
    }

    @Test
    void scopeAndLimits() throws Exception {
        expect(send("", student, form(1, 0, 24)), 403, 403);
        expect(send("", admin, form(2, 0, 24)), 403, 1006);
        expect(send("", admin, form(1, 0, 23)), 400, 4003);
        expect(send("", admin, form(1, 0, 337)), 400, 4003);
        expect(send("", admin, form(1, -48, 24)), 409, 4006);
        db.update("UPDATE stall SET status='INACTIVE' WHERE id=1");
        expect(send("", admin, form(1, 0, 24)), 403, 403);
        assertEquals("AVAILABLE", supply(1));
    }

    @Test
    void feedbackAndManualEnd() throws Exception {
        var id = create(-1);
        assertEquals("TRIAL_LIMITED", supply(1));
        assertEquals("AVAILABLE", supply(2));
        mvc.perform(get("/trials/current?stallDishId=1").header("Authorization", student))
                .andExpect(jsonPath("$.data.acceptingFeedback").value(true));
        expect(send("", admin, form(1, 0, 24)), 409, 4004);
        String path = "/" + id + "/feedbacks";
        expect(send(path, admin, FEEDBACK), 403, 403);
        expect(send(path, student, "{}"), 400, 400);
        expect(send(path, student, FEEDBACK.replace("5", "6")), 400, 400);
        expect(send(path, student, FEEDBACK), 200, 0);
        expect(send(path, student, FEEDBACK), 409, 4005);
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM review", Integer.class));
        expect(send("/" + id + "/end", student, "{}"), 403, 403);
        db.update("UPDATE account SET bound_canteen_id=2 WHERE id=11");
        expect(send("/" + id + "/end", admin, "{}"), 403, 1006);
        db.update("UPDATE account SET bound_canteen_id=1 WHERE id=11");
        expect(send("/" + id + "/end", admin, "{}"), 200, 0);
        expect(send("/" + id + "/end", admin, "{}"), 409, 4006);
        expect(send(path, student, FEEDBACK), 409, 4006);
        assertEquals("OFF_SHELF", supply(1));
        assertEquals("AVAILABLE", supply(2));
        assertEquals(now.toLocalDate(), db.queryForObject("SELECT last_supplied_on FROM stall_dish WHERE id=1",
                java.time.LocalDate.class));
        var next = create(-1);
        trials.expire(id);
        assertEquals("TRIAL_LIMITED", supply(1));
        expect(send("/" + next + "/feedbacks", student, FEEDBACK), 200, 0);
        assertEquals(2, db.queryForObject("SELECT COUNT(DISTINCT trial_supply_id) FROM trial_feedback", Integer.class));
    }

    @Test
    void expiryAfterDisableAndMidnight() throws Exception {
        long id = create(1);
        expect(send("/" + id + "/feedbacks", student, FEEDBACK), 409, 4006);
        var end = now.toLocalDate().atStartOfDay();
        db.update("UPDATE trial_supply SET start_at=?,end_at=?", end.minusDays(1), end);
        db.update("UPDATE stall_dish SET limited_start_at=?,limited_end_at=?,last_supplied_on=NULL WHERE id=1",
                end.minusDays(1), end);
        db.update("UPDATE stall SET status='INACTIVE' WHERE id=1");
        expect(send("/" + id + "/feedbacks", student, FEEDBACK), 409, 4006);
        new TrialExpiryJob(trials).sweep();
        trials.expire(id);
        assertEquals("OFF_SHELF", supply(1));
        assertEquals("AVAILABLE", supply(2));
        assertEquals(end, db.queryForObject("SELECT ended_at FROM trial_supply", LocalDateTime.class));
        assertEquals(end.minusDays(1).toLocalDate(),
                db.queryForObject("SELECT last_supplied_on FROM stall_dish WHERE id=1", java.time.LocalDate.class));
    }

    @Test
    void staleSupplyWindowCannotBeRemoved() throws Exception {
        var id = create(-1);
        db.update("UPDATE stall_dish SET limited_end_at=DATE_ADD(limited_end_at, INTERVAL 1 HOUR) WHERE id=1");
        expect(send("/" + id + "/end", admin, "{}"), 409, 409);
        assertEquals("IN_PROGRESS", db.queryForObject("SELECT status FROM trial_supply", String.class));
        assertEquals("TRIAL_LIMITED", supply(1));
    }

    @Test
    void uniqueConflictRollsBackSupplyChange() throws Exception {
        create(-1);
        db.update("UPDATE stall_dish SET supply_status='AVAILABLE',limited_start_at=NULL,limited_end_at=NULL WHERE id=1");
        expect(send("", admin, form(1, -1, 24)), 409, 4004);
        assertEquals("AVAILABLE", supply(1));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM trial_supply", Integer.class));
    }

    @Test
    void rejectsInvalidDateAndLongText() throws Exception {
        var body = form(1, 0, 24);
        expect(send("", admin, body.replace(now.toLocalDate().toString(), "2027-02-30")), 400, 400);
        expect(send("", admin, body.replace("new", "菜".repeat(501))), 400, 400);
        expect(send("", admin, body.replace("new", "🍜".repeat(500))), 200, 0);
    }

    private void race(String path, String token, String body, int conflict) throws Exception {
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Integer> task = () -> {
                gate.await(10, TimeUnit.SECONDS);
                var result = mvc.perform(send(path, token, body)).andReturn();
                return mapper.readTree(result.getResponse().getContentAsByteArray()).get("code").asInt();
            };
            var first = pool.submit(task);
            var second = pool.submit(task);
            assertEquals(java.util.List.of(0, conflict), java.util.stream.Stream.of(
                    first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)).sorted().toList());
        }
    }

    @Test
    void concurrentRequestsHaveOneWinner() throws Exception {
        race("", admin, form(1, -1, 336), 4004);
        var id = db.queryForObject("SELECT id FROM trial_supply", Long.class);
        race("/" + id + "/feedbacks", student, FEEDBACK, 4005);
        race("/" + id + "/end", admin, "{}", 4006);
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM trial_feedback", Integer.class));
    }
}
