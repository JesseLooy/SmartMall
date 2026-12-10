package org.smartmall.seckill_service.service;

import cn.hutool.core.util.IdUtil;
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
import org.smartmall.common.Json;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.smartmall.order_coupon_service.mapper.OrderMapper;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;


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

    private static final String ORDER_STREAM = "seckill:order:outbox";
    private static final String CHECKOUT_PRODUCT = "checkoutProduct";
    private static final RedisScript<List> SECKILL_SCRIPT =
            RedisScript.of(new ClassPathResource("lua/seckill.lua"), List.class);
    private static final RedisScript<Long> PREPARE_ACTIVITY_STOCK =
            RedisScript.of("""
            -- KEYS: 秒杀商品库存、待发消息 Stream。ARGV: 库存、结束时间、商品快照。
            if redis.call('HGET', KEYS[1], 'activityPrepared') == '1' then
                return 1
            end
            if redis.call('EXISTS', KEYS[1]) == 1 then
                return redis.error_reply('ERR seckill stock already initialized')
            end

            redis.call('HSET', KEYS[1], 'stock', ARGV[1], 'expireTime', ARGV[2],
                'checkoutProduct', ARGV[3], 'activityPrepared', '1')
            local entry = redis.pcall('XADD', KEYS[2], '*', 'activityStockKey', KEYS[1], 'expireTime', ARGV[2])
            if type(entry) == 'table' and entry.err then
                redis.call('DEL', KEYS[1])
                return entry
            end
            return 1
            """, Long.class);

    private final SecKillMapper seckillMapper;
    private final OrderMapper orderMapper;
    private final long paymentTimeoutMinutes;
    private final TransactionTemplate transactions;

    private final StringRedisTemplate redisTemplate;

    private final Json orderJsonCodec;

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
            FaultInjector faultInjector,
            OrderMetrics orderMetrics,
            OrderTraceRedisStore orderTraceRedisStore,
            OrderMapper orderMapper,
            PlatformTransactionManager transactionManager,
            @Value("${mall.seckill.payment-timeout-minutes:15}") long paymentTimeoutMinutes
    ) {
        this.seckillMapper = seckillMapper;
        this.redisTemplate = redisTemplate;
        this.orderJsonCodec = orderJsonCodec;
        this.orderMetrics = orderMetrics;
        this.orderTraceRedisStore = orderTraceRedisStore;
        this.faultInjector = faultInjector;
        this.orderMapper = orderMapper;
        this.transactions = new TransactionTemplate(transactionManager);
        if (paymentTimeoutMinutes <= 0) {
            throw new IllegalArgumentException("mall.seckill.payment-timeout-minutes must be positive");
        }
        this.paymentTimeoutMinutes = paymentTimeoutMinutes;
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
    public ResponseResult<SeckillProductVO> selectSeckillProductById(String productId) {
        SeckillProductVO product = seckillMapper.selectSeckillProductById(productId);
        if (product == null) {
            return ResponseResult.fail("秒杀商品不存在或活动已结束");
        }
        Object available = redisTemplate.opsForHash().get(SECKILL_PRODUCT_PREFIX + productId, "stock");
        product.setSeckillStock(available == null ? 0 : Integer.parseInt(available.toString()));
        return ResponseResult.success(product);
    }

    public ResponseResult<SeckillProductVO> purchase(String productId, Long userId) {
        long proposedOrderId = IdUtil.getSnowflakeNextId();
        String productKey = SECKILL_PRODUCT_PREFIX + productId;
        String mappingKey = "seckill:order:" + productId + ":" + userId;
        String orderKey = "order:" + proposedOrderId;
        List<String> keys = List.of(productKey, mappingKey, orderKey, ORDER_STREAM);

        String cachedProduct = (String) redisTemplate.opsForHash().get(productKey, CHECKOUT_PRODUCT);
        SeckillProductVO product = cachedProduct == null ? null
                : orderJsonCodec.read(cachedProduct, SeckillProductVO.class);
        Order order = product == null ? null : pendingOrder(product, proposedOrderId, userId);

        long reserveStart = System.currentTimeMillis();
        List<?> result = reserve(keys, order, "", proposedOrderId);
        long code = ((Number) result.getFirst()).longValue();
        if (code == 6) {
            // 兼容已预热但还没有商品快照的活动。Lua 已校验活动和库存，尚未扣减。
            product = loadCheckoutProduct(productId, proposedOrderId);
            if (product == null) {
                code = 3;
            } else {
                order = pendingOrder(product, proposedOrderId, userId);
                reserveStart = System.currentTimeMillis();
                result = reserve(keys, order, orderJsonCodec.write(product), proposedOrderId);
                code = ((Number) result.getFirst()).longValue();
            }
        }

        if (code == 4) {
            order = orderJsonCodec.read((String) result.get(1), Order.class);
        }
        boolean accepted = code == 0 || code == 4;
        long orderId = accepted ? order.getOrderId() : proposedOrderId;
        String description = seckillResultDescription(code);
        orderMetrics.seckillResult(description.toLowerCase(Locale.ROOT));
        traceSuccess(orderId, "redis.stock.deduct", reserveStart,
                Map.of("resultCode", code, "description", description));
        traceBusinessResult(orderId, accepted ? "SUCCESS" : "FAILED", description, code);

        if (!accepted) {
            return ResponseResult.fail(switch ((int) code) {
                case 1 -> "秒杀活动已结束";
                case 2 -> "秒杀商品库存不足";
                case 3 -> "秒杀商品不存在或活动已结束";
                case 5 -> "已有抢购记录，订单暂不可用";
                default -> "秒杀执行异常";
            });
        }
        if (code == 0) {
            orderMetrics.redisOrderSaveSuccess();
            traceSuccess(orderId, "redis.order.save", reserveStart, Map.of(
                    "orderKey", orderKey, "mappingKey", mappingKey, "stream", ORDER_STREAM));
        }
        // Redis Stream still delivers the reservation if this synchronous persistence attempt fails.
        return ResponseResult.success(checkoutResponse(product, orderMapper.persistReservation(order)));
    }

    private List<?> reserve(List<String> keys, Order order, String snapshotToCache, long proposedOrderId) {
        String orderJson = order == null ? "" : orderJsonCodec.write(order);
        long start = System.currentTimeMillis();
        try {
            faultInjector.inject("REDIS_STOCK_ERROR");
            faultInjector.inject("REDIS_SLOW");
            if (order != null) {
                faultInjector.inject("REDIS_SAVE_ERROR");
            }
            List<?> result = orderMetrics.recordTime("redis.stock.deduct", () ->
                    redisTemplate.execute(SECKILL_SCRIPT, keys, orderJson, snapshotToCache));
            if (result == null || result.isEmpty()) {
                throw new IllegalStateException("Empty seckill reservation response");
            }
            orderMetrics.redisStockSuccess();
            return result;
        } catch (RuntimeException failure) {
            orderMetrics.redisStockFail();
            if (order != null) {
                orderMetrics.redisOrderSaveFail();
            }
            traceFailed(proposedOrderId, "redis.stock.deduct", start, Map.of("productKey", keys.getFirst()), failure);
            throw failure;
        }
    }

    private SeckillProductVO loadCheckoutProduct(String productId, long orderId) {
        long start = System.currentTimeMillis();
        try {
            faultInjector.inject("MYSQL_QUERY_ERROR");
            SeckillProductVO product = orderMetrics.recordTime("mysql.seckill.product.query",
                    () -> seckillMapper.selectSeckillProductById(productId));
            orderMetrics.querySuccess("mysql");
            traceSuccess(orderId, "mysql.seckill.product.query", start, Map.of("found", product != null));
            return product;
        } catch (RuntimeException failure) {
            orderMetrics.queryFail("mysql");
            traceFailed(orderId, "mysql.seckill.product.query", start, Map.of("productId", productId), failure);
            throw failure;
        }
    }

    private Order pendingOrder(SeckillProductVO product, long orderId, Long userId) {
        BigDecimal price = product.getSeckillPrice();
        LocalDateTime now = LocalDateTime.now().withNano(0);
        return Order.builder()
                .orderId(orderId)
                .orderNo(Long.toString(orderId))
                .userId(userId)
                .seckillProductId(product.getSeckillProductId())
                .productId(product.getProductId())
                .quantity(1)
                .seckillPrice(price)
                .totalAmount(price)
                .discountAmount(BigDecimal.ZERO)
                .payAmount(price)
                .status("PENDING")
                .payType("ALIPAY")
                .paymentFormIssued(false)
                .expireTime(now.plusMinutes(paymentTimeoutMinutes))
                .createTime(now)
                .productName(product.getProductName())
                .originalPrice(product.getOriginalPrice())
                .imageUrl(product.getImageUrl())
                .productDescription(product.getDescription())
                .brand(product.getBrand())
                .build();
    }

    private static SeckillProductVO checkoutResponse(SeckillProductVO product, Order order) {
        if (product == null) {
            // 活动库存缓存清理后，仍可以用订单的信息回答重试。
            product = new SeckillProductVO();
            product.setSeckillProductId(order.getSeckillProductId());
            product.setProductId(order.getProductId());
            product.setProductName(order.getProductName());
            product.setDescription(order.getProductDescription());
            product.setOriginalPrice(order.getOriginalPrice());
            product.setImageUrl(order.getImageUrl());
            product.setBrand(order.getBrand());
        }
        product.setSeckillPrice(order.getSeckillPrice());
        product.setOrderId(order.getOrderId().toString());
        product.setOrderStatus(order.getStatus());
        return product;
    }


    /**
     * 创建随机秒杀活动。
     *
     * 这个方法没有具体orderId，
     * 因此不能写入 trace:order:{orderId}。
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


        long expireTimeMs = endTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();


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


            seckillMapper.enqueueStockPreparation(seckillProduct.getSeckillProductId(), expireTimeMs,
                    orderJsonCodec.write(checkoutSnapshot(activity, seckillProduct, product)));
        }


        return ResponseResult.success(
                "秒杀活动创建成功"
        );
    }


    public void preparePendingActivityStock() {
        for (long seckillProductId : seckillMapper.selectDueStockPreparations()) {
            try {
                transactions.executeWithoutResult(status -> prepareActivityStock(seckillProductId));
            } catch (RuntimeException failure) {
                log.warn("Seckill stock preparation remains pending for {}", seckillProductId, failure);
                seckillMapper.deferStockPreparation(seckillProductId);
            }
        }
    }

    private void prepareActivityStock(long seckillProductId) {
        // Use the same row lock as activity settlement so a retry cannot recreate settled stock.
        var allocation = seckillMapper.selectAllocationForUpdate(seckillProductId);
        var task = seckillMapper.lockDueStockPreparation(seckillProductId);
        if (task == null) {
            return;
        }
        if (allocation == null) {
            throw new IllegalStateException("Missing seckill stock allocation: " + seckillProductId);
        }
        if (!seckillMapper.stockReturnRecorded("ACTIVITY_PRODUCT", seckillProductId)) {
            String key = SECKILL_PRODUCT_PREFIX + seckillProductId;
            Long prepared = redisTemplate.execute(PREPARE_ACTIVITY_STOCK, List.of(key, ORDER_STREAM),
                    allocation.getSeckillStock().toString(), Long.toString(task.expireTimeMs()), task.checkoutProduct());
            if (!Long.valueOf(1).equals(prepared)) {
                throw new IllegalStateException("Missing seckill stock preparation result: " + key);
            }
        }
        seckillMapper.completeStockPreparation(seckillProductId);
    }

    private static SeckillProductVO checkoutSnapshot(SeckillActivity activity, SeckillProduct sku, Product product) {
        SeckillProductVO snapshot = new SeckillProductVO();
        snapshot.setSeckillProductId(sku.getSeckillProductId().toString());
        snapshot.setActivityId(activity.getActivityId());
        snapshot.setSeckillPrice(sku.getSeckillPrice());
        snapshot.setSeckillStock(sku.getSeckillStock());
        snapshot.setLimitPerUser(sku.getLimitPerUser());
        snapshot.setActivityName(activity.getActivityName());
        snapshot.setStartTime(activity.getStartTime());
        snapshot.setEndTime(activity.getEndTime());
        snapshot.setProductId(product.getProductId());
        snapshot.setProductName(product.getProductName());
        snapshot.setOriginalPrice(product.getPrice());
        snapshot.setImageUrl(product.getImageUrl());
        snapshot.setDescription(product.getDescription());
        snapshot.setBrand(product.getBrand());
        snapshot.setSales(product.getSales());
        return snapshot;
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
                orderTraceRedisStore,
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
                orderTraceRedisStore,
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
                orderTraceRedisStore,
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
    private static void saveTraceSafely(
            OrderTraceRedisStore orderTraceRedisStore,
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


    private static String seckillResultDescription(long result) {
        return switch ((int) result) {
            case 0 -> "SUCCESS";
            case 1 -> "ACTIVITY_ENDED";
            case 2 -> "STOCK_EMPTY";
            case 3 -> "PRODUCT_NOT_FOUND";
            case 4 -> "ALREADY_ORDERED";
            case 5 -> "ORDER_NOT_FOUND";
            default -> "UNKNOWN";
        };
    }

    @Slf4j
    @Component
    @RequiredArgsConstructor
    @ConditionalOnProperty(prefix = "mall.seckill", name = "relay-enabled", matchIfMissing = true)
    public static class SeckillStreamRelay {
        private static final String GROUP_NAME = "seckill-order-relay";
        private static final String BEGINNING = "0-0";
        private static final byte[] STREAM = ORDER_STREAM.getBytes(StandardCharsets.UTF_8);
        private static final byte[] GROUP = GROUP_NAME.getBytes(StandardCharsets.UTF_8);
        private static final int BATCH_SIZE = 16;
        private static final long CLAIM_IDLE_MILLIS = 60_000;
        private static final RedisScript<Long> ACKNOWLEDGE = RedisScript.of("""
                local acked = redis.call('XACK', KEYS[1], ARGV[1], ARGV[2])
                if acked == 1 then redis.call('XDEL', KEYS[1], ARGV[2]) end
                return acked
                """, Long.class);

        private final StringRedisTemplate redisTemplate;
        private final RocketMQTemplate rocketMQTemplate;
        private final FaultInjector faultInjector;
        private final OrderMetrics orderMetrics;
        private final OrderTraceRedisStore orderTraceRedisStore;
        private final SecKillService seckillService;
        private final Consumer<byte[]> consumer =
                Consumer.from(GROUP, UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));

        private boolean groupReady;
        private String reclaimCursor = BEGINNING;

        @Scheduled(fixedDelayString = "${mall.seckill.relay-delay-ms:500}")
        public void prepareActivityStock() {
            seckillService.preparePendingActivityStock();
        }

        @Scheduled(fixedDelayString = "${mall.seckill.relay-delay-ms:500}")
        public void relay() {
            try {
                initializeGroup();
                var pending = redis(commands -> commands.xautoclaim(STREAM,
                        XAutoClaimArgs.Builder.xautoclaim(consumer, CLAIM_IDLE_MILLIS, reclaimCursor)
                                .count(BATCH_SIZE)));
                reclaimCursor = pending.getId();
                pending.getMessages().forEach(this::forward);

                var fresh = redis(commands -> commands.xreadgroup(consumer,
                        XReadArgs.Builder.count(BATCH_SIZE), XReadArgs.StreamOffset.lastConsumed(STREAM)));
                if (fresh != null) {
                    fresh.forEach(this::forward);
                }
            } catch (RuntimeException failure) {
                groupReady = false;
                reclaimCursor = BEGINNING;
                log.warn("Seckill order stream poll failed", failure);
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
                entry.getBody().forEach((key, value) -> fields.put(
                        new String(key, StandardCharsets.UTF_8), new String(value, StandardCharsets.UTF_8)));
                String activityStockKey = fields.get("activityStockKey");
                if (activityStockKey != null) {
                    sendActivityStockCheck(activityStockKey, Long.parseLong(fields.get("expireTime")));
                } else {
                    String orderKey = fields.get("orderKey");
                    String mappingKey = fields.get("mappingKey");
                    if (orderKey == null || !orderKey.startsWith("order:") || mappingKey == null) {
                        throw new IllegalArgumentException("Invalid seckill order stream entry");
                    }
                    sendCancelCheck(orderKey, mappingKey);
                }
                redisTemplate.execute(ACKNOWLEDGE, List.of(ORDER_STREAM), GROUP_NAME, entry.getId());
            } catch (RuntimeException failure) {
                log.warn("Seckill order stream entry {} remains pending", entry.getId(), failure);
            }
        }

        private void sendActivityStockCheck(String key, long expireTime) {
            long remainingMillis = expireTime - System.currentTimeMillis();
            long delaySeconds = Math.max(1, (remainingMillis + 999) / 1000);
            SendResult receipt = rocketMQTemplate.syncSendDelayTimeSeconds("seckill-stock-topic:restock",
                    key, delaySeconds);
            if (receipt == null || receipt.getSendStatus() != SendStatus.SEND_OK) {
                throw new IllegalStateException("RocketMQ did not confirm seckill stock return check: " + key);
            }
        }

        private void sendCancelCheck(String orderKey, String mappingKey) {
            long orderId = Long.parseLong(orderKey.substring("order:".length()));
            long start = System.currentTimeMillis();
            try {
                faultInjector.inject("MQ_SEND_ERROR");
                SendResult receipt = orderMetrics.recordTime("mq.order.cancel.send", () -> rocketMQTemplate
                        .syncSendDelayTimeSeconds(ORDER_TOPIC + ":" + CANCEL_TAG, orderKey + "&" + mappingKey, 1));
                if (receipt == null || receipt.getSendStatus() != SendStatus.SEND_OK) {
                    throw new IllegalStateException("RocketMQ did not confirm order cancellation check: " + receipt);
                }
                orderMetrics.mqSendSuccess(ORDER_TOPIC, CANCEL_TAG);
                traceSend(orderId, start, null);
            } catch (RuntimeException failure) {
                orderMetrics.mqSendFail(ORDER_TOPIC, CANCEL_TAG);
                traceSend(orderId, start, failure);
                throw failure;
            }
        }

        private void traceSend(long orderId, long start, RuntimeException failure) {
            saveTraceSafely(orderTraceRedisStore, orderId, TraceRecord.builder()
                    .stage("mq.send.order.create")
                    .service(SERVICE_NAME)
                    .status(failure == null ? "SUCCESS" : "FAILED")
                    .costMs(System.currentTimeMillis() - start)
                    .errorType(failure == null ? null : failure.getClass().getSimpleName())
                    .errorMessage(failure == null ? null : failure.getMessage())
                    .extra(Map.of("topic", ORDER_TOPIC, "tag", CANCEL_TAG))
                    .build());
        }

        // Spring Data Redis 目前未提供 XAUTOCLAIM，使用当前项目的 Lettuce 连接。
        @SuppressWarnings("unchecked")
        private <T> T redis(Function<RedisStreamAsyncCommands<byte[], byte[]>, RedisFuture<T>> command) {
            return redisTemplate.execute((RedisCallback<T>) connection -> {
                if (!(connection.getNativeConnection() instanceof RedisStreamAsyncCommands<?, ?> nativeConnection)) {
                    throw new IllegalStateException("Seckill stream relay requires Lettuce");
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
    }
}
