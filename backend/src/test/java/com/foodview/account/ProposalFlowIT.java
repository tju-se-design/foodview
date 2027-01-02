package com.foodview.account;

import com.foodview.account.enums.AccountRole;
import com.foodview.account.security.JwtService;
import org.junit.jupiter.api.BeforeAll;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Set;
import com.foodview.account.PermissionMatrixIT.Actor;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Future;
import java.util.ArrayList;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "foodview.wechat.stub-enabled=true")
@Import(AccountFlywayIT.WechatFixture.class)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("it")
@Testcontainers
class ProposalFlowIT {
    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4")
            .withDatabaseName("proposal_flow_it").withEnv("TZ", "Asia/Shanghai");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        AccountFlywayIT.configureDatabase(registry, mysql);
    }

    @Autowired
    private JdbcTemplate db;
    @Autowired
    private JwtService jwt;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper mapper;

    @BeforeAll
    static void seed(@Autowired JdbcTemplate db) {
        PermissionMatrixIT.seed(db);
    }

    private String session(long id, AccountRole role) {
        var issued = jwt.issueToken(id, role);
        db.update("""
                INSERT INTO user_session(account_id,jti,client_type,issued_at,expired_at)
                VALUES (?,?,?,?,?)
                """, id, issued.jti(), "H5", issued.issuedAt(), issued.expiredAt());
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


    @org.junit.jupiter.api.BeforeEach
    void clear() {
        db.update("DELETE FROM proposal_vote");
        db.update("DELETE FROM want_vote");
        db.update("DELETE FROM dish_proposal");
        db.update("DELETE FROM notification");
    }

    private MockHttpServletRequestBuilder submit(String name, String description, Long stall) {
        return json("/proposals", """
                {"proposedName":"%s","description":"%s","expectedStallId":%s}
                """.formatted(name, description, stall));
    }

    private long create() throws Exception {
        return data(as(Actor.AUTHOR, submit("米线", "少辣", null))).asLong();
    }

    private void approve(long id) throws Exception {
        data(as(Actor.OPERATOR, json("/ops/proposals/" + id + "/audit", "{\"decision\":\"APPROVED\"}")));
    }

    @Test
    void reviewControlsVisibilityAndVoting() throws Exception {
        long id = create();
        String path = "/proposals/" + id + "/vote";
        expect(as(Actor.PEER, put(path)), 409, 4002);
        assertEquals(0, data(get("/proposals")).path("total").asInt());
        approve(id);
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM notification WHERE receiver_id=11", Integer.class));
        data(as(Actor.PEER, put(path)));
        expect(as(Actor.PEER, put(path)), 409, 409);
        expect(as(Actor.AUTHOR, delete(path)), 404, 404);
        long other = create();
        approve(other);
        var first = get("/proposals?sortBy=VOTES&size=1");
        var page = data(as(Actor.PEER, first));
        assertEquals(2, page.path("total").asInt());
        var row = page.path("records").get(0);
        assertEquals(id, row.path("id").asLong());
        assertEquals(1, row.path("voteCount").asInt());
        assertTrue(row.path("voted").asBoolean());
        assertTrue(!row.has("studentId") && !row.has("rejectReason"));
        assertTrue(!data(get("/proposals?sortBy=VOTES")).path("records").get(0).path("voted").asBoolean());
        data(as(Actor.PEER, delete(path)));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM want_vote", Integer.class));
    }

    @Test
    void rejectedRemainsPrivate() throws Exception {
        long id = create();
        data(as(Actor.OPERATOR, json("/ops/proposals/" + id + "/audit", """
                {"decision":"REJECTED","rejectReason":"已有同款"}
                """)));
        expect(as(Actor.PEER, put("/proposals/" + id + "/vote")), 409, 4002);
        assertEquals(0, data(get("/proposals")).path("total").asInt());
    }

    @Test
    void permissionsAndLimits() throws Exception {
        expect(submit("A", "B", null), 401, 401);
        expect(as(Actor.STAFF, submit("A", "B", null)), 403, 403);
        expect(as(Actor.OPERATOR, put("/proposals/1/vote")), 403, 403);
        expect(as(Actor.AUTHOR, submit("　", "B", null)), 400, 400);
        expect(as(Actor.AUTHOR, submit("A", "a".repeat(501), null)), 400, 400);
        data(as(Actor.AUTHOR, submit("🍜".repeat(64), "🍜".repeat(500), null)));
    }

    @Test
    void optionalStall() throws Exception {
        if (db.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version='3'", Integer.class) == 0) {
            expect(as(Actor.AUTHOR, submit("A", "B", 1L)), 501, 501);
        } else {
            db.update("INSERT INTO canteen(id,name) VALUES (1,'C')");
            db.update("INSERT INTO stall(id,canteen_id,name,status) VALUES(1,1,'A','ACTIVE'),(2,1,'B','INACTIVE')");
            var id = data(as(Actor.AUTHOR, submit("A", "B", 1L))).asLong();
            approve(id);
            var row = data(get("/proposals")).path("records").get(0);
            assertEquals("C", row.path("expectedCanteenName").asText());
            assertEquals("A", row.path("expectedStallName").asText());
            db.update("UPDATE stall SET status='INACTIVE' WHERE id=1");
            var after = data(get("/proposals")).path("records").get(0);
            assertEquals(id, after.path("id").asLong());
            assertTrue(!after.hasNonNull("expectedStallName"));
            expect(as(Actor.AUTHOR, submit("A", "B", 2L)), 400, 400);
        }
        create();
    }

    @Test
    void matchesOnlyActiveNamesWithoutSubmittingOrVoting() throws Exception {
        db.update("""
                INSERT INTO dish_archive(id,dish_name,category,status) VALUES
                (710,'牛肉面','面食','ACTIVE'),(711,'牛肉面','旧档案','MERGED'),
                (712,'红烧牛肉面','面食','ACTIVE'),(713,'牛肉面','小吃','ACTIVE')
                """);
        String path = "/proposals/matches";
        expect(get(path).param("proposedName", "牛肉面"), 401, 401);
        expect(as(Actor.STAFF, get(path).param("proposedName", "牛肉面")), 403, 403);
        expect(as(Actor.AUTHOR, get(path).param("proposedName", " ")), 400, 400);
        expect(as(Actor.AUTHOR, get(path).param("proposedName", "面".repeat(65))), 400, 400);
        var matches = data(as(Actor.AUTHOR, get(path).param("proposedName", " 牛肉面 ")));
        assertEquals(2, matches.size());
        assertEquals(710, matches.get(0).path("id").asLong());
        assertEquals(713, matches.get(1).path("id").asLong());
        assertEquals(0, data(as(Actor.AUTHOR, get(path).param("proposedName", "牛肉"))).size());
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM dish_proposal", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM want_vote", Integer.class));
        data(as(Actor.AUTHOR, put("/dishes/710/want-vote")));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM want_vote", Integer.class));
        data(as(Actor.AUTHOR, submit("牛肉面", "不同做法", null)));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dish_proposal WHERE review_status='PENDING'", Integer.class));
    }

    @Test
    void concurrentVoteAndWithdrawal() throws Exception {
        long id = create();
        approve(id);
        race("/proposals/" + id + "/vote", true);
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM proposal_vote", Integer.class));
        race("/proposals/" + id + "/vote", false);
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM proposal_vote", Integer.class));
    }

    private void race(String path, boolean cast) throws Exception {
        var start = new CyclicBarrier(8);
        try (var pool = Executors.newFixedThreadPool(8)) {
            var results = new ArrayList<Future<Integer>>();
            for (int i = 0; i < 8; i++) {
                var request = as(Actor.PEER, cast ? put(path) : delete(path));
                results.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mvc.perform(request).andReturn().getResponse().getStatus();
                }));
            }
            int success = 0;
            for (var result : results) {
                int status = result.get(20, TimeUnit.SECONDS);
                if (status == 200) success++;
                else assertEquals(cast ? 409 : 404, status);
            }
            assertEquals(1, success);
        }
    }

    @Test
    void sameStudentAndSameNumericIdHaveIndependentVotes() throws Exception {
        long id = create();
        approve(id);
        db.update("INSERT INTO dish_archive(id,dish_name,category,status) VALUES (?,'Rice','Main','ACTIVE')", id);
        String want = "/dishes/" + id + "/want-vote";
        String proposal = "/proposals/" + id + "/vote";
        data(as(Actor.PEER, put(want)));
        data(as(Actor.PEER, put(proposal)));
        expect(as(Actor.PEER, put(want)), 409, 4001);
        expect(as(Actor.PEER, put(proposal)), 409, 409);
        data(as(Actor.PEER, delete(proposal)));
        assertEquals(1, data(as(Actor.PEER, get(want))).path("wantVoteCount").asInt());
        data(as(Actor.PEER, put(proposal)));
        data(as(Actor.PEER, delete(want)));
        var row = data(as(Actor.PEER, get("/proposals"))).path("records").get(0);
        assertEquals(1, row.path("voteCount").asInt());
        assertTrue(row.path("voted").asBoolean());
        data(as(Actor.PEER, delete(proposal)));
    }
}
