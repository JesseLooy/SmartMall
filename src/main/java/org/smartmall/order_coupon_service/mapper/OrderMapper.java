package org.smartmall.order_coupon_service.mapper;

import org.apache.ibatis.annotations.*;
import org.smartmall.rpc.dto.Order;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Mapper
public interface OrderMapper {

    @Insert("""
        INSERT INTO order_info (
            order_id,
            order_no,
            user_id,
            seckill_product_id,
            product_id,
            user_coupon_id,
            quantity,
            seckill_price,
            total_amount,
            discount_amount,
            pay_amount,
            status,
            pay_type,
            alipay_trade_no,
            payment_form_issued,
            pay_time,
            expire_time
        ) VALUES (
            #{orderId},
            #{orderNo},
            #{userId},
            #{seckillProductId},
            #{productId},
            #{userCouponId},
            #{quantity},
            #{seckillPrice},
            #{totalAmount},
            #{discountAmount},
            #{payAmount},
            #{status},
            #{payType},
            #{alipayTradeNo},
            #{paymentFormIssued},
            #{payTime},
            #{expireTime}
        )
        """)
    int insert(Order order);

    default Order persistReservation(Order order) {
        try {
            insert(order);
            return order;
        } catch (DuplicateKeyException conflict) {
            Order existing = getOrderById(order.getOrderId().toString());
            if (existing == null || !Objects.equals(existing.getOrderNo(), order.getOrderNo())
                    || !Objects.equals(existing.getUserId(), order.getUserId())
                    || !Objects.equals(existing.getSeckillProductId(), order.getSeckillProductId())) {
                throw conflict;
            }
            return existing;
        }
    }

    @Select("""
    SELECT
        o.order_id AS orderId,
        o.order_no AS orderNo,
        o.user_id AS userId,
        o.seckill_product_id AS seckillProductId,
        o.product_id AS productId,
        o.user_coupon_id AS userCouponId,

        o.quantity AS quantity,
        o.seckill_price AS seckillPrice,
        o.total_amount AS totalAmount,
        o.discount_amount AS discountAmount,
        o.pay_amount AS payAmount,

        o.status AS status,
        o.pay_type AS payType,
        o.alipay_trade_no AS alipayTradeNo,

        o.pay_time AS payTime,
        o.expire_time AS expireTime,
        o.create_time AS createTime,
        o.update_time AS updateTime,

        p.product_name AS productName,
        p.price AS originalPrice,
        p.image_url AS imageUrl,
        p.description AS productDescription,
        p.brand AS brand

    FROM order_info o

    LEFT JOIN product p
        ON o.product_id = p.product_id

    WHERE o.user_id = #{userId}

    ORDER BY o.create_time DESC
""")
    List<Order> selectAll(String userId);


    @Select("""
    SELECT
        o.order_id AS orderId,
        o.order_no AS orderNo,
        o.user_id AS userId,
        o.seckill_product_id AS seckillProductId,
        o.product_id AS productId,
        o.user_coupon_id AS userCouponId,

        o.quantity AS quantity,
        o.seckill_price AS seckillPrice,
        o.total_amount AS totalAmount,
        o.discount_amount AS discountAmount,
        o.pay_amount AS payAmount,

        o.status AS status,
        o.pay_type AS payType,
        o.alipay_trade_no AS alipayTradeNo,

        o.pay_time AS payTime,
        o.expire_time AS expireTime,
        o.create_time AS createTime,
        o.update_time AS updateTime,

        p.product_name AS productName,
        p.price AS originalPrice,
        p.image_url AS imageUrl,
        p.description AS productDescription,
        p.brand AS brand

    FROM order_info o

    LEFT JOIN product p
        ON o.product_id = p.product_id

    WHERE o.user_id = #{userId}
      AND (o.status = #{status}
           OR (#{status} IN ('CANCELED', 'CANCELLED') AND o.status IN ('CANCELED', 'CANCELLED')))

    ORDER BY o.create_time DESC
""")
    List<Order> select(
            @Param("userId") String userId,
            @Param("status") String status
    );


    @Select("""
    SELECT
        o.order_id AS orderId,
        o.order_no AS orderNo,
        o.user_id AS userId,
        o.seckill_product_id AS seckillProductId,
        o.product_id AS productId,
        o.user_coupon_id AS userCouponId,

        o.quantity AS quantity,
        o.seckill_price AS seckillPrice,
        o.total_amount AS totalAmount,
        o.discount_amount AS discountAmount,
        o.pay_amount AS payAmount,

        o.status AS status,
        o.pay_type AS payType,
        o.alipay_trade_no AS alipayTradeNo,

        o.pay_time AS payTime,
        o.expire_time AS expireTime,
        o.create_time AS createTime,
        o.update_time AS updateTime,

        p.product_name AS productName,
        p.price AS originalPrice,
        p.image_url AS imageUrl,
        p.description AS productDescription,
        p.brand AS brand

    FROM order_info o

    LEFT JOIN product p
        ON o.product_id = p.product_id

    WHERE o.user_id = #{userId}
    AND o.order_id = #{orderId}
    ORDER BY o.create_time DESC
""")
    Order getOrderByOrderId(String userId, String orderId);

    @Update("""
        UPDATE order_info
        SET status = 'CANCELED',
            update_time = NOW()
        WHERE order_id = #{orderId}
        AND status = 'PENDING'
    """)
    int cancelOrder(String orderId);

    @Select("SELECT * FROM order_info WHERE order_id = #{orderId} FOR UPDATE")
    Order lockByOrderId(long orderId);

    @Select("SELECT * FROM order_info WHERE order_id = #{orderId} FOR UPDATE NOWAIT")
    Order tryLockByOrderId(long orderId);

    @Select("SELECT * FROM order_info WHERE order_no = #{orderNo} FOR UPDATE")
    Order lockByOrderNo(String orderNo);

    @Update("""
        UPDATE order_info SET payment_form_issued = TRUE
        WHERE order_id = #{orderId} AND payment_form_issued = FALSE
        """)
    void markPaymentFormIssued(long orderId);

    @Update("""
        UPDATE order_info
        SET status = 'PAID', alipay_trade_no = #{tradeNo}, pay_time = #{paidAt}, update_time = NOW()
        WHERE order_id = #{orderId} AND status = 'PENDING'
        """)
    int markPaid(@Param("orderId") long orderId, @Param("tradeNo") String tradeNo,
                 @Param("paidAt") LocalDateTime paidAt);

    @Select("""
        SELECT
            order_id,
            order_no,
            user_id,
            seckill_product_id,
            product_id,
            user_coupon_id,
            quantity,
            seckill_price,
            total_amount,
            discount_amount,
            pay_amount,
            status,
            pay_type,
            alipay_trade_no,
            payment_form_issued,
            pay_time,
            expire_time,
            create_time,
            update_time
        FROM order_info
        WHERE order_id = #{orderId};
    """)
    Order getOrderById(String orderId);
}
