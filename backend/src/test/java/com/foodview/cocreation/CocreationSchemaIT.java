package com.foodview.cocreation;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import com.foodview.cocreation.entity.DishProposalEntity;
import com.foodview.cocreation.entity.ProposalVoteEntity;
import com.foodview.cocreation.entity.TrialFeedbackEntity;
import com.foodview.cocreation.entity.TrialSupplyEntity;
import com.foodview.cocreation.entity.WantVoteEntity;
import com.foodview.cocreation.mapper.DishProposalMapper;
import java.sql.SQLException;
import java.time.LocalDateTime;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Testcontainers
class CocreationSchemaIT {
    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4")
            .withDatabaseName("cocreation_it")
            .withEnv("TZ", "Asia/Shanghai");

    // 只在测试中注册四个通用 Mapper，审核沿用实际的 XML 和 Mapper。
    interface WantVotes extends BaseMapper<WantVoteEntity> {}
    interface ProposalVotes extends BaseMapper<ProposalVoteEntity> {}
    interface Trials extends BaseMapper<TrialSupplyEntity> {}
    interface Feedback extends BaseMapper<TrialFeedbackEntity> {}

    private static final int COLUMN_CANNOT_BE_NULL = 1048;
    private static final int DUPLICATE_KEY = 1062;
    private static final int CHECK_VIOLATION = 3819;
    private static final int DATA_TOO_LONG = 1406;
    private static final LocalDateTime START = LocalDateTime.of(2026, 3, 1, 17, 30);
    private static SqlSessionFactory sessions;
    private SqlSession session;
    private JdbcTemplate db;

    @BeforeAll
    static void migrate() throws Exception {
        var source = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        Flyway.configure().dataSource(source).load().migrate();

        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(source);
        factory.setTransactionFactory(new JdbcTransactionFactory());
        factory.setMapperLocations(new ClassPathResource("mapper/DishProposalMapper.xml"));
        sessions = factory.getObject();
        var config = sessions.getConfiguration();
        config.addMapper(WantVotes.class);
        config.addMapper(ProposalVotes.class);
        config.addMapper(Trials.class);
        config.addMapper(Feedback.class);
    }

    @BeforeEach
    void begin() {
        session = sessions.openSession(false);
        db = new JdbcTemplate(new SingleConnectionDataSource(session.getConnection(), true));
    }

    @AfterEach
    void rollback() {
        try (var current = session) {
            current.rollback(true);
        }
    }

    private void failsWith(int code, String sql, Object... args) {
        var failure = assertThrows(DataAccessException.class, () -> db.update(sql, args));
        var cause = assertInstanceOf(SQLException.class, failure.getMostSpecificCause());
        assertEquals(code, cause.getErrorCode(), cause::getMessage);
    }

    @Test
    void wantVotesAreUniquePerStudentAndArchiveAndCanBeWithdrawn() {
        var votes = session.getMapper(WantVotes.class);
        var vote = new WantVoteEntity();
        vote.setStudentId(11L);
        vote.setDishArchiveId(21L);
        votes.insert(vote);
        var saved = votes.selectById(vote.getId());
        assertEquals(21L, saved.getDishArchiveId());
        assertNotNull(saved.getCreatedAt());

        String insert = "INSERT INTO want_vote(student_id, dish_archive_id) VALUES (?, ?)";
        failsWith(DUPLICATE_KEY, insert, 11, 21);
        db.update(insert, 12, 21);
        db.update(insert, 11, 22);
        // 两个档案都有同一学生的票，合并前需要去重。
        failsWith(DUPLICATE_KEY, "UPDATE want_vote SET dish_archive_id = 21 WHERE dish_archive_id = 22");
        assertEquals(1, votes.deleteById(vote.getId()));
        assertEquals(1, db.update(insert, 11, 21));
    }

    private long submitProposal() {
        var proposals = session.getMapper(DishProposalMapper.class);
        var proposal = new DishProposalEntity();
        proposal.setStudentId(11L);
        proposal.setProposedName("番茄面");
        proposal.setDescription("少放糖");
        proposals.insert(proposal);
        assertEquals("PENDING", proposals.selectById(proposal.getId()).getReviewStatus());
        return proposal.getId();
    }

    @Test
    void approvedProposalHasItsOwnVotes() {
        long id = submitProposal();
        var proposals = session.getMapper(DishProposalMapper.class);
        assertEquals(1, proposals.auditPending(id, 31L, "APPROVED", null));
        assertEquals(0, proposals.auditPending(id, 31L, "REJECTED", "重复审核"));
        assertEquals("APPROVED", proposals.selectById(id).getReviewStatus());

        db.update("INSERT INTO want_vote(student_id, dish_archive_id) VALUES (11, ?)", id);
        var votes = session.getMapper(ProposalVotes.class);
        var vote = new ProposalVoteEntity();
        vote.setProposalId(id);
        vote.setStudentId(11L);
        votes.insert(vote);
        assertEquals(id, votes.selectById(vote.getId()).getProposalId());
        String insert = "INSERT INTO proposal_vote(proposal_id, student_id) VALUES (?, ?)";
        failsWith(DUPLICATE_KEY, insert, id, 11);
        assertEquals(1, db.update(insert, id, 12));
    }

    @Test
    void rejectionReasonPreservesFiveHundredCodePoints() {
        long id = submitProposal();
        var proposals = session.getMapper(DishProposalMapper.class);
        String reason = "🍜".repeat(500);
        assertEquals(1, proposals.auditPending(id, 31L, "REJECTED", reason));
        var result = proposals.selectById(id);
        assertEquals("REJECTED", result.getReviewStatus());
        assertEquals(31L, result.getAuditorId());
        assertNotNull(result.getAuditedAt());
        assertEquals(reason, result.getRejectReason());
        failsWith(DATA_TOO_LONG, "UPDATE dish_proposal SET reject_reason = ? WHERE id = ?", reason + "面", id);
    }

    @Test
    void proposalNeedsNameDescriptionAndConsistentAuditFields() {
        String insert = "INSERT INTO dish_proposal(student_id, proposed_name, description) VALUES (11, ?, ?)";
        failsWith(CHECK_VIOLATION, insert, "　", "少糖");
        failsWith(CHECK_VIOLATION, insert, "番茄面", "\t\n");
        failsWith(DATA_TOO_LONG, insert, "面".repeat(65), "少糖");
        failsWith(DATA_TOO_LONG, insert, "番茄面", "糖".repeat(501));
        assertEquals(1, db.update(insert, "面".repeat(64), "糖".repeat(500)));

        String audit = """
                UPDATE dish_proposal SET review_status = ?, auditor_id = ?, audited_at = ?, reject_reason = ?
                """;
        failsWith(CHECK_VIOLATION, audit, "PENDING", 31, null, null);
        failsWith(CHECK_VIOLATION, audit, "APPROVED", null, START, null);
        failsWith(CHECK_VIOLATION, audit, "APPROVED", 31, null, null);
        failsWith(CHECK_VIOLATION, audit, "APPROVED", 31, START, "不应保留");
        failsWith(CHECK_VIOLATION, audit, "REJECTED", 31, START, null);
        failsWith(CHECK_VIOLATION, audit, "REJECTED", 31, START, " \t　");
        failsWith(CHECK_VIOLATION, audit, "approved", 31, START, null);
    }

    private long startTrial(long stallDishId, LocalDateTime end) {
        var trials = session.getMapper(Trials.class);
        var trial = new TrialSupplyEntity();
        trial.setStallDishId(stallDishId);
        trial.setDishArchiveId(21L);
        trial.setCreatorId(31L);
        trial.setStartAt(START);
        trial.setEndAt(end);
        trials.insert(trial);
        var saved = trials.selectById(trial.getId());
        assertEquals("IN_PROGRESS", saved.getStatus());
        assertEquals(end, saved.getEndAt());
        return saved.getId();
    }

    @Test
    void trialPeriodUsesElapsedTimeIncludingBothBounds() {
        startTrial(41, START.plusHours(24));
        startTrial(42, START.plusHours(336));
        startTrial(43, START.plusHours(24).plusNanos(1000));
        String insert = """
                INSERT INTO trial_supply(stall_dish_id, dish_archive_id, creator_id, start_at, end_at)
                VALUES (44, 21, 31, ?, ?)
                """;
        failsWith(CHECK_VIOLATION, insert, START, START.minusHours(1));
        failsWith(CHECK_VIOLATION, insert, START, START);
        failsWith(CHECK_VIOLATION, insert, START, START.plusHours(24).minusSeconds(1));
        failsWith(CHECK_VIOLATION, insert, START, START.plusHours(336).plusSeconds(1));
        failsWith(CHECK_VIOLATION, insert, START, START.plusHours(24).minusNanos(1000));
        failsWith(CHECK_VIOLATION, insert, START, START.plusHours(336).plusNanos(1000));
    }

    @Test
    void onlyActiveTrialReservesStallDishAndEarlyEndKeepsHistory() {
        long id = startTrial(41, START.plusDays(2));
        startTrial(42, START.plusDays(2));
        failsWith(DUPLICATE_KEY, """
                INSERT INTO trial_supply(stall_dish_id, dish_archive_id, creator_id, start_at, end_at)
                VALUES (41, 21, 31, ?, ?)
                """, START, START.plusDays(3));

        String update = "UPDATE trial_supply SET status = ?, ended_at = ?, promoted_at = ? WHERE id = ?";
        var ended = START.plusHours(2);
        failsWith(CHECK_VIOLATION, update, "in_progress", null, null, id);
        failsWith(CHECK_VIOLATION, update, "IN_PROGRESS", ended, null, id);
        failsWith(CHECK_VIOLATION, update, "ENDED", null, null, id);
        failsWith(CHECK_VIOLATION, update, "ENDED", ended, ended, id);
        failsWith(CHECK_VIOLATION, update, "PROMOTED", ended, null, id);
        failsWith(CHECK_VIOLATION, update, "PROMOTED", ended, ended.minusSeconds(1), id);
        assertEquals(1, db.update(update, "ENDED", ended, null, id));
        long next = startTrial(41, START.plusDays(3));
        assertEquals(1, db.update(update, "ENDED", START.plusDays(3), null, next));
        assertEquals(1, db.update(update, "PROMOTED", ended, ended.plusHours(1), id));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM trial_supply WHERE stall_dish_id = 41", Integer.class));
    }

    private long submitFeedback(long trialId, long studentId, boolean wantPromote) {
        var feedback = session.getMapper(Feedback.class);
        var entry = new TrialFeedbackEntity();
        entry.setTrialSupplyId(trialId);
        entry.setStudentId(studentId);
        entry.setTasteScore(1);
        entry.setPriceScore(2);
        entry.setPortionScore(3);
        entry.setSupplyScore(4);
        entry.setHygieneScore(5);
        entry.setWantPromote(wantPromote);
        feedback.insert(entry);
        var saved = feedback.selectById(entry.getId());
        assertEquals(trialId, saved.getTrialSupplyId());
        assertEquals(wantPromote, saved.getWantPromote());
        assertEquals(5, saved.getHygieneScore());
        return saved.getId();
    }

    @Test
    void feedbackIsUniqueWithinOneTrialAndRequiresABooleanChoice() {
        long first = startTrial(41, START.plusDays(1));
        long other = startTrial(42, START.plusDays(1));
        long id = submitFeedback(first, 11, true);
        submitFeedback(first, 12, false);
        submitFeedback(other, 11, false);
        failsWith(DUPLICATE_KEY, """
                INSERT INTO trial_feedback(trial_supply_id, student_id, taste_score, price_score,
                    portion_score, supply_score, hygiene_score, want_promote)
                VALUES (?, 11, 5, 5, 5, 5, 5, 1)
                """, first);
        String update = "UPDATE trial_feedback SET want_promote = ? WHERE id = ?";
        failsWith(CHECK_VIOLATION, update, -1, id);
        failsWith(CHECK_VIOLATION, update, 2, id);
        failsWith(COLUMN_CANNOT_BE_NULL, update, null, id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"taste_score", "price_score", "portion_score", "supply_score", "hygiene_score"})
    void eachScoreMustBePresentAndBetweenOneAndFive(String column) {
        long id = submitFeedback(startTrial(41, START.plusDays(1)), 11, true);
        String update = "UPDATE trial_feedback SET " + column + " = ? WHERE id = ?";
        failsWith(COLUMN_CANNOT_BE_NULL, update, null, id);
        failsWith(CHECK_VIOLATION, update, 0, id);
        failsWith(CHECK_VIOLATION, update, 6, id);
        assertEquals(1, db.update(update, 1, id));
        assertEquals(1, db.update(update, 5, id));
    }
}
