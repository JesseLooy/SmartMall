CREATE TABLE IF NOT EXISTS order_info (
    order_id            BIGINT         NOT NULL COMMENT '订单主键，建议使用雪花 ID',
    order_no            VARCHAR(64)    NOT NULL COMMENT '对外展示的订单编号',
    user_id             BIGINT         NOT NULL COMMENT '下单用户 ID',
    seckill_product_id  BIGINT         NOT NULL COMMENT '秒杀商品记录 ID',
    product_id          BIGINT         NOT NULL COMMENT '普通商品 ID',
    user_coupon_id      BIGINT         NULL COMMENT '用户优惠券记录 ID',
    quantity            INT UNSIGNED   NOT NULL DEFAULT 1 COMMENT '购买数量',
    seckill_price       DECIMAL(10, 2) NOT NULL COMMENT '秒杀单价',
    total_amount        DECIMAL(12, 2) NOT NULL COMMENT '优惠前总金额',
    discount_amount     DECIMAL(12, 2) NOT NULL DEFAULT 0.00 COMMENT '优惠金额',
    pay_amount          DECIMAL(12, 2) NOT NULL COMMENT '实际支付金额',
    status              VARCHAR(20)    NOT NULL DEFAULT 'PENDING'
        COMMENT 'PENDING待支付、PAID已支付、CANCELLED已取消、CLOSED已关闭、REFUNDING退款中、REFUNDED已退款',
    pay_type            VARCHAR(20)    NOT NULL DEFAULT 'ALIPAY' COMMENT '支付方式',
    alipay_trade_no     VARCHAR(64)    NULL COMMENT '支付宝交易号',
    payment_form_issued BOOLEAN        NULL COMMENT 'NULL为旧订单，0为未发支付表单，1为已发带截止时间的表单',
    pay_time            DATETIME       NULL COMMENT '支付时间',
    expire_time         DATETIME       NOT NULL COMMENT '支付过期时间',
    create_time         DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time         DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',

    PRIMARY KEY (order_id),
    UNIQUE KEY uk_order_no (order_no),
    UNIQUE KEY uk_alipay_trade_no (alipay_trade_no),
    KEY idx_user_create_time (user_id, create_time),
    KEY idx_seckill_product_id (seckill_product_id),
    KEY idx_user_coupon_id (user_coupon_id),
    KEY idx_status_expire_time (status, expire_time)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '秒杀订单表';

-- 已有库迁移。旧记录保留 NULL，取消时须确认支付宝端已关闭。
SET @mall_add_payment_form_issued = IF(
    EXISTS(SELECT 1 FROM information_schema.COLUMNS
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_info' AND COLUMN_NAME = 'payment_form_issued'),
    'SELECT 1',
    'ALTER TABLE order_info ADD COLUMN payment_form_issued BOOLEAN NULL'
);
PREPARE mall_order_migration FROM @mall_add_payment_form_issued;
EXECUTE mall_order_migration;
DEALLOCATE PREPARE mall_order_migration;
