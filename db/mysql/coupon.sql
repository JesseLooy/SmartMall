CREATE TABLE IF NOT EXISTS coupon (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',

    coupon_id BIGINT UNSIGNED NOT NULL COMMENT '业务优惠券ID',

    name VARCHAR(64) NOT NULL COMMENT '优惠券名称',

    type TINYINT NOT NULL DEFAULT 1 COMMENT '类型：1满减 2无门槛',

    threshold_amount DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '使用门槛金额',

    discount_amount DECIMAL(10,2) NOT NULL COMMENT '优惠金额',

    total_stock INT UNSIGNED NOT NULL COMMENT '总库存',

    remain_stock INT UNSIGNED NOT NULL COMMENT '剩余库存',

    limit_per_user INT UNSIGNED NOT NULL DEFAULT 1 COMMENT '每个用户最多领取数量',

    receive_start_time DATETIME NOT NULL COMMENT '开始领取时间',

    receive_end_time DATETIME NOT NULL COMMENT '结束领取时间',

    use_start_time DATETIME NOT NULL COMMENT '开始使用时间',

    use_end_time DATETIME NOT NULL COMMENT '使用截止时间',

    status TINYINT NOT NULL DEFAULT 1 COMMENT '状态：0未发布 1可领取 2已结束 3已下架',

    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,

    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP,

    PRIMARY KEY (id),
    UNIQUE KEY uk_coupon_id (coupon_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;






CREATE TABLE IF NOT EXISTS user_coupon (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据库主键',

    user_coupon_id BIGINT UNSIGNED NOT NULL COMMENT '用户优惠券业务ID',

    user_id BIGINT UNSIGNED NOT NULL COMMENT '用户ID',

    coupon_id BIGINT UNSIGNED NOT NULL COMMENT '优惠券ID',

    status TINYINT NOT NULL DEFAULT 0 COMMENT '状态：0未使用 1已使用 2已过期',

    receive_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '领取时间',

    use_time DATETIME DEFAULT NULL COMMENT '使用时间',

    order_id BIGINT UNSIGNED DEFAULT NULL COMMENT '使用该优惠券的订单ID',

    expire_time DATETIME NOT NULL COMMENT '过期时间',

    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,

    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP,

    PRIMARY KEY (id),

    UNIQUE KEY uk_user_coupon_id (user_coupon_id),

    KEY idx_user_id_status (user_id, status),

    KEY idx_coupon_id (coupon_id)

) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS coupon_claim_result (
    coupon_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    request_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    user_coupon_id BIGINT UNSIGNED DEFAULT NULL,
    reason VARCHAR(100) DEFAULT NULL,
    PRIMARY KEY (coupon_id, user_id, request_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- The old code only decremented Redis. Reconcile against all issued coupons without raising SQL stock.
UPDATE coupon c
JOIN (
    SELECT coupon_id, COUNT(*) AS issued
    FROM user_coupon
    GROUP BY coupon_id
) history ON history.coupon_id = c.coupon_id
SET c.remain_stock = LEAST(c.remain_stock, GREATEST(CAST(c.total_stock AS SIGNED) - history.issued, 0));
