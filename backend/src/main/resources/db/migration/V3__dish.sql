CREATE TABLE canteen (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(64) NOT NULL,
    location VARCHAR(128) NULL,
    open_hours VARCHAR(128) NULL,
    description VARCHAR(500) NULL,
    min_price_cents INT UNSIGNED NULL,
    max_price_cents INT UNSIGNED NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_canteen_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE stall (
    id BIGINT NOT NULL AUTO_INCREMENT,
    canteen_id BIGINT NOT NULL,
    name VARCHAR(64) NOT NULL,
    floor_location VARCHAR(64) NULL,
    open_hours VARCHAR(128) NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_stall_canteen_name (canteen_id, name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE dish_archive (
    id BIGINT NOT NULL AUTO_INCREMENT,
    dish_name VARCHAR(64) NOT NULL,
    category VARCHAR(32) NOT NULL,
    description VARCHAR(500) NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    merged_into_id BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_archive_status_name (status, dish_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE stall_dish (
    id BIGINT NOT NULL AUTO_INCREMENT,
    stall_id BIGINT NOT NULL,
    dish_archive_id BIGINT NOT NULL,
    price_cents INT UNSIGNED NOT NULL,
    supply_status VARCHAR(24) NOT NULL DEFAULT 'AVAILABLE',
    listing_status VARCHAR(16) NOT NULL DEFAULT 'LISTED',
    limited_start_at DATETIME NULL,
    limited_end_at DATETIME NULL,
    version INT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_stall_dish (stall_id, dish_archive_id),
    KEY idx_stall_dish_listing_status (listing_status, supply_status, stall_id),
    KEY idx_stall_dish_limited_end (supply_status, limited_end_at),
    CONSTRAINT chk_stall_dish_price CHECK (price_cents > 0),
    CONSTRAINT chk_stall_dish_limited_window CHECK (
        (supply_status IN ('REGULAR_LIMITED', 'TRIAL_LIMITED')
            AND limited_start_at IS NOT NULL AND limited_end_at IS NOT NULL AND limited_start_at < limited_end_at)
        OR (supply_status NOT IN ('REGULAR_LIMITED', 'TRIAL_LIMITED')
            AND limited_start_at IS NULL AND limited_end_at IS NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE price_history (
    id BIGINT NOT NULL AUTO_INCREMENT,
    stall_dish_id BIGINT NOT NULL,
    old_price_cents INT UNSIGNED NOT NULL,
    new_price_cents INT UNSIGNED NOT NULL,
    operator_id BIGINT NOT NULL,
    changed_at DATETIME NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_price_history_dish_time (stall_dish_id, changed_at DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
