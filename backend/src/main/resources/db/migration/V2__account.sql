CREATE TABLE account (
    id BIGINT NOT NULL AUTO_INCREMENT,
    account_type VARCHAR(16) NOT NULL,
    role VARCHAR(32) NOT NULL,
    wechat_openid VARCHAR(64) NULL,
    username VARCHAR(64) NULL,
    password_hash VARCHAR(100) NULL,
    must_change_password TINYINT NOT NULL DEFAULT 0,
    nickname VARCHAR(64) NOT NULL,
    bound_canteen_id BIGINT NULL,
    bound_stall_id BIGINT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_account_openid (wechat_openid),
    UNIQUE KEY uk_account_username (username),
    KEY idx_account_role_status (role, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_session (
    id BIGINT NOT NULL AUTO_INCREMENT,
    account_id BIGINT NOT NULL,
    jti VARCHAR(64) NOT NULL,
    client_type VARCHAR(16) NOT NULL,
    issued_at DATETIME NOT NULL,
    expired_at DATETIME NOT NULL,
    revoked_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_session_jti (jti),
    KEY idx_session_account_revoked (account_id, revoked_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE notification (
    id BIGINT NOT NULL AUTO_INCREMENT,
    receiver_id BIGINT NOT NULL,
    ticket_id BIGINT NULL,
    biz_type VARCHAR(32) NOT NULL,
    title VARCHAR(120) NOT NULL,
    content VARCHAR(500) NOT NULL,
    is_read TINYINT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_noti_receiver_read_time (receiver_id, is_read, created_at DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
