package com.foodview.account;

import com.foodview.account.enums.AccountRole;
import com.foodview.account.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.context.annotation.Import;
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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "foodview.wechat.stub-enabled=true")
@Import(AccountFlywayIT.WechatFixture.class)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("it")
@Testcontainers
class WantVoteIT {
    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4")
            .withDatabaseName("want_vote_it").withEnv("TZ", "Asia/Shanghai");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        AccountFlywayIT.configureDatabase(registry, mysql);
    }

    private static final String PATH = "/dishes/21/want-vote";
    @Autowired JdbcTemplate db;
    @Autowired JwtService jwt;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    private String student;
    private String peer;
    private boolean hasV3;

    @BeforeEach
    void seed() throws Exception {
        hasV3 = db.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version='3'", Integer.class) == 1;
        if (!hasV3) {
            // #38 仅含 V2/V5。在独立容器中先核验缺表响应，再提供所需的最小查询夹具。
            if (db.queryForObject("""
                    SELECT COUNT(*) FROM information_schema.tables
                    WHERE table_schema=DATABASE() AND table_name='dish_archive'
                    """, Integer.class) == 0) {
                expect(get(PATH), 501, 501);
                db.execute("CREATE TABLE dish_archive(id BIGINT PRIMARY KEY, status VARCHAR(16) NOT NULL)");
            }
        } else {
            db.update("DELETE FROM stall_dish");
            db.update("DELETE FROM stall");
            db.update("DELETE FROM canteen");
        }
        db.update("DELETE FROM want_vote");
        db.update("DELETE FROM dish_archive");
        db.update("DELETE FROM user_session");
        db.update("DELETE FROM account");
        if (hasV3) {
            db.update("""
                    INSERT INTO dish_archive(id,dish_name,category,status)
                    VALUES (21,'Rice','Main','ACTIVE'), (22,'Soup','Side','ACTIVE'), (23,'Old','Side','MERGED')
                    """);
        } else {
            db.update("INSERT INTO dish_archive VALUES (21,'ACTIVE'),(22,'ACTIVE'),(23,'MERGED')");
        }
        student = session(11, AccountRole.STUDENT);
        peer = session(12, AccountRole.STUDENT);
    }

    private String session(long id, AccountRole role) {
        db.update("INSERT INTO account(id,account_type,role,nickname) VALUES (?,?,?,?)",
                id, role == AccountRole.STUDENT ? "STUDENT" : "INTERNAL", role.name(), "test"+id);
        var issued = jwt.issueToken(id, role);
        db.update("""
                INSERT INTO user_session(account_id,jti,client_type,issued_at,expired_at) VALUES (?,?,'H5',?,?)
                """, id, issued.jti(), issued.issuedAt(), issued.expiredAt());
        return "Bearer " + issued.token();
    }

    private void expect(MockHttpServletRequestBuilder request, int http, int code) throws Exception {
        mvc.perform(request).andExpect(status().is(http)).andExpect(jsonPath("$.code").value(code));
    }

    private void summary(MockHttpServletRequestBuilder request, int count, boolean voted) throws Exception {
        mvc.perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.wantVoteCount").value(count))
                .andExpect(jsonPath("$.data.voted").value(voted));
    }

    @Test
    void voteWithdrawAndRevoteAreScopedToOneStudentAndArchive() throws Exception {
        summary(get(PATH), 0, false);
        summary(put(PATH).header("Authorization", student).param("studentId", "12"), 1, true);
        expect(put(PATH).header("Authorization", student), 409, 4001);
        summary(get(PATH), 1, false);
        summary(get(PATH).header("Authorization", peer), 1, false);
        expect(delete(PATH).header("Authorization", peer), 404, 404);
        summary(put("/dishes/22/want-vote").header("Authorization", student), 1, true);
        summary(put(PATH).header("Authorization", peer), 2, true);
        summary(delete(PATH).header("Authorization", student), 1, false);
        expect(delete(PATH).header("Authorization", student), 404, 404);
        summary(get("/dishes/22/want-vote").header("Authorization", student), 1, true);
        summary(put(PATH).header("Authorization", student), 2, true);
    }

    @Test
    void onlyCurrentStudentSessionsCanWrite() throws Exception {
        String operator = session(13, AccountRole.OPERATOR);
        expect(put(PATH), 401, 401);
        expect(delete(PATH), 401, 401);
        expect(put(PATH).header("Authorization", operator), 403, 403);
        expect(delete(PATH).header("Authorization", operator), 403, 403);
        db.update("UPDATE user_session SET revoked_at=NOW() WHERE account_id=11");
        expect(put(PATH).header("Authorization", student), 401, 401);
        db.update("UPDATE account SET status='DISABLED' WHERE id=12");
        expect(put(PATH).header("Authorization", peer), 403, 1003);
        summary(get(PATH), 0, false);
    }

    @Test
    void rejectsInvalidMissingAndMergedArchives() throws Exception {
        expect(put("/dishes/0/want-vote").header("Authorization", student), 400, 400);
        for (int id : List.of(23, 999)) {
            expect(put("/dishes/{id}/want-vote", id).header("Authorization", student), 404, 2003);
            expect(get("/dishes/{id}/want-vote", id), 404, 2003);
        }
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM want_vote", Integer.class));
    }

    private record Result(int http, int code, int count) {}

    private List<Result> race(List<MockHttpServletRequestBuilder> requests) throws Exception {
        var start = new CyclicBarrier(requests.size());
        try (var pool = Executors.newFixedThreadPool(requests.size())) {
            var futures = new ArrayList<Future<Result>>();
            for (var request : requests) {
                futures.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    var response = mvc.perform(request).andReturn().getResponse();
                    var json = mapper.readTree(response.getContentAsByteArray());
                    return new Result(response.getStatus(), json.path("code").asInt(),
                            json.path("data").path("wantVoteCount").asInt(-1));
                }));
            }
            var results = new ArrayList<Result>();
            for (var future : futures) {
                results.add(future.get(20, TimeUnit.SECONDS));
            }
            return results;
        }
    }

    @Test
    void concurrentDuplicatesOnlyChangeOneRow() throws Exception {
        var puts = new ArrayList<MockHttpServletRequestBuilder>();
        var deletes = new ArrayList<MockHttpServletRequestBuilder>();
        for (int i = 0; i < 8; i++) {
            puts.add(put(PATH).header("Authorization", student));
            deletes.add(delete(PATH).header("Authorization", student));
        }
        var added = race(puts);
        assertEquals(1, added.stream().filter(r -> r.equals(new Result(200, 0, 1))).count());
        assertEquals(7, added.stream().filter(r -> r.http == 409 && r.code == 4001).count());
        summary(get(PATH).header("Authorization", student), 1, true);
        var removed = race(deletes);
        assertEquals(1, removed.stream().filter(r -> r.equals(new Result(200, 0, 0))).count());
        assertEquals(7, removed.stream().filter(r -> r.http == 404 && r.code == 404).count());
        summary(get(PATH), 0, false);
    }

    @Test
    void differentStudentsSeeCommittedTotals() throws Exception {
        var results = race(List.of(put(PATH).header("Authorization", student),
                put(PATH).header("Authorization", peer)));
        assertTrue(results.stream().allMatch(r -> r.http == 200 && r.code == 0));
        assertEquals(List.of(1, 2), results.stream().map(Result::count).sorted().toList());
        summary(get(PATH), 2, false);
    }

    @Test
    void concurrentVoteAndWithdrawalMatchOneSerialOrder() throws Exception {
        var result = race(List.of(put(PATH).header("Authorization", student),
                delete(PATH).header("Authorization", student)));
        assertEquals(new Result(200, 0, 1), result.getFirst());
        if (result.getLast().http == 404) {
            summary(get(PATH).header("Authorization", student), 1, true);
        } else {
            assertEquals(new Result(200, 0, 0), result.getLast());
            summary(get(PATH).header("Authorization", student), 0, false);
        }
    }

    static boolean hasDish() {
        return org.springframework.util.ClassUtils.isPresent("com.foodview.dish.controller.DishController",
                WantVoteIT.class.getClassLoader());
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIf("hasDish")
    void twoStallsExposeOneArchiveAndShareOneVote() throws Exception {
        assertTrue(hasV3);
        db.update("INSERT INTO canteen(id,name) VALUES (1,'C')");
        db.update("INSERT INTO stall(id,canteen_id,name) VALUES (1,1,'A'),(2,1,'B')");
        db.update("""
                INSERT INTO stall_dish(id,stall_id,dish_archive_id,price_cents)
                VALUES (41,1,21,1200),(42,2,21,1300)
                """);
        for (int id : List.of(41, 42)) {
            mvc.perform(get("/stall-dishes/{id}", id)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.dishArchiveId").value(21));
            if (id == 41) {
                summary(put(PATH).header("Authorization", student), 1, true);
            } else {
                summary(get(PATH).header("Authorization", student), 1, true);
                expect(put(PATH).header("Authorization", student), 409, 4001);
            }
        }
        db.update("UPDATE stall SET status='INACTIVE' WHERE id=1");
        expect(get("/stall-dishes/41"), 404, 2003);
        expect(get("/stall-dishes/42"), 200, 0);
        summary(get(PATH), 1, false);
        summary(delete(PATH).header("Authorization", student), 0, false);
    }
}
