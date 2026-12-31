package com.foodview.feedback;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Testcontainers
class FeedbackSchemaIT {
    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.4")
            .withDatabaseName("feedback_it")
            .withEnv("TZ", "Asia/Shanghai");

    private static final List<String> TABLES = List.of(
            "review", "review_image", "feedback_ticket", "ticket_log", "ticket_supervision", "content_report");
    private static final String INSERT_REVIEW = """
            INSERT INTO review(student_id, stall_dish_id, dish_archive_id, review_date,
                taste_score, price_score, portion_score, supply_score, hygiene_score)
            VALUES (?, ?, 21, ?, 1, 2, 3, 4, 5)
            """;
    private static final String INSERT_TICKET = """
            INSERT INTO feedback_ticket(review_id, stall_dish_id, stall_id, canteen_id, author_id, problem_types)
            VALUES (?, 41, 31, 1, 11, '["PORTION_LESS", "HYGIENE"]')
            """;
    private Connection connection;
    private JdbcTemplate db;

    @BeforeAll
    static void migrate() {
        var flyway = Flyway.configure()
                .dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword())
                .load();
        flyway.migrate();
        flyway.validate();
        assertEquals(0, flyway.migrate().migrationsExecuted);
    }

    @BeforeEach
    void begin() throws SQLException {
        connection = mysql.createConnection("");
        connection.setAutoCommit(false);
        db = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
    }

    @AfterEach
    void rollback() throws SQLException {
        try (var current = connection) {
            current.rollback();
        }
    }

    @Test
    void migrationCreatesSixInnoDbTablesWithLogicalReferences() {
        assertEquals(1, db.queryForObject("""
                SELECT COUNT(*) FROM flyway_schema_history WHERE version = '4' AND success = 1
                """, Integer.class));
        for (String table : TABLES) {
            var metadata = db.queryForMap("""
                    SELECT ENGINE, TABLE_COLLATION FROM information_schema.tables
                    WHERE table_schema = DATABASE() AND table_name = ?
                    """, table);
            assertEquals("InnoDB", metadata.get("ENGINE"));
            assertEquals("utf8mb4_0900_ai_ci", metadata.get("TABLE_COLLATION"));
            assertEquals(1, db.queryForObject("""
                    SELECT COUNT(*) FROM information_schema.columns
                    WHERE table_schema = DATABASE() AND table_name = ? AND column_name = 'id'
                      AND data_type = 'bigint' AND column_key = 'PRI' AND extra = 'auto_increment'
                    """, Integer.class, table));
            assertEquals(0, db.queryForObject("""
                    SELECT COUNT(*) FROM information_schema.referential_constraints
                    WHERE constraint_schema = DATABASE() AND table_name = ?
                    """, Integer.class, table));
        }
    }

    @Test
    void queryIndexesKeepTheSpecifiedColumnOrderAndSortDirection() {
        var indexes = Map.ofEntries(
                Map.entry("review.uk_review_student_dish_date", "student_id:A,stall_dish_id:A,review_date:A"),
                Map.entry("review.idx_review_dish_vis_time", "stall_dish_id:A,visibility_status:A,created_at:D"),
                Map.entry("review.idx_review_archive_vis_date", "dish_archive_id:A,visibility_status:A,review_date:A"),
                Map.entry("review_image.idx_review_image_review_sort", "review_id:A,sort_order:A"),
                Map.entry("feedback_ticket.uk_ticket_review", "review_id:A"),
                Map.entry("feedback_ticket.idx_ticket_canteen_status_sub", "canteen_id:A,status:A,submitted_at:A"),
                Map.entry("feedback_ticket.idx_ticket_status_acc", "status:A,accepted_at:A"),
                Map.entry("feedback_ticket.idx_ticket_author_time", "author_id:A,created_at:D"),
                Map.entry("ticket_log.idx_ticket_log_ticket_time", "ticket_id:A,created_at:A"),
                Map.entry("ticket_supervision.idx_supervision_ticket_time", "ticket_id:A,supervised_at:A"),
                Map.entry("content_report.uk_report_review_reporter", "review_id:A,reporter_id:A"),
                Map.entry("content_report.idx_report_status_time", "audit_status:A,created_at:A"));
        indexes.forEach((name, columns) -> {
            String[] parts = name.split("\\.");
            assertEquals(columns, db.queryForObject("""
                    SELECT GROUP_CONCAT(CONCAT(column_name, ':', collation) ORDER BY seq_in_index)
                    FROM information_schema.statistics
                    WHERE table_schema = DATABASE() AND table_name = ? AND index_name = ?
                    """, String.class, parts[0], parts[1]), name);
        });
    }

    private long review() {
        db.update(INSERT_REVIEW, 11, 41, "2026-12-28");
        return db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private long ticket(Long reviewId) {
        db.update(INSERT_TICKET, reviewId);
        return db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private void failsWith(int code, String sql, Object... args) {
        var failure = assertThrows(DataAccessException.class, () -> db.update(sql, args));
        var cause = assertInstanceOf(SQLException.class, failure.getMostSpecificCause());
        assertEquals(code, cause.getErrorCode(), cause::getMessage);
    }

    @Test
    void reviewIsUniquePerStudentStallDishAndDateIncludingHiddenReviews() {
        long id = review();
        failsWith(1062, INSERT_REVIEW, 11, 41, "2026-12-28");
        db.update("UPDATE review SET visibility_status = 'DELETED_BY_USER' WHERE id = ?", id);
        failsWith(1062, INSERT_REVIEW, 11, 41, "2026-12-28");
        assertEquals(1, db.update(INSERT_REVIEW, 12, 41, "2026-12-28"));
        assertEquals(1, db.update(INSERT_REVIEW, 11, 42, "2026-12-28"));
        assertEquals(1, db.update(INSERT_REVIEW, 11, 41, "2026-12-29"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"taste_score", "price_score", "portion_score", "supply_score", "hygiene_score"})
    void eachScoreIsRequiredAndBetweenOneAndFive(String column) {
        long id = review();
        String update = "UPDATE review SET " + column + " = ? WHERE id = ?";
        failsWith(1048, update, null, id);
        failsWith(3819, update, 0, id);
        failsWith(3819, update, 6, id);
        assertEquals(1, db.update(update, 1, id));
        assertEquals(1, db.update(update, 5, id));
    }

    @Test
    void newReviewHasOptionalTextEmptyProblemsAndVisibleDefaults() {
        long id = review();
        var saved = db.queryForMap("SELECT * FROM review WHERE id = ?", id);
        assertNull(saved.get("content"));
        assertEquals("[]", saved.get("problem_types"));
        assertEquals(0, ((Number) saved.get("is_edited")).intValue());
        assertEquals("VISIBLE", saved.get("visibility_status"));
        assertNotNull(saved.get("created_at"));
        assertNotNull(saved.get("updated_at"));
        failsWith(3819, "UPDATE review SET problem_types = '{}' WHERE id = ?", id);
        failsWith(3819, "UPDATE review SET visibility_status = 'visible' WHERE id = ?", id);
        failsWith(3819, "UPDATE review SET is_edited = 2 WHERE id = ?", id);
        String text = "🍜".repeat(1000);
        assertEquals(1, db.update("UPDATE review SET content = ? WHERE id = ?", text, id));
        assertEquals(text, db.queryForObject("SELECT content FROM review WHERE id = ?", String.class, id));
        failsWith(1406, "UPDATE review SET content = ? WHERE id = ?", text + "面", id);
    }

    @Test
    void oneTicketPerReviewAllowsMultipleDetachedHistories() {
        long reviewId = review();
        long ticketId = ticket(reviewId);
        var saved = db.queryForMap("SELECT * FROM feedback_ticket WHERE id = ?", ticketId);
        assertEquals("PENDING", saved.get("status"));
        assertEquals(0, ((Number) saved.get("version")).intValue());
        assertEquals(0, ((Number) saved.get("is_escalated")).intValue());
        assertNotNull(saved.get("submitted_at"));
        assertNull(saved.get("handler_id"));
        assertNull(saved.get("accepted_at"));
        assertNull(saved.get("first_replied_at"));
        failsWith(1062, INSERT_TICKET, reviewId);
        db.update("UPDATE feedback_ticket SET review_id = NULL WHERE id = ?", ticketId);
        ticket(null);
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM feedback_ticket WHERE review_id IS NULL", Integer.class));
        failsWith(3819, "UPDATE feedback_ticket SET problem_types = '{}' WHERE id = ?", ticketId);
        failsWith(3819, "UPDATE feedback_ticket SET status = 'pending' WHERE id = ?", ticketId);
        failsWith(3819, "UPDATE feedback_ticket SET version = -1 WHERE id = ?", ticketId);
        failsWith(3819, "UPDATE feedback_ticket SET is_escalated = 2 WHERE id = ?", ticketId);
        for (String status : List.of("PENDING", "ACCEPTED", "PROCESSING", "REPLIED", "CLOSED", "REJECTED")) {
            assertEquals(1, db.update("UPDATE feedback_ticket SET status = ? WHERE id = ?", status, ticketId));
        }
    }

    @Test
    void logsSupportCreationAndSystemClosureWithoutMixingPublicAndInternalNotes() {
        long id = ticket(null);
        db.update("""
                INSERT INTO ticket_log(ticket_id, to_status, operator_id, public_note, internal_remark)
                VALUES (?, 'PENDING', 11, '已提交', '内部备注')
                """, id);
        var saved = db.queryForMap("SELECT * FROM ticket_log WHERE ticket_id = ?", id);
        assertNull(saved.get("from_status"));
        assertEquals("已提交", saved.get("public_note"));
        assertEquals("内部备注", saved.get("internal_remark"));
        assertEquals(1, db.update("""
                INSERT INTO ticket_log(ticket_id, from_status, to_status) VALUES (?, 'REPLIED', 'CLOSED')
                """, id));
        failsWith(3819, "INSERT INTO ticket_log(ticket_id, to_status) VALUES (?, 'UNKNOWN')", id);
        failsWith(3819, "UPDATE ticket_log SET from_status = 'UNKNOWN' WHERE ticket_id = ?", id);
    }

    @Test
    void reservedTablesAcceptImagesSupervisionAndUniqueReports() {
        long reviewId = review();
        long ticketId = ticket(reviewId);
        assertEquals(1, db.update("""
                INSERT INTO review_image(review_id, image_url, sort_order) VALUES (?, 'https://example.com/review.png', 0)
                """, reviewId));
        for (String stage : List.of("ACCEPT_48H", "REPLY_72H")) {
            assertEquals(1, db.update("""
                    INSERT INTO ticket_supervision(ticket_id, supervisor_id, overdue_stage, note)
                    VALUES (?, 51, ?, '请跟进')
                    """, ticketId, stage));
        }
        failsWith(3819, "UPDATE ticket_supervision SET overdue_stage = 'UNKNOWN' WHERE ticket_id = ?", ticketId);
        String report = "INSERT INTO content_report(review_id, reporter_id, report_type) VALUES (?, ?, ?)";
        assertEquals(1, db.update(report, reviewId, 12, "SPAM"));
        assertEquals("PENDING", db.queryForObject("SELECT audit_status FROM content_report", String.class));
        failsWith(1062, report, reviewId, 12, "ABUSE");
        assertEquals(1, db.update(report, reviewId, 13, "OFF_TOPIC"));
        assertEquals(1, db.update(report, reviewId, 14, "FALSE_INFO"));
        failsWith(3819, report, reviewId, 15, "UNKNOWN");
        failsWith(3819, "UPDATE content_report SET audit_status = 'UNKNOWN' WHERE review_id = ?", reviewId);
        assertEquals(1, db.update("UPDATE content_report SET audit_status = 'APPROVED_HIDE' WHERE reporter_id = 12"));
        assertEquals(1, db.update("UPDATE content_report SET audit_status = 'REJECTED' WHERE reporter_id = 13"));
    }

    @Test
    void reviewTicketAndInitialLogRollBackTogether() throws SQLException {
        long reviewId = review();
        long ticketId = ticket(reviewId);
        db.update("INSERT INTO ticket_log(ticket_id, to_status, operator_id) VALUES (?, 'PENDING', 11)", ticketId);
        failsWith(3819, "UPDATE review SET taste_score = 0 WHERE id = ?", reviewId);
        connection.rollback();
        for (String table : List.of("review", "feedback_ticket", "ticket_log")) {
            assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class));
        }
    }
}
