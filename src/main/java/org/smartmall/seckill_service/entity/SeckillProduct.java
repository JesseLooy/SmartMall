package org.smartmall.seckill_service.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class SeckillProduct {

    private Long seckillProductId;

    private String activityId;

    private Long productId;

    private BigDecimal seckillPrice;

    private Integer seckillStock;

    private Integer limitPerUser;

    private LocalDateTime createTime;
}