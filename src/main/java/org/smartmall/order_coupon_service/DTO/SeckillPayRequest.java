package org.smartmall.order_coupon_service.DTO;

import lombok.Data;

@Data
public class SeckillPayRequest {

    private Long orderId;
    private Long seckillProductId;

    private Integer quantity;

    private String payType;
}
