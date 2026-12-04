package org.smartmall.seckill_service.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class Product {

    private Long productId;

    private Long typeId;

    private String productName;

    private BigDecimal price;

    private Integer stock;

    private String imageUrl;

    private String description;

    private String brand;

    private String keywords;

    private Integer sales;

    private Integer status;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}