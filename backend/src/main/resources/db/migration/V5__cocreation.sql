-- FR-321 同一菜品档案跨档口共用想尝票，撤票直接删除对应记录。
CREATE TABLE want_vote (
    id BIGINT NOT NULL AUTO_INCREMENT,
    student_id BIGINT NOT NULL,
    dish_archive_id BIGINT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_want_vote (student_id, dish_archive_id),
    KEY idx_want_vote_archive (dish_archive_id, student_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- FR-322 学生提交后进入待审核队列，通过后才对外展示。
CREATE TABLE dish_proposal (
    id BIGINT NOT NULL AUTO_INCREMENT,
    student_id BIGINT NOT NULL,
    expected_stall_id BIGINT NULL,
    proposed_name VARCHAR(64) NOT NULL,
    description VARCHAR(500) NOT NULL,
    review_status VARCHAR(16) COLLATE utf8mb4_0900_bin NOT NULL DEFAULT 'PENDING',
    reject_reason VARCHAR(500) NULL,
    auditor_id BIGINT NULL,
    audited_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_proposal_status_time (review_status, created_at ASC),
    CONSTRAINT chk_proposal_content CHECK (
        REGEXP_LIKE(proposed_name, '[^[:space:]]') AND REGEXP_LIKE(description, '[^[:space:]]')
    ),
    CONSTRAINT chk_proposal_audit CHECK (
        (review_status = 'PENDING' AND auditor_id IS NULL AND audited_at IS NULL AND reject_reason IS NULL)
        OR (review_status = 'APPROVED' AND auditor_id IS NOT NULL AND audited_at IS NOT NULL AND reject_reason IS NULL)
        OR (review_status = 'REJECTED' AND auditor_id IS NOT NULL AND audited_at IS NOT NULL
            -- 这里只拦常见空白。完整校验沿用审核服务的 String.strip()，避免误拒不换行空格。
            AND reject_reason IS NOT NULL AND REGEXP_LIKE(reject_reason, '[^ \t\r\n　]'))
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE proposal_vote (
    id BIGINT NOT NULL AUTO_INCREMENT,
    proposal_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_proposal_vote (proposal_id, student_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- FR-323～325 按档口菜品发起试供，按菜品档案汇总已结束活动。
CREATE TABLE trial_supply (
    id BIGINT NOT NULL AUTO_INCREMENT,
    stall_dish_id BIGINT NOT NULL,
    dish_archive_id BIGINT NOT NULL,
    creator_id BIGINT NOT NULL,
    start_at DATETIME(6) NOT NULL,
    end_at DATETIME(6) NOT NULL,
    description VARCHAR(500) NULL,
    status VARCHAR(16) COLLATE utf8mb4_0900_bin NOT NULL DEFAULT 'IN_PROGRESS',
    ended_at DATETIME(6) NULL,
    promoted_at DATETIME(6) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    -- 仅进行中的试供占用唯一键，同一档口菜品可保留多次历史记录。
    UNIQUE KEY uk_trial_active_stall_dish ((CASE WHEN status = 'IN_PROGRESS' THEN stall_dish_id ELSE NULL END)),
    KEY idx_trial_stall_status (stall_dish_id, status),
    KEY idx_trial_status_end (status, end_at),
    KEY idx_trial_archive_status (dish_archive_id, status),
    -- 计划时长为 24 至 336 小时，手动提前结束只写 ended_at。
    CONSTRAINT chk_trial_duration CHECK (
        TIMESTAMPDIFF(MICROSECOND, start_at, end_at) BETWEEN 86400000000 AND 1209600000000
    ),
    CONSTRAINT chk_trial_status_time CHECK (
        (status = 'IN_PROGRESS' AND ended_at IS NULL AND promoted_at IS NULL)
        OR (status = 'ENDED' AND ended_at IS NOT NULL AND promoted_at IS NULL)
        OR (status = 'PROMOTED' AND ended_at IS NOT NULL AND promoted_at IS NOT NULL AND promoted_at >= ended_at)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 定向反馈归属于单次试供，不写入普通评价表。
CREATE TABLE trial_feedback (
    id BIGINT NOT NULL AUTO_INCREMENT,
    trial_supply_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    taste_score TINYINT NOT NULL,
    price_score TINYINT NOT NULL,
    portion_score TINYINT NOT NULL,
    supply_score TINYINT NOT NULL,
    hygiene_score TINYINT NOT NULL,
    want_promote TINYINT NOT NULL,
    comment VARCHAR(500) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_trial_feedback (trial_supply_id, student_id),
    CONSTRAINT chk_trial_feedback_scores CHECK (
        taste_score BETWEEN 1 AND 5 AND price_score BETWEEN 1 AND 5 AND portion_score BETWEEN 1 AND 5
        AND supply_score BETWEEN 1 AND 5 AND hygiene_score BETWEEN 1 AND 5
    ),
    CONSTRAINT chk_trial_feedback_promote CHECK (want_promote IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
