package org.smartmall.rpc.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Order implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long orderId;

    private String orderNo;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long userId;

    private String seckillProductId;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long productId;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long userCouponId;

    private Integer quantity;

    private BigDecimal seckillPrice;

    private BigDecimal totalAmount;

    private BigDecimal discountAmount;

    private BigDecimal payAmount;

    private String status;

    private String payType;

    private String alipayTradeNo;

    // null marks legacy orders whose payment form may lack an absolute deadline.
    private Boolean paymentFormIssued;

    private LocalDateTime payTime;

    private LocalDateTime expireTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;


    // =========================
    // 前端展示字段
    // =========================

    /** 商品名称 */
    private String productName;

    /** 商品原价 */
    private BigDecimal originalPrice;

    /** 商品图片 */
    private String imageUrl;

    /** 商品描述 */
    private String productDescription;

    /** 商品品牌 */
    private String brand;
}
