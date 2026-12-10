package org.smartmall.rocketMQ;

import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.smartmall.order_coupon_service.mapper.OrderMapper;
import org.smartmall.order_coupon_service.trace.OrderTraceRedisStore;
import org.smartmall.rpc.dto.Order;
import org.smartmall.rpc.dto.TraceRecord;
import org.smartmall.seckill_service.mapper.SecKillMapper;
import org.smartmall.seckill_service.service.AliPayService;
import org.smartmall.seckill_service.service.FaultInjector;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Component
@Slf4j
@RocketMQMessageListener(
        topic = "seckill-stock-topic",
        selectorExpression = "restock",
        accessKey = "${rocketmq.producer.access-key:}",
        secretKey = "${rocketmq.producer.secret-key:}",
        consumerGroup = "seckill-stock-group"
)
public class SeckillRestockConsumer implements RocketMQListener<String> {
    private static final String ORDER_PREFIX = "order:";
    private static final String PRODUCT_PREFIX = "seckill:product:";
    private static final String ORDER_RESTOCK_PREFIX = "seckill:restock:order:";
    private static final String ORDER_RETURN = "ORDER";
    private static final String ACTIVITY_PRODUCT_RETURN = "ACTIVITY_PRODUCT";
    private static final RedisScript<Long> RETURN_ORDER_STOCK = RedisScript.of("""
            -- KEYS: 秒杀商品库存、该订单的回补标记。ARGV: 订单数量。
            -- 返回 1 表示已回补 Redis，0 表示秒杀库存已关闭，应归还到 MySQL。
            if redis.call('EXISTS', KEYS[2]) == 1 then
                return 1
            end

            local fields = redis.call('HMGET', KEYS[1], 'stock', 'expireTime', 'stockAtClose')
            if fields[3] or (not fields[1] and not fields[2]) then
                return 0
            end

            local stock, expireTime = tonumber(fields[1]), tonumber(fields[2])
            if not stock or stock < 0 or not expireTime then
                return redis.error_reply('ERR invalid seckill stock')
            end

            local time = redis.call('TIME')
            local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
            if now >= expireTime then
                return 0
            end

            -- 标记保留到 MySQL 事务提交，避免 Redis 已执行但客户端未收到响应时重复补库存。
            redis.call('SET', KEYS[2], '1')
            local restored = redis.pcall('HINCRBY', KEYS[1], 'stock', ARGV[1])
            if type(restored) == 'table' and restored.err then
                redis.call('DEL', KEYS[2])
                return restored
            end
            return 1
            """, Long.class);
    private static final RedisScript<Long> FREEZE_ACTIVITY_STOCK = RedisScript.of("""
            -- 返回冻结时的剩余库存。负数表示尚需等待的秒数，nil 表示缓存不存在。
            local fields = redis.call('HMGET', KEYS[1], 'stock', 'expireTime', 'stockAtClose')
            if fields[3] then
                return tonumber(fields[3])
            end
            if not fields[1] and not fields[2] then
                return nil
            end

            local stock, expireTime = tonumber(fields[1]), tonumber(fields[2])
            if not stock or stock < 0 or stock ~= math.floor(stock) or not expireTime then
                return redis.error_reply('ERR invalid seckill stock')
            end

            local time = redis.call('TIME')
            local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
            if now < expireTime then
                return -math.ceil((expireTime - now) / 1000)
            end

            redis.call('HSET', KEYS[1], 'stockAtClose', fields[1], 'stock', '0')
            return stock
            """, Long.class);
    private static final RedisScript<Long> FINALIZE_ORDER_CACHE = RedisScript.of("""
            local ownsMapping = redis.call('GET', KEYS[2]) == KEYS[1]
            if ARGV[1] == 'PAID' then
                local endTime = redis.call('HGET', KEYS[3], 'expireTime')
                if endTime then
                    if ownsMapping then redis.call('PEXPIREAT', KEYS[2], endTime) end
                    return redis.call('PEXPIREAT', KEYS[1], endTime)
                end
            end
            if ownsMapping then redis.call('DEL', KEYS[2]) end
            return redis.call('DEL', KEYS[1])
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final RocketMQTemplate rocketMQTemplate;
    private final OrderMapper orderMapper;
    private final SecKillMapper seckillMapper;
    private final AliPayService payments;
    private final FaultInjector faultInjector;
    private final OrderTraceRedisStore traces;
    private final TransactionTemplate transactions;

    public SeckillRestockConsumer(StringRedisTemplate redisTemplate, RocketMQTemplate rocketMQTemplate,
                                  OrderMapper orderMapper, SecKillMapper seckillMapper,
                                  AliPayService payments, FaultInjector faultInjector, OrderTraceRedisStore traces,
                                  PlatformTransactionManager transactionManager) {
        this.redisTemplate = redisTemplate;
        this.rocketMQTemplate = rocketMQTemplate;
        this.orderMapper = orderMapper;
        this.seckillMapper = seckillMapper;
        this.payments = payments;
        this.faultInjector = faultInjector;
        this.traces = traces;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Override
    public void onMessage(String key) {
        if (key.startsWith(ORDER_PREFIX)) {
            cancelAndReturnStock(Long.parseLong(key.substring(ORDER_PREFIX.length())));
        } else if (key.startsWith(PRODUCT_PREFIX)) {
            returnExpiredActivityStock(key, Long.parseLong(key.substring(PRODUCT_PREFIX.length())));
        } else {
            throw new IllegalArgumentException("Invalid seckill restock message: " + key);
        }
    }

    private void cancelAndReturnStock(long orderId) {
        Order order = payments.cancelExpiredOrder(orderId);
        if (order == null) {
            return;
        }
        switch (order.getStatus()) {
            case "PENDING" -> throw new IllegalStateException("Order expiry or payment result remains unconfirmed: " + orderId);
            case "CANCELED" -> releaseCanceledOrder(orderId);
            case "PAID" -> finalizeOrderCache(order);
            default -> { }
        }
    }

    public void releaseCanceledOrder(long orderId) {
        String markerKey = ORDER_RESTOCK_PREFIX + orderId;
        Order order = transactions.execute(status -> returnCanceledOrderStock(orderId, markerKey));
        if (order != null) {
            finalizeOrderCache(order);
            redisTemplate.delete(markerKey);
        }
    }

    private void finalizeOrderCache(Order order) {
        String sku = order.getSeckillProductId();
        long started = System.nanoTime();
        try {
            faultInjector.inject("REDIS_DELETE_ERROR");
            redisTemplate.execute(FINALIZE_ORDER_CACHE, List.of(ORDER_PREFIX + order.getOrderId(),
                    "seckill:order:" + sku + ":" + order.getUserId(), PRODUCT_PREFIX + sku), order.getStatus());
        } catch (RuntimeException failure) {
            traceCacheCleanup(order.getOrderId(), started, failure);
            throw failure;
        }
        traceCacheCleanup(order.getOrderId(), started, null);
    }

    private void traceCacheCleanup(long orderId, long started, RuntimeException failure) {
        String stage = "redis.order.delete";
        try {
            traces.save(orderId, stage, TraceRecord.builder()
                    .stage(stage).service("seckill-service")
                    .status(failure == null ? "SUCCESS" : "FAILED")
                    .costMs(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started))
                    .errorType(failure == null ? null : failure.getClass().getSimpleName())
                    .errorMessage(failure == null ? null : failure.getMessage())
                    .extra(Map.of("component", "REDIS"))
                    .build());
        } catch (RuntimeException traceFailure) {
            log.debug("Could not record cache cleanup for order {}", orderId, traceFailure);
        }
    }

    private Order returnCanceledOrderStock(long orderId, String markerKey) {
        var order = orderMapper.getOrderById(Long.toString(orderId));
        if (order == null || !"CANCELED".equals(order.getStatus())) {
            return null;
        }

        try {
            seckillMapper.recordStockReturn(ORDER_RETURN, orderId);
        } catch (DuplicateKeyException alreadyReturned) {
            return order;
        }

        int quantity = order.getQuantity();
        if (quantity <= 0) {
            throw new IllegalStateException("Invalid seckill order quantity: " + orderId);
        }
        Long returnedToRedis = redisTemplate.execute(RETURN_ORDER_STOCK,
                List.of(PRODUCT_PREFIX + order.getSeckillProductId(), markerKey), Integer.toString(quantity));
        if (returnedToRedis == null) {
            throw new IllegalStateException("Missing Redis stock return result for order " + orderId);
        }
        if (returnedToRedis == 0) {
            increaseProductStock(order.getProductId(), quantity);
        }
        return order;
    }

    private void returnExpiredActivityStock(String key, long seckillProductId) {
        long delaySeconds = transactions.execute(status -> settleActivityProduct(key, seckillProductId));
        if (delaySeconds > 0) {
            var receipt = rocketMQTemplate.syncSendDelayTimeSeconds("seckill-stock-topic:restock", key, delaySeconds);
            if (receipt == null || receipt.getSendStatus() != SendStatus.SEND_OK) {
                throw new IllegalStateException("RocketMQ did not confirm seckill stock return check: " + key);
            }
        } else {
            // 保留冻结的剩余量直到 MySQL 提交，失败重试时仍可读到同一份库存。
            redisTemplate.delete(key);
        }
    }

    private long settleActivityProduct(String key, long seckillProductId) {
        var allocation = seckillMapper.selectAllocationForUpdate(seckillProductId);
        if (allocation == null) {
            throw new IllegalStateException("Missing seckill stock allocation: " + seckillProductId);
        }
        if (seckillMapper.stockReturnRecorded(ACTIVITY_PRODUCT_RETURN, seckillProductId)) {
            return 0;
        }

        Long remaining = redisTemplate.execute(FREEZE_ACTIVITY_STOCK, List.of(key));
        if (remaining == null) {
            throw new IllegalStateException("Missing seckill stock snapshot: " + key);
        }
        if (remaining < 0) {
            return -remaining;
        }
        if (remaining > allocation.getSeckillStock()) {
            throw new IllegalStateException("Seckill stock exceeds allocation: " + key);
        }

        increaseProductStock(allocation.getProductId(), remaining.intValue());
        seckillMapper.recordStockReturn(ACTIVITY_PRODUCT_RETURN, seckillProductId);
        return 0;
    }

    private void increaseProductStock(long productId, int quantity) {
        if (quantity > 0 && seckillMapper.returnProductStock(productId, quantity) != 1) {
            throw new IllegalStateException("Missing product for seckill stock return: " + productId);
        }
    }
}
