CREATE TABLE IF NOT EXISTS seckill_activity (
    activity_id BIGINT PRIMARY KEY,
    activity_name VARCHAR(100) NOT NULL,
    start_time DATETIME NOT NULL,
    end_time DATETIME NOT NULL,
    status TINYINT NOT NULL DEFAULT 0,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP
);


CREATE TABLE IF NOT EXISTS seckill_product (
    seckill_product_id BIGINT PRIMARY KEY,
    activity_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,

    seckill_price DECIMAL(10,2) NOT NULL,
    seckill_stock INT NOT NULL,
    limit_per_user INT NOT NULL DEFAULT 1,

    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,

    UNIQUE KEY uk_activity_product(activity_id, product_id)
);

CREATE TABLE IF NOT EXISTS seckill_stock_return (
    source_type VARCHAR(16) NOT NULL,
    source_id BIGINT NOT NULL,
    returned_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (source_type, source_id)
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS seckill_stock_preparation (
    seckill_product_id BIGINT PRIMARY KEY,
    expire_time_ms BIGINT NOT NULL,
    checkout_product TEXT NOT NULL,
    next_attempt_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_preparation_due (next_attempt_at, seckill_product_id)
) ENGINE = InnoDB;
