CREATE TABLE seckill_activity (
    activity_id BIGINT PRIMARY KEY,
    activity_name VARCHAR(100) NOT NULL,
    start_time DATETIME NOT NULL,
    end_time DATETIME NOT NULL,
    status TINYINT NOT NULL DEFAULT 0,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP
);


CREATE TABLE seckill_product (
    seckill_product_id BIGINT PRIMARY KEY,
    activity_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,

    seckill_price DECIMAL(10,2) NOT NULL,
    seckill_stock INT NOT NULL,
    limit_per_user INT NOT NULL DEFAULT 1,

    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,

    UNIQUE KEY uk_activity_product(activity_id, product_id)
);