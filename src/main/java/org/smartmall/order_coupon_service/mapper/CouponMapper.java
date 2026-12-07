package org.smartmall.order_coupon_service.mapper;

import org.apache.ibatis.annotations.*;
import org.smartmall.order_coupon_service.entity.Coupon;
import org.smartmall.order_coupon_service.entity.Coupon.CouponClaim;
import org.smartmall.order_coupon_service.entity.UserCouponVO;

import java.util.List;

@Mapper
public interface CouponMapper {

    String ACTIVE_STOCK = """
        SELECT coupon_id, remain_stock, limit_per_user, UNIX_TIMESTAMP(receive_end_time) AS receive_end
        FROM coupon
        WHERE status = 1 AND NOW() BETWEEN receive_start_time AND receive_end_time
        """;

    @Select(ACTIVE_STOCK)
    List<CouponClaim.Stock> selectActiveCouponStock();

    @Select(ACTIVE_STOCK + " AND coupon_id = #{couponId}")
    CouponClaim.Stock selectActiveCouponStockById(long couponId);

    @Select("""
        SELECT remain_stock, limit_per_user,
               (status = 1 AND #{requestedAt}
                   BETWEEN UNIX_TIMESTAMP(receive_start_time) AND UNIX_TIMESTAMP(receive_end_time)) AS receivable
        FROM coupon
        WHERE coupon_id = #{couponId}
        FOR UPDATE
        """)
    CouponClaim.Quota lockCoupon(@Param("couponId") long couponId, @Param("requestedAt") long requestedAt);

    @Update("""
        UPDATE coupon SET remain_stock = remain_stock - 1
        WHERE coupon_id = #{couponId} AND remain_stock > 0
        """)
    int decreaseCouponStock(long couponId);

    @Select("""
        SELECT user_coupon_id, reason
        FROM coupon_claim_result
        WHERE coupon_id = #{couponId} AND user_id = #{userId} AND request_id = #{requestId}
        """)
    CouponClaim.Result findClaimResult(@Param("couponId") long couponId, @Param("userId") long userId,
                                       @Param("requestId") String requestId);

    @Insert("""
        INSERT INTO coupon_claim_result (coupon_id, user_id, request_id, user_coupon_id, reason)
        VALUES (#{claim.couponId}, #{claim.userId}, #{claim.requestId},
                #{result.userCouponId}, #{result.reason})
        """)
    void insertClaimResult(@Param("claim") CouponClaim claim, @Param("result") CouponClaim.Result result);

    @Select("""
    SELECT *
    FROM coupon
    WHERE status = 1
      AND receive_start_time <= NOW()
      AND receive_end_time >= NOW()
    """)
    List<Coupon> selectCouponList();


    @Select("""
    SELECT COUNT(*)
    FROM user_coupon
    WHERE user_id = #{userId}
      AND coupon_id = #{couponId}
    """)
    int countUserCoupon(@Param("userId") long userId, @Param("couponId") long couponId);

    @Insert("""
    INSERT INTO user_coupon (
        user_id,
        coupon_id,
        status,
        receive_time,
        expire_time,
        user_coupon_id
    )
    SELECT
        #{userId},
        #{couponId},
        0,
        NOW(),
        use_end_time,
        #{userCouponId}
    FROM coupon
    WHERE coupon_id = #{couponId}
""")
    int receiveCoupon(@Param("userId") long userId, @Param("couponId") long couponId,
                      @Param("userCouponId") long userCouponId);





    @Select("""
        <script>
        SELECT
            CAST(uc.user_coupon_id AS CHAR) AS userCouponId,
            CAST(uc.coupon_id AS CHAR) AS couponId,

            c.name AS name,
            c.type AS type,
            c.threshold_amount AS thresholdAmount,
            c.discount_amount AS discountAmount,

            CASE
                WHEN uc.status = 0
                     AND uc.expire_time &lt; NOW()
                THEN 2
                ELSE uc.status
            END AS userCouponStatus,

            uc.receive_time AS receiveTime,
            uc.use_time AS useTime,
            CAST(uc.order_id AS CHAR) AS orderId,

            c.use_start_time AS useStartTime,
            uc.expire_time AS expireTime

        FROM user_coupon uc
        INNER JOIN coupon c
            ON c.coupon_id = uc.coupon_id

        WHERE uc.user_id = #{userId}

        <choose>
            <when test="status == null or status == 0">
                AND uc.status = 0
                AND uc.expire_time &gt;= NOW()
            </when>

            <when test="status == 1">
                AND uc.status = 1
            </when>

            <when test="status == 2">
                AND (
                    uc.status = 2
                    OR (
                        uc.status = 0
                        AND uc.expire_time &lt; NOW()
                    )
                )
            </when>

            <otherwise>
                AND 1 = 0
            </otherwise>
        </choose>

        ORDER BY
            CASE
                WHEN #{status} = 0 OR #{status} IS NULL
                THEN uc.expire_time
            END ASC,
            uc.receive_time DESC
        </script>
        """)
    List<UserCouponVO> selectMyCoupons(
            @Param("userId") Long userId,
            @Param("status") Integer status
    );
}
