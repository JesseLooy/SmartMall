package org.smartmall.order_coupon_service.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.regex.Pattern;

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

    public record CouponClaim(long couponId, long userId, String requestId, long userCouponId, long requestedAt) {
        public static final String STREAM = "coupon:{coupon-claims}:stream";
        public static final String GROUP = "coupon-rocketmq";
        public static final String TOPIC = "coupon-claim-topic";

        private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

        public CouponClaim {
            if (couponId <= 0 || userId <= 0 || !validRequestId(requestId) || userCouponId <= 0 || requestedAt <= 0) {
                throw new IllegalArgumentException("Invalid coupon claim");
            }
        }

        public static boolean validRequestId(String value) {
            return value != null && REQUEST_ID.matcher(value).matches();
        }

        public static String stockKey(long couponId) {
            return "coupon:{coupon-claims}:stock:" + couponId;
        }

        public static String requestField(long userId, String requestId) {
            return "request:" + userId + ":" + requestId;
        }

        public record Stock(long couponId, int remainStock, int limitPerUser, long receiveEnd) {
        }

        public record Quota(int remainStock, int limitPerUser, boolean receivable) {
        }

        public record Result(Long userCouponId, String reason) {
        }
    }
}
