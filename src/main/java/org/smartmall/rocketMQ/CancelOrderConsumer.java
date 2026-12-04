package org.smartmall.rocketMQ;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.smartmall.order_coupon_service.mapper.OrderMapper;
import org.smartmall.order_coupon_service.trace.OrderMetrics;
import org.smartmall.order_coupon_service.trace.OrderTraceRedisStore;
import org.smartmall.rpc.dto.Order;
import org.smartmall.rpc.dto.TraceRecord;
import org.smartmall.seckill_service.service.FaultInjector;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.smartmall.common.Json;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;


@Slf4j
@Component
@RequiredArgsConstructor
@RocketMQMessageListener(
        topic = "seckill-order-topic",
        selectorExpression = "cancel",
        accessKey = "${rocketmq.producer.access-key:}",
        secretKey = "${rocketmq.producer.secret-key:}",
        consumerGroup = "seckill-order-group"
)
public class CancelOrderConsumer
        implements RocketMQListener<String> {


    private static final String ORDER_TOPIC =
            "seckill-order-topic";

    private static final String CANCEL_TAG =
            "cancel";

    private static final String STOCK_TOPIC =
            "seckill-stock-topic";

    private static final String RESTOCK_TAG =
            "restock";


    private final StringRedisTemplate redisTemplate;

    private final RocketMQTemplate rocketMQTemplate;

    private final OrderMapper orderMapper;

    private final Json orderJsonCodec;

    private final RedissonClient redissonClient;

    private final FaultInjector faultInjector;

    /**
     * Prometheus Metrics
     */
    private final OrderMetrics orderMetrics;

    /**
     * Redis订单链路存储：
     *
     * Key:
     * trace:order:{orderId}
     *
     * Type:
     * Hash
     *
     * Field:
     * 每一个具体链路阶段
     *
     * Value:
     * TraceRecord JSON
     */
    private final OrderTraceRedisStore orderTraceRedisStore;


    /**
     * =====================================================
     * MQ Consumer入口
     * =====================================================
     */
    @Override
    public void onMessage(String message) {

        Long orderId =
                parseOrderIdFromMessage(message);

        long start =
                System.nanoTime();

        try {
            faultInjector.inject(
                    "MQ_CONSUME_ERROR"
            );
            consume(
                    message,
                    orderId
            );

            /*
             * MQ消费成功 Metrics
             */
            orderMetrics.mqConsumeSuccess(
                    ORDER_TOPIC,
                    CANCEL_TAG
            );


            /*
             * Redis：
             * 记录本次消息消费成功
             */
            appendTrace(
                    orderId,
                    "MQ",
                    "mq.order.cancel.consume",
                    "SUCCESS",
                    costMs(start),
                    "CONSUME_SUCCESS",
                    null
            );


        } catch (Exception e) {

            /*
             * MQ消费失败 Metrics
             */
            orderMetrics.mqConsumeFail(
                    ORDER_TOPIC,
                    CANCEL_TAG
            );


            /*
             * Redis：
             * 保存真实异常链路
             */
            appendTrace(
                    orderId,
                    "MQ",
                    "mq.order.cancel.consume",
                    "FAILED",
                    costMs(start),
                    e.getMessage(),
                    e.getClass().getSimpleName()
            );


            log.error(
                    "Cancel order message consume failed, message={}",
                    message,
                    e
            );


            /*
             * 必须继续抛异常，
             * RocketMQ 才会认为消费失败，
             * 后续执行重试。
             */
            if (e instanceof RuntimeException runtimeException) {

                throw runtimeException;
            }

            throw new RuntimeException(e);
        }
    }


    /**
     * =====================================================
     * 真正的消费业务
     * =====================================================
     */
    private void consume(
            String message,
            Long orderId
    ) {

        /*
         * =====================================================
         * 1. 解析消息
         * =====================================================
         */

        String[] keys =
                message.split("&", 2);


        if (keys.length != 2) {

            throw new IllegalArgumentException(
                    "Invalid cancel order message: "
                            + message
            );
        }


        String orderKey =
                keys[0];

        String mappingKey =
                keys[1];


        /*
         * =====================================================
         * 2. Redis 查询订单
         * =====================================================
         */

        String orderJson;

        long redisQueryStart =
                System.nanoTime();


        try {
            faultInjector.inject(
                    "REDIS_QUERY_ERROR"
            );
            orderJson =
                    orderMetrics.recordTime(
                            "redis.order.query",
                            () ->
                                    redisTemplate
                                            .opsForValue()
                                            .get(orderKey)
                    );


            appendTrace(
                    orderId,
                    "REDIS",
                    "redis.order.query",
                    "SUCCESS",
                    costMs(redisQueryStart),

                    orderJson == null
                            ? "MISS"
                            : "HIT",

                    null
            );


        } catch (Exception e) {

            appendTrace(
                    orderId,
                    "REDIS",
                    "redis.order.query",
                    "FAILED",
                    costMs(redisQueryStart),
                    e.getMessage(),
                    e.getClass().getSimpleName()
            );

            throw e;
        }


        /*
         * Redis 没有订单：
         *
         * Redis本身没有失败，
         * 可能已经被之前的消息处理完成。
         *
         * 因此幂等返回。
         */
        if (orderJson == null) {

            log.info(
                    "Order cache not found, skip cancel message, orderKey={}",
                    orderKey
            );

            return;
        }


        /*
         * =====================================================
         * 3. JSON反序列化
         * =====================================================
         */

        Order order;

        try {

            order =
                    orderJsonCodec.read(
                            orderJson,
                            Order.class
                    );

        } catch (Exception e) {

            appendTrace(
                    orderId,
                    "REDIS",
                    "redis.order.deserialize",
                    "FAILED",
                    0L,
                    e.getMessage(),
                    e.getClass().getSimpleName()
            );

            throw e;
        }


        if (order == null) {

            appendTrace(
                    orderId,
                    "REDIS",
                    "redis.order.deserialize",
                    "FAILED",
                    0L,
                    "ORDER_OBJECT_NULL",
                    null
            );

            return;
        }


        LocalDateTime now =
                LocalDateTime.now();

        LocalDateTime expireTime =
                order.getExpireTime();


        /*
         * =====================================================
         * 4. 获取分布式锁
         * =====================================================
         */

        String lockKey =
                "lock:" + orderKey;


        RLock lock =
                redissonClient.getLock(
                        lockKey
                );


        boolean locked = false;

        long lockStart =
                System.nanoTime();


        try {

            try {
                faultInjector.inject(
                        "REDIS_LOCK_ERROR"
                );
                locked =
                        lock.tryLock(
                                1,
                                TimeUnit.SECONDS
                        );


                /*
                 * tryLock正常返回，但是没有获取到锁。
                 *
                 * 这不属于技术异常，
                 * 因此状态仍然记 SUCCESS，
                 * message 表示没有拿到。
                 */
                appendTrace(
                        orderId,
                        "REDIS",
                        "redis.order.lock.acquire",
                        "SUCCESS",
                        costMs(lockStart),

                        locked
                                ? "LOCK_ACQUIRED"
                                : "LOCK_NOT_ACQUIRED",

                        null
                );


            } catch (Exception e) {

                Thread.currentThread()
                        .interrupt();


                appendTrace(
                        orderId,
                        "REDIS",
                        "redis.order.lock.acquire",
                        "FAILED",
                        costMs(lockStart),
                        e.getMessage(),
                        e.getClass().getSimpleName()
                );


                throw new RuntimeException(e);
            }


            /*
             * =====================================================
             * 5. 没有拿到锁
             *
             * 稍后重新投递
             * =====================================================
             */

            if (!locked) {

                sendCancelMessage(
                        orderId,
                        orderKey,
                        mappingKey,
                        60
                );

                return;
            }


            /*
             * =====================================================
             * 6. 订单已经过期
             * =====================================================
             */

            if (!now.isBefore(expireTime)) {


                /*
                 * =================================================
                 * 6.1 MySQL订单落库
                 * =================================================
                 */

                long mysqlStart =
                        System.nanoTime();


                try {

                    orderMetrics.recordTime(
                            "mysql.order.insert",
                            () -> {
                                faultInjector.inject(
                                        "MYSQL_INSERT_ERROR"
                                );
                                orderMapper.insert(
                                        order
                                );
                            }

                    );


                    orderMetrics.mysqlInsertSuccess();


                    appendTrace(
                            orderId,
                            "MYSQL",
                            "mysql.order.insert",
                            "SUCCESS",
                            costMs(mysqlStart),
                            "INSERT_SUCCESS",
                            null
                    );


                } catch (Exception e) {

                    orderMetrics.mysqlInsertFail();


                    appendTrace(
                            orderId,
                            "MYSQL",
                            "mysql.order.insert",
                            "FAILED",
                            costMs(mysqlStart),
                            e.getMessage(),
                            e.getClass().getSimpleName()
                    );


                    /*
                     * 继续抛异常，
                     * 让 RocketMQ 后续重试。
                     */
                    throw e;
                }


                /*
                 * =================================================
                 * 6.2 删除 Redis 订单数据
                 * =================================================
                 */

                long deleteStart =
                        System.nanoTime();


                try {
                    faultInjector.inject(
                            "REDIS_DELETE_ERROR"
                    );
                    redisTemplate.delete(
                            orderKey
                    );

                    redisTemplate.delete(
                            mappingKey
                    );


                    appendTrace(
                            orderId,
                            "REDIS",
                            "redis.order.delete",
                            "SUCCESS",
                            costMs(deleteStart),
                            "ORDER_CACHE_DELETED",
                            null
                    );


                } catch (Exception e) {

                    appendTrace(
                            orderId,
                            "REDIS",
                            "redis.order.delete",
                            "FAILED",
                            costMs(deleteStart),
                            e.getMessage(),
                            e.getClass().getSimpleName()
                    );

                    throw e;
                }


                /*
                 * =================================================
                 * 6.3 发送库存回补消息
                 * =================================================
                 */

                sendRestockMessage(
                        orderId,
                        orderKey
                );


                return;
            }


            /*
             * =====================================================
             * 7. 订单暂时还没有过期
             *
             * 重新发送延迟取消消息
             * =====================================================
             */

            long delaySeconds =
                    Duration.between(
                            now,
                            expireTime
                    ).getSeconds();


            delaySeconds =
                    Math.max(
                            delaySeconds,
                            1
                    );


            appendTrace(
                    orderId,
                    "MQ",
                    "order.expire.check",
                    "SUCCESS",
                    0L,
                    "ORDER_NOT_EXPIRED, delaySeconds="
                            + delaySeconds,
                    null
            );


            sendCancelMessage(
                    orderId,
                    orderKey,
                    mappingKey,
                    delaySeconds
            );


        } finally {

            /*
             * 必须确保：
             *
             * 1. 当前确实拿到了锁
             * 2. 锁属于当前线程
             */
            if (locked
                    && lock.isHeldByCurrentThread()) {

                lock.unlock();
            }
        }
    }


    /**
     * =====================================================
     * 重新发送订单取消延迟消息
     * =====================================================
     */
    private void sendCancelMessage(
            Long orderId,
            String orderKey,
            String mappingKey,
            long delaySeconds
    ) {

        long start =
                System.nanoTime();


        try {
            faultInjector.inject(
                    "MQ_CANCEL_RESEND_ERROR"
            );
            SendResult sendResult =
                    orderMetrics.recordTime(
                            "mq.order.cancel.send",

                            () ->
                                    rocketMQTemplate
                                            .syncSendDelayTimeSeconds(
                                                    ORDER_TOPIC
                                                            + ":"
                                                            + CANCEL_TAG,

                                                    orderKey
                                                            + "&"
                                                            + mappingKey,

                                                    delaySeconds
                                            )
                    );


            checkSendResult(
                    sendResult,
                    ORDER_TOPIC,
                    CANCEL_TAG
            );


            orderMetrics.mqSendSuccess(
                    ORDER_TOPIC,
                    CANCEL_TAG
            );


            appendTrace(
                    orderId,
                    "MQ",
                    "mq.order.cancel.send",
                    "SUCCESS",
                    costMs(start),
                    "SEND_OK, delaySeconds="
                            + delaySeconds,
                    null
            );


        } catch (Exception e) {

            orderMetrics.mqSendFail(
                    ORDER_TOPIC,
                    CANCEL_TAG
            );


            appendTrace(
                    orderId,
                    "MQ",
                    "mq.order.cancel.send",
                    "FAILED",
                    costMs(start),
                    e.getMessage(),
                    e.getClass().getSimpleName()
            );


            throw e;
        }
    }


    /**
     * =====================================================
     * 发送库存回补消息
     * =====================================================
     */
    private void sendRestockMessage(
            Long orderId,
            String orderKey
    ) {

        long start =
                System.nanoTime();


        try {
            faultInjector.inject(
                    "MQ_RESTOCK_SEND_ERROR"
            );
            SendResult sendResult =
                    orderMetrics.recordTime(
                            "mq.stock.restock.send",

                            () ->
                                    rocketMQTemplate
                                            .syncSendDelayTimeSeconds(
                                                    STOCK_TOPIC
                                                            + ":"
                                                            + RESTOCK_TAG,

                                                    orderKey,

                                                    60 * 15
                                            )
                    );


            checkSendResult(
                    sendResult,
                    STOCK_TOPIC,
                    RESTOCK_TAG
            );


            orderMetrics.mqSendSuccess(
                    STOCK_TOPIC,
                    RESTOCK_TAG
            );


            appendTrace(
                    orderId,
                    "MQ",
                    "mq.stock.restock.send",
                    "SUCCESS",
                    costMs(start),
                    "SEND_OK",
                    null
            );


        } catch (Exception e) {

            orderMetrics.mqSendFail(
                    STOCK_TOPIC,
                    RESTOCK_TAG
            );


            appendTrace(
                    orderId,
                    "MQ",
                    "mq.stock.restock.send",
                    "FAILED",
                    costMs(start),
                    e.getMessage(),
                    e.getClass().getSimpleName()
            );


            throw e;
        }
    }


    /**
     * =====================================================
     * 判断 RocketMQ 是否真正发送成功
     * =====================================================
     */
    private void checkSendResult(
            SendResult sendResult,
            String topic,
            String tag
    ) {

        if (sendResult == null) {

            throw new RuntimeException(
                    "RocketMQ send result is null, topic="
                            + topic
                            + ", tag="
                            + tag
            );
        }


        if (sendResult.getSendStatus()
                != SendStatus.SEND_OK) {

            throw new RuntimeException(
                    "RocketMQ send failed, topic="
                            + topic
                            + ", tag="
                            + tag
                            + ", status="
                            + sendResult.getSendStatus()
            );
        }
    }


    /**
     * =====================================================
     * Redis写入订单链路
     * =====================================================
     */
    private void appendTrace(
            Long orderId,
            String component,
            String operation,
            String status,
            Long costMs,
            String message,
            String errorType
    ) {

        if (orderId == null) {
            return;
        }

        /*
         * extra只保存事实信息。
         * 不在这里提前写入AI最终要判断的rootCause。
         */
        Map<String, Object> extra =
                new HashMap<>();

        extra.put(
                "component",
                component
        );

        if (message != null) {
            extra.put(
                    "message",
                    message
            );
        }

        TraceRecord record =
                TraceRecord.builder()

                        .stage(operation)

                        .service(
                                "seckill-service"
                        )

                        .status(status)

                        .costMs(costMs)

                        .errorType(errorType)

                        .errorMessage(
                                "FAILED".equalsIgnoreCase(status)
                                        ? message
                                        : null
                        )

                        .extra(extra)

                        .build();


        /*
         * Redis最终结构：
         *
         * Key:
         * trace:order:{orderId}
         *
         * Field:
         * operation
         *
         * Value:
         * TraceRecord JSON
         *
         * 例如：
         *
         * trace:order:123456
         *
         * redis.order.query
         *      -> {...}
         *
         * mysql.order.insert
         *      -> {...}
         *
         * mq.order.cancel.consume
         *      -> {...}
         */
        orderTraceRedisStore.save(
                orderId,
                operation,
                record
        );
    }


    /**
     * =====================================================
     * 从消息中解析 orderId
     *
     * message:
     *
     * order:123456&seckill:order:xxx
     * =====================================================
     */
    private Long parseOrderIdFromMessage(
            String message
    ) {

        if (message == null
                || message.isBlank()) {

            return null;
        }


        int splitIndex =
                message.indexOf('&');


        String orderKey =
                splitIndex == -1
                        ? message
                        : message.substring(
                        0,
                        splitIndex
                );


        return parseOrderIdFromKey(
                orderKey
        );
    }


    /**
     * order:123456
     *
     * ->
     *
     * 123456L
     */
    private Long parseOrderIdFromKey(
            String orderKey
    ) {

        if (orderKey == null
                || !orderKey.startsWith("order:")) {

            return null;
        }


        try {

            return Long.valueOf(
                    orderKey.substring(
                            "order:".length()
                    )
            );

        } catch (NumberFormatException e) {

            return null;
        }
    }


    /**
     * 计算耗时，单位毫秒
     */
    private long costMs(
            long startNano
    ) {

        return (
                System.nanoTime()
                        - startNano
        ) / 1_000_000;
    }
}