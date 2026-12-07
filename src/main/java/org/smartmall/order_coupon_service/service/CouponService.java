package org.smartmall.order_coupon_service.service;

import cn.hutool.core.lang.Snowflake;
import io.lettuce.core.Consumer;
import io.lettuce.core.LettuceFutures;
import io.lettuce.core.RedisFuture;
import io.lettuce.core.StreamMessage;
import io.lettuce.core.XAutoClaimArgs;
import io.lettuce.core.XGroupCreateArgs;
import io.lettuce.core.XReadArgs;
import io.lettuce.core.api.async.RedisStreamAsyncCommands;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.apache.rocketmq.spring.support.RocketMQHeaders;
import org.smartmall.common.Json;
import org.smartmall.common.ResponseResult;
import org.smartmall.order_coupon_service.entity.Coupon;
import org.smartmall.order_coupon_service.entity.Coupon.CouponClaim;
import org.smartmall.order_coupon_service.entity.UserCouponVO;
import org.smartmall.order_coupon_service.mapper.CouponMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

@Service
@Slf4j
@RequiredArgsConstructor
public class CouponService {
    private static final RedisScript<Long> RESERVE =
            RedisScript.of(new ClassPathResource("lua/receiveCoupon.lua"), Long.class);
    private final CouponMapper couponMapper;
    private final CouponStockInitializer stockInitializer;
    private final StringRedisTemplate redisTemplate;
    private final Snowflake snowflake;

    public ResponseResult<ClaimStatus> receiveCoupon(long userId, long couponId, String idempotencyKey) {
        String requestId = idempotencyKey == null ? UUID.randomUUID().toString() : idempotencyKey;
        if (!valid(userId, couponId, requestId)) {
            return ResponseResult.fail("领取参数或 Idempotency-Key 无效");
        }

        long userCouponId = snowflake.nextId();
        try {
            Long result = reserve(userId, couponId, requestId, userCouponId, "");
            if (Long.valueOf(3).equals(result)) {
                // 查询当前 requestId 已存在的结果
                var existing = couponMapper.findClaimResult(couponId, userId, requestId);
                if (existing != null) return ResponseResult.success(committed(requestId, existing));
                if (!stockInitializer.warmIfReceivable(couponId)) {
                    return ResponseResult.fail("优惠券当前不可领取");
                }
                result = reserve(userId, couponId, requestId, userCouponId, "");
            }
            if (Long.valueOf(5).equals(result)) {
                int count = couponMapper.countUserCoupon(userId, couponId);
                result = reserve(userId, couponId, requestId, userCouponId, Integer.toString(count));
            }
            if (result == null) return ResponseResult.success(unknown(requestId));
            return switch (result.intValue()) {
                case 0 -> ResponseResult.success(processing(requestId));
                case 1 -> ResponseResult.fail("已达到优惠券领取上限");
                case 2 -> ResponseResult.fail("优惠券库存不足");
                case 4 -> {
                    var existing = couponMapper.findClaimResult(couponId, userId, requestId);
                    yield ResponseResult.success(existing == null ? processing(requestId) : committed(requestId, existing));
                }
                case 6 -> ResponseResult.fail("优惠券当前不可领取");
                default -> ResponseResult.success(unknown(requestId));
            };
        } catch (DataAccessException failure) {
            log.warn("Coupon reservation result is uncertain, couponId={}, requestId={}", couponId, requestId, failure);
            return ResponseResult.success(unknown(requestId));
        }
    }

    public ResponseResult<ClaimStatus> claimStatus(long userId, long couponId, String requestId) {
        if (!valid(userId, couponId, requestId)) return ResponseResult.fail("领取请求 ID 无效");
        try {
            var existing = couponMapper.findClaimResult(couponId, userId, requestId);
            if (existing != null) return ResponseResult.success(committed(requestId, existing));
            if (Boolean.TRUE.equals(redisTemplate.opsForHash().hasKey(
                    CouponClaim.stockKey(couponId), CouponClaim.requestField(userId, requestId)))) {
                return ResponseResult.success(processing(requestId));
            }
            return ResponseResult.success(new ClaimStatus(requestId, "NOT_FOUND", "可用原申请 ID 重试", null));
        } catch (DataAccessException failure) {
            return ResponseResult.success(unknown(requestId));
        }
    }

    public List<Coupon> selectCouponList() {
        return couponMapper.selectCouponList();
    }

    public ResponseResult<List<UserCouponVO>> selectMyCoupons(Long userId, Integer status) {
        return ResponseResult.success(couponMapper.selectMyCoupons(userId, status));
    }

    private Long reserve(long userId, long couponId, String requestId, long userCouponId, String count) {
        return redisTemplate.execute(RESERVE, List.of(CouponClaim.stockKey(couponId), CouponClaim.STREAM),
                Long.toString(couponId), Long.toString(userId), requestId, Long.toString(userCouponId), count);
    }

    private static boolean valid(long userId, long couponId, String requestId) {
        return userId > 0 && couponId > 0 && CouponClaim.validRequestId(requestId);
    }

    private static ClaimStatus committed(String requestId, CouponClaim.Result result) {
        if (result.userCouponId() == null) return new ClaimStatus(requestId, "REJECTED", result.reason(), null);
        return new ClaimStatus(requestId, "RECEIVED", "优惠券领取成功", result.userCouponId().toString());
    }

    private static ClaimStatus processing(String requestId) {
        return new ClaimStatus(requestId, "PROCESSING", "优惠券领取处理中", null);
    }

    private static ClaimStatus unknown(String requestId) {
        return new ClaimStatus(requestId, "UNKNOWN", "领取结果待确认，请用原 ID 查询或重试", null);
    }

    public record ClaimStatus(String requestId, String status, String message, String userCouponId) {
    }

    @Slf4j
    @Component
    @RequiredArgsConstructor
    @ConditionalOnProperty(prefix = "mall.coupons", name = "relay-enabled", matchIfMissing = true)
    public static class CouponStreamRelay {
        private static final String BEGINNING = "0-0";
        private static final byte[] STREAM = bytes(CouponClaim.STREAM);
        private static final byte[] GROUP = bytes(CouponClaim.GROUP);
        private static final int BATCH_SIZE = 16;
        private static final long CLAIM_IDLE_MILLIS = 60_000;
        private static final long SEND_TIMEOUT_MILLIS = 2_000;
        // This stream has a single relay group. Only positively acknowledged entries can be removed.
        private static final RedisScript<Long> ACKNOWLEDGE = RedisScript.of("""
                local acked = redis.call('XACK', KEYS[1], ARGV[1], ARGV[2])
                if acked == 1 then redis.call('XDEL', KEYS[1], ARGV[2]) end
                return acked
                """, Long.class);

        private final StringRedisTemplate redisTemplate;
        private final RocketMQTemplate rocketMQ;
        private final Json json;
        private final Consumer<byte[]> consumer = Consumer.from(GROUP, bytes(UUID.randomUUID().toString()));

        private boolean groupReady;
        private String reclaimCursor = BEGINNING;

        @Scheduled(fixedDelayString = "${mall.coupons.relay-delay-ms:500}")
        public void relay() {
            try {
                initializeGroup();
                var pending = redis(commands -> commands.xautoclaim(
                        STREAM, XAutoClaimArgs.Builder.xautoclaim(consumer, CLAIM_IDLE_MILLIS, reclaimCursor)
                                .count(BATCH_SIZE)));
                reclaimCursor = pending.getId();
                pending.getMessages().forEach(this::forward);

                var fresh = redis(commands -> commands.xreadgroup(
                        consumer, XReadArgs.Builder.count(BATCH_SIZE), XReadArgs.StreamOffset.lastConsumed(STREAM)));
                if (fresh != null) {
                    fresh.forEach(this::forward);
                }
            } catch (RuntimeException failure) {
                groupReady = false;
                reclaimCursor = BEGINNING;
                log.warn("Coupon stream poll failed; pending entries will be retried", failure);
            }
        }

        private void initializeGroup() {
            if (groupReady) {
                return;
            }
            try {
                redis(commands -> commands.xgroupCreate(
                        XReadArgs.StreamOffset.from(STREAM, BEGINNING), GROUP, XGroupCreateArgs.Builder.mkstream()));
            } catch (RuntimeException failure) {
                if (!groupAlreadyExists(failure)) {
                    throw failure;
                }
            }
            groupReady = true;
        }

        private void forward(StreamMessage<byte[], byte[]> entry) {
            try {
                Map<String, String> fields = new HashMap<>();
                entry.getBody().forEach((key, value) -> fields.put(text(key), text(value)));
                var claim = new CouponClaim(Long.parseLong(fields.get("couponId")), Long.parseLong(fields.get("userId")),
                        fields.get("requestId"), Long.parseLong(fields.get("userCouponId")),
                        Long.parseLong(fields.get("requestedAt")));
                var message = MessageBuilder.withPayload(json.write(claim))
                        .setHeader(RocketMQHeaders.KEYS, claim.couponId() + ":" + claim.userId() + ":" + claim.requestId())
                        .build();

                var receipt = rocketMQ.syncSend(CouponClaim.TOPIC, message, SEND_TIMEOUT_MILLIS);
                if (receipt == null || receipt.getSendStatus() != SendStatus.SEND_OK) {
                    log.warn("RocketMQ did not confirm coupon stream entry {}, result={}", entry.getId(), receipt);
                    return;
                }
                redisTemplate.execute(ACKNOWLEDGE, List.of(CouponClaim.STREAM), CouponClaim.GROUP, entry.getId());
            } catch (RuntimeException failure) {
                log.warn("Coupon stream entry {} remains retryable after relay failure", entry.getId(), failure);
            }
        }

        // Spring Data Redis StreamOperations does not expose XAUTOCLAIM in the current dependency.
        @SuppressWarnings("unchecked")
        private <T> T redis(Function<RedisStreamAsyncCommands<byte[], byte[]>, RedisFuture<T>> command) {
            return redisTemplate.execute((RedisCallback<T>) connection -> {
                if (!(connection.getNativeConnection() instanceof RedisStreamAsyncCommands<?, ?> nativeConnection)) {
                    throw new IllegalStateException("Coupon stream relay requires Lettuce");
                }
                var commands = (RedisStreamAsyncCommands<byte[], byte[]>) nativeConnection;
                return LettuceFutures.awaitOrCancel(command.apply(commands), 2, TimeUnit.SECONDS);
            });
        }

        private static boolean groupAlreadyExists(Throwable failure) {
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                String message = cause.getMessage();
                if (message != null && message.startsWith("BUSYGROUP")) {
                    return true;
                }
            }
            return false;
        }

        private static byte[] bytes(String value) {
            return value.getBytes(StandardCharsets.UTF_8);
        }

        private static String text(byte[] value) {
            return new String(value, StandardCharsets.UTF_8);
        }
    }

    @Component
    @RocketMQMessageListener(
            topic = CouponClaim.TOPIC,
            consumerGroup = "coupon-claim-consumer",
            accessKey = "${rocketmq.producer.access-key:}",
            secretKey = "${rocketmq.producer.secret-key:}"
    )
    public static class CouponClaimConsumer implements RocketMQListener<String> {
        private static final RedisScript<Long> RELEASE =
                RedisScript.of("""
                    -- The MySQL decision is final. Release only this generation of the Redis reservation.
                    if redis.call('HGET', KEYS[1], ARGV[1]) ~= ARGV[3] then
                        return 0
                    end
                    local stock = tonumber(redis.call('HGET', KEYS[1], 'stock'))
                    local count = tonumber(redis.call('HGET', KEYS[1], ARGV[2]))
                    if not stock or not count or count < 1 then
                        return redis.error_reply('ERR invalid coupon reservation counters')
                    end
                    redis.call('HSET', KEYS[1], 'stock', math.min(stock + 1, tonumber(ARGV[4])),
                        ARGV[2], count - 1, ARGV[1], 'released:' .. ARGV[3])
                    return 1
                    """, Long.class);

        private final CouponMapper mapper;
        private final Json json;
        private final StringRedisTemplate redis;
        private final TransactionTemplate transactions;

        public CouponClaimConsumer(CouponMapper mapper, Json json, StringRedisTemplate redis,
                PlatformTransactionManager transactionManager) {
            this.mapper = mapper;
            this.json = json;
            this.redis = redis;
            this.transactions = new TransactionTemplate(transactionManager);
        }

        @Override
        public void onMessage(String message) {
            CouponClaim claim = json.read(message, CouponClaim.class);
            Integer refundStockCap = transactions.execute(status -> issue(claim));
            if (refundStockCap != null) {
                redis.execute(RELEASE, List.of(CouponClaim.stockKey(claim.couponId())),
                        CouponClaim.requestField(claim.userId(), claim.requestId()), "user:" + claim.userId(),
                        Long.toString(claim.userCouponId()), refundStockCap.toString());
            }
            // Returning from this listener acknowledges delivery only after the SQL transaction commits.
        }

        private Integer issue(CouponClaim claim) {
            // All grants for this coupon take the same row lock before checking the request or user quota.
            var quota = mapper.lockCoupon(claim.couponId(), claim.requestedAt());
            int available = quota == null || !quota.receivable() ? 0 : quota.remainStock();

            var previous = mapper.findClaimResult(claim.couponId(), claim.userId(), claim.requestId());
            if (previous != null) {
                // A Redis failover can regenerate a reservation for an already committed request.
                return previous.userCouponId() != null && previous.userCouponId() == claim.userCouponId()
                        ? null : available;
            }

            String rejection = rejection(claim, quota);
            if (rejection != null) {
                mapper.insertClaimResult(claim, new CouponClaim.Result(null, rejection));
                return available;
            }

            if (mapper.decreaseCouponStock(claim.couponId()) != 1
                    || mapper.receiveCoupon(claim.userId(), claim.couponId(), claim.userCouponId()) != 1) {
                throw new IllegalStateException("Coupon stock or issuance was not updated");
            }
            mapper.insertClaimResult(claim, new CouponClaim.Result(claim.userCouponId(), null));
            return null;
        }

        private String rejection(CouponClaim claim, CouponClaim.Quota quota) {
            if (quota == null || !quota.receivable()) {
                return "优惠券当前不可领取";
            }
            if (quota.remainStock() <= 0) {
                return "优惠券库存不足";
            }
            if (mapper.countUserCoupon(claim.userId(), claim.couponId()) >= quota.limitPerUser()) {
                return "已达到优惠券领取上限";
            }
            return null;
        }
    }
}
