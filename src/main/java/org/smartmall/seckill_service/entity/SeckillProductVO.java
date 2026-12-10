package org.smartmall.seckill_service.entity;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class SeckillProductVO {

    // 秒杀信息
    private String seckillProductId;

    private String activityId;

    private BigDecimal seckillPrice;

    private Integer seckillStock;

    private Integer limitPerUser;

    // 活动信息
    private String activityName;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    // 商品信息
    private Long productId;

    private String productName;

    private BigDecimal originalPrice;

    private String imageUrl;

    private String description;

    private String brand;

    private Integer sales;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String orderId;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String orderStatus;
}