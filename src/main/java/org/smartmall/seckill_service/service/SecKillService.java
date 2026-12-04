package org.smartmall.seckill_service.service;

import cn.hutool.core.util.IdUtil;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.smartmall.common.ResponseResult;
import org.smartmall.order_coupon_service.trace.OrderMetrics;
import org.smartmall.order_coupon_service.trace.OrderTraceRedisStore;
import org.smartmall.rpc.dto.Order;
import org.smartmall.rpc.dto.TraceRecord;
import org.smartmall.seckill_service.entity.Product;
import org.smartmall.seckill_service.entity.SeckillActivity;
import org.smartmall.seckill_service.entity.SeckillProduct;
import org.smartmall.seckill_service.entity.SeckillProductVO;
import org.smartmall.seckill_service.mapper.SecKillMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.smartmall.common.Json;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;


@Slf4j
@Service
public class SecKillService {

    private static final String SERVICE_NAME = "smartmall";

    private static final String SECKILL_PRODUCT_PREFIX =
            "seckill:product:";

    private static final String ORDER_TOPIC =
            "seckill-order-topic";

    private static final String CANCEL_TAG =
            "cancel";

    private static final DefaultRedisScript<Long>
            SECKILL_SCRIPT;

    static {

        SECKILL_SCRIPT =
                new DefaultRedisScript<>();

        SECKILL_SCRIPT.setLocation(
                new ClassPathResource(
                        "lua/seckill.lua"
                )
        );

        SECKILL_SCRIPT.setResultType(
                Long.class
        );
    }


    private final SecKillMapper seckillMapper;

    private final StringRedisTemplate redisTemplate;

    private final Json orderJsonCodec;

    private final RocketMQTemplate rocketMQTemplate;

    /**
     * 整体监控指标：
     * Redis / MQ / MySQL 成功率、失败率、耗时等。
     */
    private final OrderMetrics orderMetrics;

    /**
     * 订单级链路：
     *
     * Redis Key:
     * trace:order:{orderId}
     *
     * Redis Type:
     * Hash
     *
     * Field:
     * redis.stock.deduct
     * mysql.seckill.product.query
     * business.seckill.check
     * order.create
     * redis.order.save
     * mq.send.order.create
     *
     * Value:
     * TraceRecord JSON
     */
    private final OrderTraceRedisStore orderTraceRedisStore;

    private final FaultInjector faultInjector;
    public SecKillService(
            SecKillMapper seckillMapper,
            StringRedisTemplate redisTemplate,
            Json orderJsonCodec,
            RocketMQTemplate rocketMQTemplate, FaultInjector faultInjector,
            OrderMetrics orderMetrics,
            OrderTraceRedisStore orderTraceRedisStore
    ) {
        this.seckillMapper = seckillMapper;
        this.redisTemplate = redisTemplate;
        this.orderJsonCodec = orderJsonCodec;
        this.rocketMQTemplate = rocketMQTemplate;
        this.orderMetrics = orderMetrics;
        this.orderTraceRedisStore = orderTraceRedisStore;
        this.faultInjector = faultInjector;
    }


    /**
     * 查询秒杀列表。
     *
     * 这里没有 orderId，
     * 因此不写订单级 trace:order:{orderId}。
     */
    public ResponseResult selectSecKillList() {

        return ResponseResult.success(
                seckillMapper.selectSecKillList()
        );
    }


    /**
     * 秒杀商品。
     */
    public ResponseResult selectSeckillProductById(
            String productId,
            Long userId
    ) {

        /*
         * =========================================================
         * 0. 生成订单ID
         * =========================================================
         */
        long orderId =
                IdUtil.getSnowflakeNextId();

        System.out.println("orderId:" + orderId);
        String productKey =
                SECKILL_PRODUCT_PREFIX
                        + productId;


        String mappingKey =
                "seckill:order:"
                        + productId
                        + ":"
                        + userId;


        String orderKey =
                "order:"
                        + orderId;


        /*
         * =========================================================
         * 1. Redis Lua
         * 库存校验 + 扣减
         * =========================================================
         */
        long start =
                System.currentTimeMillis();

        Long result;


        try {
            faultInjector.inject("REDIS_STOCK_ERROR");
            faultInjector.inject("REDIS_SLOW");
            result =
                    orderMetrics.recordTime(
                            "redis.stock.deduct",

                            () ->
                                    redisTemplate.execute(
                                            SECKILL_SCRIPT,

                                            List.of(
                                                    productKey,
                                                    mappingKey
                                            ),

                                            orderKey
                                    )
                    );


            /*
             * Redis技术调用成功。
             *
             * 注意：
             * Lua返回库存不足、活动结束等，
             * 属于业务结果，不代表Redis技术失败。
             */
            orderMetrics.redisStockSuccess();


            Map<String, Object> extra =
                    new LinkedHashMap<>();

            extra.put(
                    "resultCode",
                    result
            );

            extra.put(
                    "description",
                    seckillResultDescription(result)
            );


            traceSuccess(
                    orderId,
                    "redis.stock.deduct",
                    start,
                    extra
            );


        } catch (Exception e) {

            orderMetrics.redisStockFail();


            traceFailed(
                    orderId,
                    "redis.stock.deduct",
                    start,
                    Map.of(
                            "productKey",
                            productKey,
                            "mappingKey",
                            mappingKey
                    ),
                    e
            );


            throw e;
        }


        /*
         * =========================================================
         * 1.1 秒杀业务结果
         * =========================================================
         */

        if (result == null) {

            orderMetrics.seckillResult(
                    "unknown"
            );


            traceBusinessResult(
                    orderId,
                    "FAILED",
                    "UNKNOWN_RESULT",
                    result
            );


            return ResponseResult.fail(
                    "秒杀执行异常"
            );
        }


        if (result == 1) {

            orderMetrics.seckillResult(
                    "activity_ended"
            );


            traceBusinessResult(
                    orderId,
                    "FAILED",
                    "ACTIVITY_ENDED",
                    result
            );


            return ResponseResult.fail(
                    "秒杀活动已结束"
            );
        }


        if (result == 2) {

            orderMetrics.seckillResult(
                    "stock_empty"
            );


            traceBusinessResult(
                    orderId,
                    "FAILED",
                    "STOCK_EMPTY",
                    result
            );


            return ResponseResult.fail(
                    "秒杀商品库存不足"
            );
        }


        if (result == 3) {

            orderMetrics.seckillResult(
                    "product_not_found"
            );


            traceBusinessResult(
                    orderId,
                    "FAILED",
                    "PRODUCT_NOT_FOUND",
                    result
            );


            return ResponseResult.fail(
                    "秒杀商品不存在"
            );
        }


        /*
         * =========================================================
         * 2. MySQL 查询秒杀商品信息
         * =========================================================
         */
        start =
                System.currentTimeMillis();


        SeckillProductVO seckillProductVO;


        try {
            faultInjector.inject("MYSQL_QUERY_ERROR");
            seckillProductVO =
                    orderMetrics.recordTime(
                            "mysql.seckill.product.query",

                            () ->
                                    seckillMapper
                                            .selectSeckillProductById(
                                                    productId
                                            )
                    );


            orderMetrics.querySuccess(
                    "mysql"
            );


            traceSuccess(
                    orderId,
                    "mysql.seckill.product.query",
                    start,
                    Map.of(
                            "productId",
                            productId,
                            "found",
                            seckillProductVO != null
                    )
            );


        } catch (Exception e) {

            orderMetrics.queryFail(
                    "mysql"
            );


            traceFailed(
                    orderId,
                    "mysql.seckill.product.query",
                    start,
                    Map.of(
                            "productId",
                            productId
                    ),
                    e
            );


            throw e;
        }


        if (seckillProductVO == null) {

            orderMetrics.seckillResult(
                    "product_not_found"
            );


            traceBusinessResult(
                    orderId,
                    "FAILED",
                    "PRODUCT_NOT_FOUND_OR_ACTIVITY_ENDED",
                    result
            );


            return ResponseResult.fail(
                    "秒杀商品不存在或活动已结束"
            );
        }


        if (!LocalDateTime.now()
                .isBefore(
                        seckillProductVO.getEndTime()
                )) {

            orderMetrics.seckillResult(
                    "activity_ended"
            );


            traceBusinessResult(
                    orderId,
                    "FAILED",
                    "ACTIVITY_ENDED",
                    result
            );


            return ResponseResult.fail(
                    "活动已结束"
            );
        }


        /*
         * Lua返回4：
         * 保留你原来的“已经下过单”的处理逻辑。
         */
        if (result == 4) {

            orderMetrics.seckillResult(
                    "already_ordered"
            );


            traceBusinessResult(
                    orderId,
                    "SUCCESS",
                    "ALREADY_ORDERED",
                    result
            );


            return ResponseResult.success(
                    seckillProductVO
            );
        }


        /*
         * 秒杀资格检查通过。
         */
        orderMetrics.seckillResult(
                "success"
        );


        traceBusinessResult(
                orderId,
                "SUCCESS",
                "SECKILL_CHECK_SUCCESS",
                result
        );


        /*
         * =========================================================
         * 3. 创建订单对象
         * =========================================================
         */
        start =
                System.currentTimeMillis();


        LocalDateTime now =
                LocalDateTime.now();


        Order order;


        try {

            order =
                    Order.builder()

                            .orderId(orderId)

                            .orderNo(
                                    String.valueOf(
                                            orderId
                                    )
                            )

                            .userId(userId)

                            .seckillProductId(
                                    seckillProductVO
                                            .getSeckillProductId()
                            )

                            .productId(
                                    seckillProductVO
                                            .getProductId()
                            )

                            .userCouponId(null)

                            .quantity(1)

                            .seckillPrice(
                                    seckillProductVO
                                            .getSeckillPrice()
                            )

                            .totalAmount(
                                    seckillProductVO
                                            .getSeckillPrice()
                            )

                            .discountAmount(
                                    BigDecimal.ZERO
                            )

                            .payAmount(
                                    seckillProductVO
                                            .getSeckillPrice()
                            )

                            .status("PENDING")

                            .payType("ALIPAY")

                            .alipayTradeNo(null)

                            .payTime(null)

                            /*
                             * 当前仍保留原来的1分钟过期时间。
                             */
                            .expireTime(
                                    now.plusMinutes(1)
                            )

                            .createTime(now)

                            .updateTime(now)

                            .build();


            traceSuccess(
                    orderId,
                    "reids.order.create",
                    start,
                    Map.of(
                            "orderKey",
                            orderKey,
                            "status",
                            "PENDING",
                            "productId",
                            String.valueOf(
                                    seckillProductVO
                                            .getProductId()
                            )
                    )
            );


        } catch (Exception e) {

            traceFailed(
                    orderId,
                    "reids.order.create",
                    start,
                    Map.of(
                            "orderKey",
                            orderKey
                    ),
                    e
            );


            throw e;
        }


        /*
         * =========================================================
         * 4. 订单JSON序列化
         * =========================================================
         */
        start =
                System.currentTimeMillis();


        String orderJson;


        try {

            orderJson =
                    orderJsonCodec.write(
                                    order
                            );


            traceSuccess(
                    orderId,
                    "redis.order.serialize",
                    start,
                    Map.of(
                            "orderKey",
                            orderKey
                    )
            );


        } catch (Exception e) {

            traceFailed(
                    orderId,
                    "redis.order.serialize",
                    start,
                    Map.of(
                            "orderKey",
                            orderKey
                    ),
                    e
            );


            throw e;
        }


        /*
         * =========================================================
         * 5. Redis 保存订单缓存
         *
         * order:{orderId} -> Order JSON
         *
         * seckill:order:{pid}:{uid}
         *                -> order:{orderId}
         * =========================================================
         */
        start =
                System.currentTimeMillis();


        try {
            faultInjector.inject("REDIS_SAVE_ERROR");
            orderMetrics.recordTime(
                    "redis.order.save",

                    () ->
                            redisTemplate.executePipelined(

                                    (RedisCallback<Object>)
                                            connection -> {

                                                connection
                                                        .stringCommands()
                                                        .set(
                                                                orderKey
                                                                        .getBytes(
                                                                                StandardCharsets.UTF_8
                                                                        ),

                                                                orderJson
                                                                        .getBytes(
                                                                                StandardCharsets.UTF_8
                                                                        )
                                                        );


                                                connection
                                                        .stringCommands()
                                                        .set(
                                                                mappingKey
                                                                        .getBytes(
                                                                                StandardCharsets.UTF_8
                                                                        ),

                                                                orderKey
                                                                        .getBytes(
                                                                                StandardCharsets.UTF_8
                                                                        )
                                                        );


                                                return null;
                                            }
                            )
            );


            orderMetrics.redisOrderSaveSuccess();


            traceSuccess(
                    orderId,
                    "redis.order.save",
                    start,
                    Map.of(
                            "orderKey",
                            orderKey,
                            "mappingKey",
                            mappingKey,
                            "operation",
                            "save order cache"
                    )
            );


        } catch (Exception e) {

            orderMetrics.redisOrderSaveFail();


            traceFailed(
                    orderId,
                    "redis.order.save",
                    start,
                    Map.of(
                            "orderKey",
                            orderKey,
                            "mappingKey",
                            mappingKey,
                            "operation",
                            "save order cache"
                    ),
                    e
            );


            throw e;
        }


        /*
         * =========================================================
         * 6. RocketMQ 发送延迟取消消息
         * =========================================================
         */
        start =
                System.currentTimeMillis();


        final long delaySeconds =
                1;


        try {
            faultInjector.inject("MQ_SEND_ERROR");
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


            /*
             * syncSend没有抛异常也不能直接认为成功，
             * 必须检查SendStatus。
             */
            checkSendResult(
                    sendResult,
                    ORDER_TOPIC,
                    CANCEL_TAG
            );


            orderMetrics.mqSendSuccess(
                    ORDER_TOPIC,
                    CANCEL_TAG
            );


            Map<String, Object> extra =
                    new LinkedHashMap<>();

            extra.put(
                    "topic",
                    ORDER_TOPIC
            );

            extra.put(
                    "tag",
                    CANCEL_TAG
            );

            extra.put(
                    "delaySeconds",
                    delaySeconds
            );

            extra.put(
                    "orderKey",
                    orderKey
            );

            extra.put(
                    "sendStatus",
                    sendResult
                            .getSendStatus()
                            .name()
            );


            traceSuccess(
                    orderId,
                    "mq.send.order.create",
                    start,
                    extra
            );


        } catch (Exception e) {

            orderMetrics.mqSendFail(
                    ORDER_TOPIC,
                    CANCEL_TAG
            );


            traceFailed(
                    orderId,
                    "mq.send.order.create",
                    start,
                    Map.of(
                            "topic",
                            ORDER_TOPIC,
                            "tag",
                            CANCEL_TAG,
                            "delaySeconds",
                            delaySeconds,
                            "orderKey",
                            orderKey
                    ),
                    e
            );


            throw e;
        }


        return ResponseResult.success(
                seckillProductVO
        );
    }


    /**
     * 创建随机秒杀活动。
     *
     * 这个方法没有具体orderId，
     * 因此不能写入 trace:order:{orderId}。
     * 如果以后需要追踪活动创建，可以单独设计：
     *
     * trace:activity:{activityId}
     */
    @Transactional
    public ResponseResult createRandomSeckill() {

        int expireTimeTotal =
                1;


        LocalDateTime startTime =
                LocalDateTime.now();


        LocalDateTime endTime =
                startTime.plusMinutes(
                        expireTimeTotal
                );


        int productCount =
                ThreadLocalRandom.current()
                        .nextInt(
                                3,
                                6
                        );


        List<Product> products =
                seckillMapper
                        .selectRandomProducts(
                                productCount
                        );


        if (products.size() < 3) {

            return ResponseResult.fail(
                    "当前可参加秒杀的商品不足"
            );
        }


        long activityId =
                IdUtil.getSnowflakeNextId();


        SeckillActivity activity =
                new SeckillActivity();


        activity.setActivityId(
                String.valueOf(
                        activityId
                )
        );


        activity.setActivityName(
                "限时秒杀-"
                        +
                        startTime.format(
                                DateTimeFormatter.ofPattern(
                                        "HH:mm:ss"
                                )
                        )
        );


        activity.setStartTime(
                startTime
        );


        activity.setEndTime(
                endTime
        );


        activity.setStatus(
                1
        );


        seckillMapper.insertActivity(
                activity
        );


        List<SeckillProduct> seckillProducts =
                new ArrayList<>();


        for (Product product : products) {

            int randomStock =
                    ThreadLocalRandom.current()
                            .nextInt(
                                    10,
                                    31
                            );


            int seckillStock =
                    Math.min(
                            randomStock,
                            product.getStock()
                    );


            if (seckillStock <= 0) {

                continue;
            }


            int rows =
                    seckillMapper
                            .reserveProductStock(
                                    product.getProductId(),
                                    seckillStock
                            );


            if (rows == 0) {

                throw new RuntimeException(
                        "商品库存预留失败"
                );
            }


            double discount =
                    ThreadLocalRandom.current()
                            .nextDouble(
                                    0.7,
                                    0.9
                            );


            BigDecimal seckillPrice =
                    product.getPrice()
                            .multiply(
                                    BigDecimal.valueOf(
                                            discount
                                    )
                            )
                            .setScale(
                                    2,
                                    RoundingMode.HALF_UP
                            );


            SeckillProduct seckillProduct =
                    new SeckillProduct();


            seckillProduct.setSeckillProductId(
                    IdUtil.getSnowflakeNextId()
            );


            seckillProduct.setActivityId(
                    String.valueOf(
                            activityId
                    )
            );


            seckillProduct.setProductId(
                    product.getProductId()
            );


            seckillProduct.setSeckillPrice(
                    seckillPrice
            );


            seckillProduct.setSeckillStock(
                    seckillStock
            );


            seckillProduct.setLimitPerUser(
                    1
            );


            seckillMapper.insertSeckillProduct(
                    seckillProduct
            );


            seckillProducts.add(
                    seckillProduct
            );
        }


        TransactionSynchronizationManager
                .registerSynchronization(

                        new TransactionSynchronization() {

                            @Override
                            public void afterCommit() {

                                long expireTime =
                                        endTime
                                                .atZone(
                                                        ZoneId.systemDefault()
                                                )
                                                .toInstant()
                                                .toEpochMilli();


                                for (SeckillProduct sp
                                        : seckillProducts) {


                                    String key =
                                            SECKILL_PRODUCT_PREFIX
                                                    +
                                                    sp.getSeckillProductId();


                                    rocketMQTemplate
                                            .syncSendDelayTimeSeconds(
                                                    "seckill-stock-topic:restock",
                                                    key,
                                                    19
                                            );


                                    Map<String, String> data =
                                            new HashMap<>();


                                    data.put(
                                            "stock",
                                            String.valueOf(
                                                    sp.getSeckillStock()
                                            )
                                    );


                                    data.put(
                                            "expireTime",
                                            String.valueOf(
                                                    expireTime
                                            )
                                    );


                                    redisTemplate
                                            .opsForHash()
                                            .putAll(
                                                    key,
                                                    data
                                            );
                                }
                            }
                        }
                );


        return ResponseResult.success(
                "秒杀活动创建成功"
        );
    }


    /**
     * =========================================================
     * Trace：业务结果
     * =========================================================
     */
    private void traceBusinessResult(
            Long orderId,
            String status,
            String description,
            Long resultCode
    ) {

        Map<String, Object> extra =
                new LinkedHashMap<>();


        extra.put(
                "description",
                description
        );


        extra.put(
                "resultCode",
                resultCode
        );


        saveTraceSafely(
                orderId,

                TraceRecord.builder()
                        .stage(
                                "redis.business.seckill.check"
                        )
                        .service(
                                SERVICE_NAME
                        )
                        .status(
                                status
                        )
                        .costMs(
                                0L
                        )
                        .extra(
                                extra
                        )
                        .build()
        );
    }


    /**
     * =========================================================
     * Trace：操作成功
     * =========================================================
     */
    private void traceSuccess(
            Long orderId,
            String stage,
            long startTime,
            Map<String, Object> extra
    ) {

        TraceRecord record =
                TraceRecord.builder()

                        .stage(
                                stage
                        )

                        .service(
                                SERVICE_NAME
                        )

                        .status(
                                "SUCCESS"
                        )

                        .costMs(
                                System.currentTimeMillis()
                                        - startTime
                        )

                        .extra(
                                extra
                        )

                        .build();


        saveTraceSafely(
                orderId,
                record
        );
    }


    /**
     * =========================================================
     * Trace：操作失败
     * =========================================================
     */
    private void traceFailed(
            Long orderId,
            String stage,
            long startTime,
            Map<String, Object> extra,
            Throwable throwable
    ) {

        TraceRecord record =
                TraceRecord.builder()

                        .stage(
                                stage
                        )

                        .service(
                                SERVICE_NAME
                        )

                        .status(
                                "FAILED"
                        )

                        .costMs(
                                System.currentTimeMillis()
                                        - startTime
                        )

                        .errorType(
                                throwable == null
                                        ? null
                                        : throwable
                                        .getClass()
                                        .getSimpleName()
                        )

                        .errorMessage(
                                throwable == null
                                        ? null
                                        : throwable
                                        .getMessage()
                        )

                        .extra(
                                extra
                        )

                        .build();


        saveTraceSafely(
                orderId,
                record
        );
    }


    /**
     * =========================================================
     * 真正写 Redis Trace
     *
     * Redis：
     *
     * Key:
     * trace:order:{orderId}
     *
     * Type:
     * Hash
     *
     * Field:
     * TraceRecord.stage
     *
     * Value:
     * TraceRecord JSON
     * =========================================================
     *
     * 注意：
     * Trace本身不能影响真实订单业务。
     *
     * 尤其Redis本身故障时，
     * trace也可能写不进去，所以这里必须吞掉Trace写入异常，
     * 原业务异常仍由Metrics/普通日志记录。
     */
    private void saveTraceSafely(
            Long orderId,
            TraceRecord record
    ) {

        if (orderId == null
                || record == null
                || record.getStage() == null) {

            return;
        }


        try {

            orderTraceRedisStore.save(
                    orderId,
                    record.getStage(),
                    record
            );


        } catch (Exception e) {

            log.warn(
                    "Save order trace to Redis failed, orderId={}, stage={}",
                    orderId,
                    record.getStage(),
                    e
            );
        }
    }


    /**
     * Lua结果描述。
     */
    private String seckillResultDescription(
            Long result
    ) {

        if (result == null) {

            return "UNKNOWN";
        }


        return switch (
                result.intValue()
                ) {

            case 0 ->
                    "SUCCESS";

            case 1 ->
                    "ACTIVITY_ENDED";

            case 2 ->
                    "STOCK_EMPTY";

            case 3 ->
                    "PRODUCT_NOT_FOUND";

            case 4 ->
                    "ALREADY_ORDERED";

            default ->
                    "UNKNOWN_RESULT_"
                            + result;
        };
    }


    /**
     * RocketMQ发送结果校验。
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
                            + sendResult
                            .getSendStatus()
            );
        }
    }
}
