CREATE TABLE review (
    id BIGINT NOT NULL AUTO_INCREMENT,
    student_id BIGINT NOT NULL,
    stall_dish_id BIGINT NOT NULL,
    dish_archive_id BIGINT NOT NULL,
    review_date DATE NOT NULL,
    taste_score TINYINT NOT NULL,
    price_score TINYINT NOT NULL,
    portion_score TINYINT NOT NULL,
    supply_score TINYINT NOT NULL,
    hygiene_score TINYINT NOT NULL,
    content VARCHAR(1000) NULL,
    problem_types JSON NOT NULL DEFAULT (JSON_ARRAY()),
    is_edited TINYINT NOT NULL DEFAULT 0,
    visibility_status VARCHAR(32) COLLATE utf8mb4_0900_bin NOT NULL DEFAULT 'VISIBLE',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_review_student_dish_date (student_id, stall_dish_id, review_date),
    KEY idx_review_dish_vis_time (stall_dish_id, visibility_status, created_at DESC),
    KEY idx_review_archive_vis_date (dish_archive_id, visibility_status, review_date),
    CONSTRAINT chk_review_scores CHECK (
        taste_score BETWEEN 1 AND 5 AND price_score BETWEEN 1 AND 5 AND portion_score BETWEEN 1 AND 5
        AND supply_score BETWEEN 1 AND 5 AND hygiene_score BETWEEN 1 AND 5
    ),
    CONSTRAINT chk_review_problem_types CHECK (JSON_TYPE(problem_types) = 'ARRAY'),
    CONSTRAINT chk_review_edited CHECK (is_edited IN (0, 1)),
    CONSTRAINT chk_review_visibility CHECK (visibility_status IN ('VISIBLE', 'HIDDEN_BY_REPORT', 'DELETED_BY_USER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- FR-218 预留表，接入对象存储前不写入图片。
CREATE TABLE review_image (
    id BIGINT NOT NULL AUTO_INCREMENT,
    review_id BIGINT NOT NULL,
    image_url VARCHAR(512) NOT NULL,
    sort_order TINYINT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_review_image_review_sort (review_id, sort_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE feedback_ticket (
    id BIGINT NOT NULL AUTO_INCREMENT,
    review_id BIGINT NULL,
    stall_dish_id BIGINT NOT NULL,
    stall_id BIGINT NOT NULL,
    canteen_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    problem_types JSON NOT NULL,
    status VARCHAR(16) COLLATE utf8mb4_0900_bin NOT NULL DEFAULT 'PENDING',
    handler_id BIGINT NULL,
    submitted_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    accepted_at DATETIME NULL,
    first_replied_at DATETIME NULL,
    closed_at DATETIME NULL,
    reply_content VARCHAR(1000) NULL,
    reject_reason VARCHAR(500) NULL,
    is_escalated TINYINT NOT NULL DEFAULT 0,
    version INT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    -- 删除评价后解绑为 NULL，保留各自的处理历史。
    UNIQUE KEY uk_ticket_review (review_id),
    KEY idx_ticket_canteen_status_sub (canteen_id, status, submitted_at),
    KEY idx_ticket_status_acc (status, accepted_at),
    KEY idx_ticket_author_time (author_id, created_at DESC),
    CONSTRAINT chk_ticket_problem_types CHECK (JSON_TYPE(problem_types) = 'ARRAY'),
    CONSTRAINT chk_ticket_status CHECK (status IN ('PENDING', 'ACCEPTED', 'PROCESSING', 'REPLIED', 'CLOSED', 'REJECTED')),
    CONSTRAINT chk_ticket_escalated CHECK (is_escalated IN (0, 1)),
    CONSTRAINT chk_ticket_version CHECK (version >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE ticket_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    ticket_id BIGINT NOT NULL,
    -- 首次建单没有前置状态；自动关闭等系统操作没有账号 ID。
    from_status VARCHAR(16) COLLATE utf8mb4_0900_bin NULL,
    to_status VARCHAR(16) COLLATE utf8mb4_0900_bin NOT NULL,
    operator_id BIGINT NULL,
    public_note VARCHAR(500) NULL,
    internal_remark VARCHAR(500) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_ticket_log_ticket_time (ticket_id, created_at),
    CONSTRAINT chk_ticket_log_from_status CHECK (
        from_status IN ('PENDING', 'ACCEPTED', 'PROCESSING', 'REPLIED', 'CLOSED', 'REJECTED')
    ),
    CONSTRAINT chk_ticket_log_to_status CHECK (
        to_status IN ('PENDING', 'ACCEPTED', 'PROCESSING', 'REPLIED', 'CLOSED', 'REJECTED')
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE ticket_supervision (
    id BIGINT NOT NULL AUTO_INCREMENT,
    ticket_id BIGINT NOT NULL,
    supervisor_id BIGINT NOT NULL,
    overdue_stage VARCHAR(16) COLLATE utf8mb4_0900_bin NOT NULL,
    note VARCHAR(500) NULL,
    supervised_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_supervision_ticket_time (ticket_id, supervised_at),
    CONSTRAINT chk_supervision_stage CHECK (overdue_stage IN ('ACCEPT_48H', 'REPLY_72H'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE content_report (
    id BIGINT NOT NULL AUTO_INCREMENT,
    review_id BIGINT NOT NULL,
    reporter_id BIGINT NOT NULL,
    report_type VARCHAR(16) COLLATE utf8mb4_0900_bin NOT NULL,
    report_desc VARCHAR(500) NULL,
    audit_status VARCHAR(16) COLLATE utf8mb4_0900_bin NOT NULL DEFAULT 'PENDING',
    auditor_id BIGINT NULL,
    audit_reason VARCHAR(500) NULL,
    audited_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_report_review_reporter (review_id, reporter_id),
    KEY idx_report_status_time (audit_status, created_at ASC),
    CONSTRAINT chk_report_type CHECK (report_type IN ('SPAM', 'ABUSE', 'OFF_TOPIC', 'FALSE_INFO')),
    CONSTRAINT chk_report_audit_status CHECK (audit_status IN ('PENDING', 'APPROVED_HIDE', 'REJECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
