package com.foodview.feedback.service;

import com.foodview.account.enums.AccountRole;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.account.security.JwtService;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import com.foodview.dish.service.DishService;
import com.foodview.feedback.dto.ReviewDTO;
import com.foodview.feedback.dto.ReviewDTO.ProblemType;
import com.foodview.feedback.mapper.FeedbackTicketMapper;
import com.foodview.feedback.mapper.ReviewMapper;
import com.foodview.feedback.mapper.TicketLogMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "foodview.wechat.stub-enabled=false")
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("it")
@Testcontainers
class ReviewServiceIT {

    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4")
            .withDatabaseName("feedback_it").withEnv("TZ", "UTC");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        for (String prefix : List.of("spring.datasource.", "spring.flyway.")) {
            registry.add(prefix + "url", mysql::getJdbcUrl);
            registry.add(prefix + "password", mysql::getPassword);
        }
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.flyway.user", mysql::getUsername);
        String secret = UUID.randomUUID().toString();
        registry.add("foodview.jwt.secret", () -> secret);
    }

    @Autowired private JdbcTemplate db;
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private JwtService jwt;
    @Autowired private ReviewSummaryService summaries;
    @Autowired private ReviewMapper reviews;
    @Autowired private FeedbackTicketMapper tickets;
    @Autowired private TicketLogMapper logs;
    @Autowired private DishService dishes;
    @Autowired private DataScopeChecker scope;
    @Autowired private PlatformTransactionManager transactions;

    private String author;
    private String peer;

    @BeforeEach
    void seed() {
        for (String table : List.of("ticket_log", "feedback_ticket", "review", "user_session", "account",
                "stall_dish", "dish_archive", "stall", "canteen")) {
            db.update("DELETE FROM " + table);
        }
        db.update("INSERT INTO account(id,account_type,role,nickname) VALUES (11,'STUDENT','STUDENT','食客甲'),"
                + "(12,'STUDENT','STUDENT','食客乙'),(13,'INTERNAL','STALL_STAFF','员工')");
        db.update("INSERT INTO canteen(id,name) VALUES (1,'一食堂')");
        db.update("INSERT INTO stall(id,canteen_id,name) VALUES (31,1,'甲档'),(32,1,'乙档')");
        db.update("INSERT INTO dish_archive(id,dish_name,category) VALUES (21,'黄焖鸡','米饭'),(22,'面条','面食')");
        db.update("INSERT INTO stall_dish(id,stall_id,dish_archive_id,price_cents) VALUES (41,31,21,1500),"
                + "(42,32,21,1600),(43,31,22,1000)");
        author = session(11, AccountRole.STUDENT).token();
        peer = session(12, AccountRole.STUDENT).token();
    }

    @Test
    void createsOneReviewTicketAndInitialLogWithServerOwnedIdentityAndScope() throws Exception {
        String body = body(41, 4, "PORTION_LESS", "HYGIENE")
                .replace("\"tasteScore\":4", "\"tasteScore\":5")
                .replace("\"portionScore\":4", "\"portionScore\":2")
                .replace("\"supplyScore\":4", "\"supplyScore\":3")
                .replace("\"hygieneScore\":4", "\"hygieneScore\":1")
                .replace("\"content\":", "\"studentId\":12,\"dishArchiveId\":22,\"stallId\":32,"
                        + "\"canteenId\":99,\"authorId\":12,\"content\":");
        JsonNode created = data(jsonPost(body).header("Authorization", bearer(author)));
        long reviewId = created.path("reviewId").asLong();
        long ticketId = created.path("ticketId").asLong();
        assertEquals("PENDING", created.path("ticketStatus").asString());
        assertTrue(created.path("submittedAt").asString().matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"));
        assertEquals(1, count("review"));
        assertEquals(1, count("feedback_ticket"));
        assertEquals(1, count("ticket_log"));
        var row = db.queryForMap("SELECT * FROM review WHERE id=?", reviewId);
        assertEquals(11L, row.get("student_id"));
        assertEquals(21L, row.get("dish_archive_id"));
        assertEquals("VISIBLE", row.get("visibility_status"));
        assertEquals(List.of(5, 4, 2, 3, 1), List.of("taste_score", "price_score", "portion_score", "supply_score", "hygiene_score")
                .stream().map(key -> ((Number) row.get(key)).intValue()).toList());
        var scores = summaries.summarizeArchive(21L);
        assertEquals(List.of(5, 4, 2, 3, 1), List.of(scores.taste(), scores.price(), scores.portion(), scores.supply(), scores.hygiene())
                .stream().map(BigDecimal::intValueExact).toList());
        var ticket = db.queryForMap("SELECT * FROM feedback_ticket WHERE id=?", ticketId);
        assertEquals(11L, ticket.get("author_id"));
        assertEquals(31L, ticket.get("stall_id"));
        assertEquals(1L, ticket.get("canteen_id"));
        assertEquals(0, ticket.get("version"));
        var log = db.queryForMap("SELECT * FROM ticket_log WHERE ticket_id=?", ticketId);
        assertNull(log.get("from_status"));
        assertEquals("PENDING", log.get("to_status"));
        assertEquals(11L, log.get("operator_id"));
        assertNull(log.get("internal_remark"));
        JsonNode page = data(get("/my/feedback-tickets").header("Authorization", bearer(author)));
        assertEquals(1, page.path("total").asInt());
        assertEquals("PENDING", page.path("records").get(0).path("status").asString());
        assertEquals(2, page.path("records").get(0).path("problemTypes").size());
        mvc.perform(get("/stall-dishes/42"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stallDishId").value(42))
                .andExpect(jsonPath("$.data.avgScores.taste").value(5))
                .andExpect(jsonPath("$.data.avgScores.hygiene").value(1));
        mvc.perform(get("/dishes/search").param("keyword", "黄焖鸡"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.records[0].avgScores.portion").value(2))
                .andExpect(jsonPath("$.data.records[1].avgScores.supply").value(3));
        assertEquals(0, count("review_image"));
        assertEquals(0, count("ticket_supervision"));
        assertEquals(0, count("content_report"));
    }

    @Test
    void reviewWithoutProblemsDoesNotCreateATicketAndStoresPlainText() throws Exception {
        var input = json.readTree(body(41, 5)).deepCopy();
        ((tools.jackson.databind.node.ObjectNode) input).put("content", "<script>alert('x')</script>😀");
        ((tools.jackson.databind.node.ObjectNode) input).remove("problemTypes");
        JsonNode created = data(jsonPost(json.writeValueAsString(input)).header("Authorization", bearer(author)));
        assertTrue(created.path("ticketId").isNull());
        assertTrue(created.path("ticketStatus").isNull());
        assertEquals(1, count("review"));
        assertEquals(0, count("feedback_ticket"));
        assertEquals(0, count("ticket_log"));
        JsonNode page = data(get("/stall-dishes/41/reviews"));
        assertEquals("<script>alert('x')</script>😀", page.path("records").get(0).path("content").asString());
    }

    @ParameterizedTest
    @CsvSource({"tasteScore,0", "priceScore,6", "portionScore,null", "supplyScore,1.5", "hygieneScore,-1",
            "tasteScore,2147483648", "priceScore,999999999999999999999", "portionScore,\"bad\""})
    void rejectsInvalidScoresWithoutWrites(String field, String value) throws Exception {
        String body = body(41, 4).replace("\"" + field + "\":4", "\"" + field + "\":" + value);
        expect(jsonPost(body).header("Authorization", bearer(author)), 400, 400);
        assertEmpty();
    }

    @Test
    void allFiveScoresAreRequired() throws Exception {
        for (String field : List.of("tasteScore", "priceScore", "portionScore", "supplyScore", "hygieneScore")) {
            String invalid = body(41, 4).replace("\"" + field + "\":4,", "");
            expect(jsonPost(invalid).header("Authorization", bearer(author)), 400, 400);
        }
        assertEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"[\"UNKNOWN\"]", "[null]", "\"HYGIENE\"", "[\"OTHER\"]"})
    void validatesProblemTypesAndRequiresAnExplanationForOther(String problems) throws Exception {
        String invalid = body(41, 4).replace("\"problemTypes\":[]", "\"problemTypes\":" + problems)
                .replace("\"content\":\"文字说明\"", "\"content\":\" \"");
        expect(jsonPost(invalid).header("Authorization", bearer(author)), 400, 400);
        assertEmpty();
    }

    @Test
    void acceptsAllProblemTypesAndCountsUnicodeCharactersNotUtf16Units() throws Exception {
        String content = "😀".repeat(1000);
        String body = body(41, 1, "FOREIGN_OBJECT", "PORTION_LESS", "PRICE_ABNORMAL", "LONG_QUEUE", "HYGIENE", "OTHER")
                .replace("文字说明", content);
        data(jsonPost(body).header("Authorization", bearer(author)));
        assertEquals(1, count("feedback_ticket"));
        assertEquals(1000, db.queryForObject("SELECT CHAR_LENGTH(content) FROM review", Integer.class));
        expect(jsonPost(body(42, 4).replace("文字说明", content + "😀"))
                .header("Authorization", bearer(author)), 400, 400);
        assertEquals(1, count("review"));
    }

    @Test
    void validatesIdsPagingAndStatus() throws Exception {
        for (String id : List.of("0", "-1", "null")) {
            expect(jsonPost(body(41, 4).replace("\"stallDishId\":41", "\"stallDishId\":" + id))
                    .header("Authorization", bearer(author)), 400, 400);
        }
        for (String path : List.of("/stall-dishes/0/reviews", "/stall-dishes/41/reviews?page=0",
                "/stall-dishes/41/reviews?size=101", "/my/feedback-tickets?status=UNKNOWN",
                "/my/feedback-tickets?size=-1", "/my/feedback-tickets?page=no")) {
            expect(get(path).header("Authorization", bearer(author)), 400, 400);
        }
        assertEmpty();
    }

    @Test
    void checksRoleAndLiveAccountSessionOnBothProtectedEndpoints() throws Exception {
        expect(jsonPost(body(41, 4)), 401, 401);
        expect(get("/my/feedback-tickets"), 401, 401);
        String staff = session(13, AccountRole.STALL_STAFF).token();
        expect(jsonPost(body(41, 4)).header("Authorization", bearer(staff)), 403, 403);
        expect(get("/my/feedback-tickets").header("Authorization", bearer(staff)), 403, 403);
        db.update("UPDATE account SET role='STALL_STAFF' WHERE id=11");
        expectProtected(author, 403, 403);
        db.update("UPDATE account SET role='STUDENT',status='DISABLED' WHERE id=11");
        expectProtected(author, 403, 1003);
        db.update("UPDATE account SET status='ACTIVE',must_change_password=1 WHERE id=11");
        expectProtected(author, 403, 1004);
        db.update("UPDATE account SET must_change_password=0 WHERE id=11");
        db.update("UPDATE user_session SET revoked_at=CURRENT_TIMESTAMP WHERE account_id=11");
        expectProtected(author, 401, 401);
        String expired = session(11, AccountRole.STUDENT).token();
        db.update("UPDATE user_session SET expired_at='2020-01-01' WHERE account_id=11");
        expectProtected(expired, 401, 401);
        assertEmpty();
    }

    @Test
    void unavailableDishIs404ButSameDaySoldOutIsReviewable() throws Exception {
        expect(jsonPost(body(999, 4)).header("Authorization", bearer(author)), 404, 2003);
        db.update("UPDATE stall_dish SET listing_status='OFF_SHELF' WHERE id=41");
        expect(jsonPost(body(41, 4)).header("Authorization", bearer(author)), 404, 2003);
        expect(get("/stall-dishes/41/reviews"), 404, 2003);
        db.update("UPDATE stall_dish SET listing_status='LISTED',supply_status='SOLD_OUT' WHERE id=41");
        db.update("UPDATE stall SET status='DISABLED' WHERE id=31");
        expect(jsonPost(body(41, 4)).header("Authorization", bearer(author)), 404, 2003);
        expect(get("/stall-dishes/41/reviews"), 404, 2003);
        assertEmpty();
        db.update("UPDATE stall SET status='ACTIVE' WHERE id=31");
        expect(jsonPost(body(41, 4, "HYGIENE")).header("Authorization", bearer(author)), 409, 409);
        var today = LocalDate.now(JwtService.APP_ZONE);
        db.update("UPDATE stall_dish SET last_supplied_on=? WHERE id=41", today.minusDays(1));
        expect(jsonPost(body(41, 4, "HYGIENE")).header("Authorization", bearer(author)), 409, 409);
        assertEmpty();
        assertNull(summaries.summarizeArchive(21L));
        db.update("UPDATE stall_dish SET last_supplied_on=? WHERE id=41", today);
        data(jsonPost(body(41, 4)).header("Authorization", bearer(author)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"REGULAR_LIMITED", "TRIAL_LIMITED"})
    void futureSupplyReturnsConflictOverHttpWithoutWrites(String supply) throws Exception {
        var start = LocalDate.now(JwtService.APP_ZONE).plusDays(3).atStartOfDay();
        db.update("UPDATE stall_dish SET supply_status=?,limited_start_at=?,limited_end_at=? WHERE id=41",
                supply, start, start.plusDays(1));

        expect(jsonPost(body(41, 1, "HYGIENE")).header("Authorization", bearer(author)), 409, 409);

        assertEmpty();
        assertNull(summaries.summarizeArchive(21L));
        assertEquals(0, data(get("/my/feedback-tickets").header("Authorization", bearer(author))).path("total").asInt());
    }

    @ParameterizedTest
    @CsvSource({
            "REGULAR_LIMITED,2026-12-30 13:00:00,2026-12-30 15:00:00",
            "REGULAR_LIMITED,2026-12-31 11:00:00,2026-12-31 13:00:00",
            "REGULAR_LIMITED,2026-12-29 11:00:00,2026-12-29 13:00:00",
            "REGULAR_LIMITED,2026-12-29 11:00:00,2026-12-30 00:00:00",
            "TRIAL_LIMITED,2026-12-30 13:00:00,2026-12-31 13:00:00",
            "TRIAL_LIMITED,2027-01-02 11:00:00,2027-01-03 13:00:00",
            "TRIAL_LIMITED,2026-12-28 11:00:00,2026-12-29 13:00:00",
            "TRIAL_LIMITED,2026-12-29 11:00:00,2026-12-30 00:00:00"
    })
    void rejectsUnsuppliedLimitedDishesWithoutChangingReviewsTicketsOrScores(String supply, String start, String end)
            throws Exception {
        data(jsonPost(body(42, 5)).header("Authorization", bearer(peer)));
        db.update("UPDATE stall_dish SET supply_status=?,limited_start_at=?,limited_end_at=? WHERE id=41",
                supply, start, end);
        var issued = session(11, AccountRole.STUDENT);
        var service = serviceAt("2026-12-30T04:00:00Z");
        var dto = new ReviewDTO(41L, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE,
                "尚未供应", List.of(ProblemType.HYGIENE));
        var tx = new TransactionTemplate(transactions);

        var error = assertThrows(BizException.class,
                () -> tx.executeWithoutResult(_ -> service.createReview(11L, issued.jti(), dto)));

        assertEquals(ErrorCode.CONFLICT, error.getErrorCode());
        assertEquals(1, count("review"));
        assertEquals(0, count("feedback_ticket"));
        assertEquals(0, count("ticket_log"));
        assertScore(21L, "5.0000");
        mvc.perform(get("/stall-dishes/41"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.avgScores.taste").value(5));
        mvc.perform(get("/dishes/search").param("keyword", "黄焖鸡"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.records[0].avgScores.taste").value(5));
        assertEquals(0, data(get("/stall-dishes/41/reviews")).path("total").asInt());
    }

    @ParameterizedTest
    @CsvSource({
            "REGULAR_LIMITED,2026-12-30 11:00:00,2026-12-30 13:00:00",
            "REGULAR_LIMITED,2026-12-30 12:00:00,2026-12-30 13:00:00",
            "REGULAR_LIMITED,2026-12-30 11:00:00,2026-12-30 12:00:00",
            "REGULAR_LIMITED,2026-12-29 23:00:00,2026-12-30 00:00:01",
            "TRIAL_LIMITED,2026-12-29 11:00:00,2026-12-31 13:00:00",
            "TRIAL_LIMITED,2026-12-30 12:00:00,2026-12-31 13:00:00",
            "TRIAL_LIMITED,2026-12-29 11:00:00,2026-12-30 12:00:00",
            "TRIAL_LIMITED,2026-12-29 11:00:00,2026-12-30 00:00:01"
    })
    void acceptsLimitedDishesSuppliedTodayUsingShanghaiTime(String supply, String start, String end) {
        db.update("UPDATE stall_dish SET supply_status=?,limited_start_at=?,limited_end_at=? WHERE id=41",
                supply, start, end);
        var issued = session(11, AccountRole.STUDENT);
        var service = serviceAt("2026-12-30T04:00:00Z");
        var dto = new ReviewDTO(41L, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE,
                "今日已供应", List.of(ProblemType.HYGIENE));

        new TransactionTemplate(transactions).executeWithoutResult(_ -> service.createReview(11L, issued.jti(), dto));

        assertEquals(1, count("review"));
        assertEquals(1, count("feedback_ticket"));
        assertEquals(1, count("ticket_log"));
        assertEquals("2026-12-30", db.queryForObject("SELECT DATE_FORMAT(review_date,'%Y-%m-%d') FROM review", String.class));
        assertScore(21L, "1.0000");
    }

    @Test
    void sequentialDuplicatesAre409AndAnotherStallIsIndependent() throws Exception {
        data(jsonPost(body(41, 4, "PORTION_LESS")).header("Authorization", bearer(author)));
        expect(jsonPost(body(41, 1, "HYGIENE")).header("Authorization", bearer(author)), 409, 3001);
        data(jsonPost(body(42, 2, "HYGIENE")).header("Authorization", bearer(author)));
        assertEquals(2, count("review"));
        assertEquals(2, count("feedback_ticket"));
        assertEquals(2, count("ticket_log"));
        assertScore(21L, "3.0000");
    }

    @Test
    void concurrentDuplicatesCommitExactlyOneReviewTicketAndLog() throws Exception {
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var left = pool.submit(() -> raceReview(ready, start));
            var right = pool.submit(() -> raceReview(ready, start));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            assertEquals(List.of(200, 409), List.of(left.get(20, TimeUnit.SECONDS), right.get(20, TimeUnit.SECONDS))
                    .stream().sorted().toList());
        }
        assertEquals(1, count("review"));
        assertEquals(1, count("feedback_ticket"));
        assertEquals(1, count("ticket_log"));
        assertScore(21L, "4.0000");
    }

    @ParameterizedTest
    @ValueSource(strings = {"feedback_ticket", "ticket_log"})
    void downstreamDatabaseFailureRollsBackEverything(String table) throws Exception {
        String column = table.equals("feedback_ticket") ? "author_id" : "operator_id";
        db.execute("ALTER TABLE " + table + " ADD CONSTRAINT fixture_fail CHECK (" + column + " < 0)");
        try {
            expect(jsonPost(body(41, 4, "HYGIENE")).header("Authorization", bearer(author)), 500, 500);
            assertEmpty();
            assertNull(summaries.summarizeArchive(21L));
        } finally {
            db.execute("ALTER TABLE " + table + " DROP CHECK fixture_fail");
        }
        data(jsonPost(body(41, 4, "HYGIENE")).header("Authorization", bearer(author)));
        assertEquals(1, count("review"));
    }

    @Test
    void publicAndOwnerListsHaveStablePagingAndDoNotExposePrivateFields() throws Exception {
        data(jsonPost(body(41, 4, "HYGIENE")).header("Authorization", bearer(author)));
        data(jsonPost(body(42, 3, "PORTION_LESS")).header("Authorization", bearer(author)));
        data(jsonPost(body(41, 5, "HYGIENE")).header("Authorization", bearer(peer)));
        db.update("UPDATE feedback_ticket SET reply_content='private reply',reject_reason='private reason'");
        db.update("UPDATE ticket_log SET internal_remark='internal secret'");
        JsonNode publicPage = data(get("/stall-dishes/41/reviews").param("size", "1"));
        assertEquals(2, publicPage.path("total").asInt());
        JsonNode publicRow = publicPage.path("records").get(0);
        assertEquals(Set.of("authorNickname", "tasteScore", "priceScore", "portionScore", "supplyScore",
                "hygieneScore", "content", "isEdited", "createdAt"), Set.copyOf(publicRow.propertyNames()));
        assertEquals("食客乙", publicRow.path("authorNickname").asString());
        assertEquals("食客甲", data(get("/stall-dishes/41/reviews?size=1&page=2"))
                .path("records").get(0).path("authorNickname").asString());
        JsonNode mine = data(get("/my/feedback-tickets?size=1&status=PENDING").header("Authorization", bearer(author)));
        assertEquals(Set.of("records", "total", "page", "size"), Set.copyOf(mine.propertyNames()));
        assertEquals(2, mine.path("total").asInt());
        JsonNode row = mine.path("records").get(0);
        assertEquals(Set.of("ticketId", "reviewId", "stallDishId", "stallId", "canteenId", "dishName", "stallName",
                "canteenName", "problemTypes", "status", "submittedAt"), Set.copyOf(row.propertyNames()));
        assertEquals(42, row.path("stallDishId").asInt());
        assertEquals(41, data(get("/my/feedback-tickets?page=2&size=1").header("Authorization", bearer(author)))
                .path("records").get(0).path("stallDishId").asInt());
        assertEquals(0, data(get("/my/feedback-tickets?status=REPLIED").header("Authorization", bearer(author)))
                .path("total").asInt());
        assertEquals(1, data(get("/my/feedback-tickets").header("Authorization", bearer(peer))).path("total").asInt());
    }

    @Test
    void summariesIncludeOffShelfHistoryButExcludeHiddenAndDeletedReviews() throws Exception {
        assertNull(summaries.summarizeArchive(21L));
        assertTrue(summaries.summarizeArchives(List.of()).isEmpty());
        data(jsonPost(body(41, 5, "HYGIENE")).header("Authorization", bearer(author)));
        data(jsonPost(body(42, 1)).header("Authorization", bearer(author)));
        data(jsonPost(body(41, 2)).header("Authorization", bearer(peer)));
        data(jsonPost(body(43, 4)).header("Authorization", bearer(author)));
        db.update("UPDATE review SET visibility_status='HIDDEN_BY_REPORT' WHERE student_id=12");
        db.update("UPDATE stall_dish SET listing_status='OFF_SHELF',supply_status='OFF_SHELF' WHERE id=41");
        expect(get("/stall-dishes/41/reviews"), 404, 2003);
        assertEquals(1, data(get("/my/feedback-tickets").header("Authorization", bearer(author))).path("total").asInt());
        assertScore(21L, "3.0000");
        var batch = summaries.summarizeArchives(List.of(21L, 22L, 999L, 21L));
        assertEquals(Set.of(21L, 22L), batch.keySet());
        assertEquals(0, batch.get(22L).taste().compareTo(BigDecimal.valueOf(4)));
        db.update("UPDATE review SET visibility_status='DELETED_BY_USER' WHERE stall_dish_id=42");
        assertScore(21L, "5.0000");
        assertEquals(0, data(get("/stall-dishes/42/reviews")).path("total").asInt());
    }

    @Test
    void naturalDayAndTimestampsUseShanghaiEvenWithAUtcClockAndDatabase() {
        var issued = session(11, AccountRole.STUDENT);
        var dto = new ReviewDTO(41L, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE,
                "文字说明", List.of(ProblemType.HYGIENE));
        var tx = new TransactionTemplate(transactions);
        var before = serviceAt("2026-12-30T15:59:59Z");
        var after = serviceAt("2026-12-30T16:00:00Z");
        tx.executeWithoutResult(_ -> before.createReview(11L, issued.jti(), dto));
        var duplicate = assertThrows(BizException.class,
                () -> tx.executeWithoutResult(_ -> before.createReview(11L, issued.jti(), dto)));
        assertEquals(ErrorCode.REVIEW_ALREADY_EXISTS_TODAY, duplicate.getErrorCode());
        tx.executeWithoutResult(_ -> after.createReview(11L, issued.jti(), dto));
        assertEquals(List.of("2026-12-30", "2026-12-31"), db.queryForList(
                "SELECT DATE_FORMAT(review_date,'%Y-%m-%d') FROM review ORDER BY id", String.class));
        assertEquals(List.of("2026-12-30 23:59:59", "2026-12-31 00:00:00"), db.queryForList(
                "SELECT DATE_FORMAT(created_at,'%Y-%m-%d %H:%i:%s') FROM review ORDER BY id", String.class));
        assertEquals(2, count("feedback_ticket"));
        assertEquals(2, count("ticket_log"));
    }

    private ReviewService serviceAt(String instant) {
        return new ReviewService(reviews, tickets, logs, dishes, scope, json, Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
    }

    private int raceReview(CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        assertTrue(start.await(10, TimeUnit.SECONDS));
        var result = mvc.perform(jsonPost(body(41, 4, "HYGIENE")).header("Authorization", bearer(author)))
                .andReturn().getResponse();
        assertEquals(result.getStatus() == 200 ? 0 : 3001, json.readTree(result.getContentAsByteArray()).path("code").asInt());
        return result.getStatus();
    }

    private void expectProtected(String token, int http, int code) throws Exception {
        expect(jsonPost(body(41, 4)).header("Authorization", bearer(token)), http, code);
        expect(get("/my/feedback-tickets").header("Authorization", bearer(token)), http, code);
    }

    private JwtService.IssuedToken session(long id, AccountRole role) {
        var issued = jwt.issueToken(id, role);
        db.update("INSERT INTO user_session(account_id,jti,client_type,issued_at,expired_at) VALUES (?,?,'H5',?,?)",
                id, issued.jti(), issued.issuedAt(), issued.expiredAt());
        return issued;
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    private String body(long dish, int score, String... problemTypes) {
        return "{\"stallDishId\":" + dish + ",\"tasteScore\":" + score + ",\"priceScore\":" + score
                + ",\"portionScore\":" + score + ",\"supplyScore\":" + score + ",\"hygieneScore\":" + score
                + ",\"content\":\"文字说明\",\"problemTypes\":" + json.writeValueAsString(problemTypes) + "}";
    }

    private MockHttpServletRequestBuilder jsonPost(String body) {
        return post("/reviews").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private JsonNode data(MockHttpServletRequestBuilder request) throws Exception {
        var result = mvc.perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray()).path("data");
    }

    private void expect(MockHttpServletRequestBuilder request, int http, int code) throws Exception {
        mvc.perform(request).andExpect(status().is(http)).andExpect(jsonPath("$.code").value(code));
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private void assertEmpty() {
        assertEquals(0, count("review"));
        assertEquals(0, count("feedback_ticket"));
        assertEquals(0, count("ticket_log"));
    }

    private void assertScore(Long archiveId, String expected) {
        var scores = summaries.summarizeArchive(archiveId);
        for (var score : List.of(scores.taste(), scores.price(), scores.portion(), scores.supply(), scores.hygiene())) {
            assertEquals(0, score.compareTo(new BigDecimal(expected)));
        }
    }
}
