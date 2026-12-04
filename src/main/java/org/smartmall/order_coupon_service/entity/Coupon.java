package org.smartmall.order_coupon_service.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class Coupon {

    private Long id;

    private Long couponId;

    private String name;

    /**
     * 1：满减券
     * 2：无门槛券
     */
    private Integer type;

    /**
     * 使用门槛
     * 例如满100减30，这里就是100
     */
    private BigDecimal thresholdAmount;

    /**
     * 优惠金额
     */
    private BigDecimal discountAmount;

    /**
     * 总库存
     */
    private Integer totalStock;

    /**
     * 剩余库存
     */
    private Integer remainStock;

    /**
     * 每人最多领取数量
     */
    private Integer limitPerUser;

    /**
     * 开始领取时间
     */
    private LocalDateTime receiveStartTime;

    /**
     * 结束领取时间
     */
    private LocalDateTime receiveEndTime;

    /**
     * 开始使用时间
     */
    private LocalDateTime useStartTime;

    /**
     * 使用截止时间
     */
    private LocalDateTime useEndTime;

    /**
     * 0：未发布
     * 1：可领取
     * 2：已结束
     * 3：已下架
     */
    private Integer status;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}