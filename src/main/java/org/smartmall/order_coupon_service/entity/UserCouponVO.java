package org.smartmall.order_coupon_service.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class UserCouponVO {

    private String userCouponId;
    private String couponId;

    private String name;
    private Integer type;
    private BigDecimal thresholdAmount;
    private BigDecimal discountAmount;

    private Integer userCouponStatus;

    private LocalDateTime receiveTime;
    private LocalDateTime useTime;
    private String orderId;

    private LocalDateTime useStartTime;
    private LocalDateTime expireTime;
}