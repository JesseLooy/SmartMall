package org.smartmall.order_coupon_service.service;

import org.springframework.stereotype.Service;

import lombok.RequiredArgsConstructor;
import org.smartmall.order_coupon_service.mapper.OrderMapper;
import org.smartmall.order_coupon_service.trace.OrderMetrics;
import org.smartmall.order_coupon_service.trace.OrderTraceRedisStore;
import org.smartmall.rpc.TraceOrderService;
import org.smartmall.rpc.dto.Order;
import org.smartmall.rpc.dto.TraceRecord;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.smartmall.common.Json;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


/**
 * Order RPC服务实现。
 *
 * 通过自研RPC框架对AI Service暴露订单查询和订单诊断能力。
 *
 * 订单链路统一存储在Redis：
 *
 * Key:
 * trace:order:{orderId}
 *
 * Type:
 * Hash
 *
 * Field:
 * redis.stock.deduct
 * business.seckill.check
 * mysql.seckill.product.query
 * order.create
 * order.serialize
 * redis.order.save
 * mq.send.order.create
 * mq.order.cancel.consume
 * mysql.order.insert
 * redis.order.delete
 * mq.stock.restock.send
 * ...
 *
 * Value:
 * TraceRecord JSON
 */
@Service
@RequiredArgsConstructor
public class OrderService
        implements TraceOrderService {


    /**
     * 两个实际写入类中的订单链路阶段。
     * Redis Hash 本身无序，因此 RPC 返回时按这个顺序整理。
     */
    private static final List<String> TRACE_STAGE_ORDER =
            List.of(
                    "redis.stock.deduct",
                    "business.seckill.check",
                    "mysql.seckill.product.query",
                    "order.create",
                    "order.serialize",
                    "redis.order.save",
                    "mq.send.order.create",

                    "redis.order.query",
                    "redis.order.deserialize",
                    "order.lock.acquire",
                    "order.expire.check",

                    "mysql.order.insert",
                    "redis.order.delete",
                    "mq.order.cancel.send",
                    "mq.stock.restock.send",
                    "mq.order.cancel.consume"
            );


    private final OrderMapper orderMapper;

    private final StringRedisTemplate redisTemplate;

    private final Json orderJsonCodec;

    /**
     * Prometheus Metrics
     */
    private final OrderMetrics orderMetrics;

    /**
     * 订单Trace统一Redis存储层。
     */
    private final OrderTraceRedisStore orderTraceRedisStore;

    public List<Order> select(String userId){
        return orderMapper.selectAll(userId);
    }
    public List<Order> select(String userId, String status){
        return orderMapper.select(userId, status);
    }
    public Order getOrderByOrderId(String userId, String orderId) {
        return orderMapper.getOrderByOrderId(userId, orderId);
    }
    /**
     * =====================================================
     * 查询用户全部订单
     * =====================================================
     */
    @Override
    public List<Order> selectAllOrders(
            String userId
    ) {

        try {

            List<Order> result =
                    orderMetrics.recordTime(
                            "mysql.selectAll",
                            () ->
                                    orderMapper.selectAll(
                                            userId
                                    )
                    );


            orderMetrics.querySuccess(
                    "mysql"
            );


            return result;


        } catch (Exception e) {

            orderMetrics.queryFail(
                    "mysql"
            );

            throw e;
        }
    }


    /**
     * =====================================================
     * 根据状态查询用户订单
     * =====================================================
     */
    @Override
    public List<Order> selectOrdersByStatus(
            String userId,
            String status
    ) {

        try {

            List<Order> result =
                    orderMetrics.recordTime(
                            "mysql.selectByStatus",
                            () ->
                                    orderMapper.select(
                                            userId,
                                            status
                                    )
                    );


            orderMetrics.querySuccess(
                    "mysql"
            );


            return result;


        } catch (Exception e) {

            orderMetrics.queryFail(
                    "mysql"
            );

            throw e;
        }
    }


    /**
     * =====================================================
     * userId + orderId 查询订单
     * =====================================================
     */
    @Override
    public Order getOrderByUserAndOrderId(
            String userId,
            String orderId
    ) {

        try {

            Order order =
                    orderMetrics.recordTime(
                            "mysql.query",
                            () ->
                                    orderMapper
                                            .getOrderByOrderId(
                                                    userId,
                                                    orderId
                                            )
                    );


            orderMetrics.querySuccess(
                    "mysql"
            );


            return order;


        } catch (Exception e) {

            orderMetrics.queryFail(
                    "mysql"
            );

            throw e;
        }
    }


    /**
     * =====================================================
     * 根据 orderId 查询订单
     *
     * Redis优先
     *     ↓ MISS
     * MySQL
     * =====================================================
     */
    @Override
    public Order getOrderByOrderId(
            String orderId
    ) {

        String orderKey =
                "order:"
                        + orderId;


        /*
         * =========================
         * 1. Redis
         * =========================
         */
        String orderJson;


        try {

            orderJson =
                    orderMetrics.recordTime(
                            "redis.query",
                            () ->
                                    redisTemplate
                                            .opsForValue()
                                            .get(orderKey)
                    );


            orderMetrics.querySuccess(
                    "redis"
            );


        } catch (Exception e) {

            orderMetrics.queryFail(
                    "redis"
            );

            throw e;
        }


        /*
         * Redis命中
         */
        if (orderJson != null) {

            return orderJsonCodec.read(
                    orderJson,
                    Order.class
            );
        }


        /*
         * =========================
         * 2. MySQL
         * =========================
         */
        try {

            Order order =
                    orderMetrics.recordTime(
                            "mysql.query",
                            () ->
                                    orderMapper.getOrderById(
                                            orderId
                                    )
                    );


            orderMetrics.querySuccess(
                    "mysql"
            );


            return order;


        } catch (Exception e) {

            orderMetrics.queryFail(
                    "mysql"
            );

            throw e;
        }
    }


    /**
     * =====================================================
     * AI诊断：
     *
     * 查询当前订单完整执行链路。
     *
     * Redis结构：
     *
     * Key:
     * trace:order:{orderId}
     *
     * Type:
     * Hash
     *
     * Field:
     * 各个 stage
     *
     * Value:
     * TraceRecord JSON
     * =====================================================
     */
    @Override
    public String getOrderTraceInf(
            String orderId
    ) {

        Long id =
                parseOrderId(
                        orderId
                );


        Map<String, TraceRecord> trace =
                orderTraceRedisStore.getAll(
                        id
                );


        if (trace == null
                || trace.isEmpty()) {

            return emptyResult(
                    orderId,
                    "ALL",
                    "No order trace information found"
            );
        }


        Map<String, TraceRecord> orderedTrace =
                orderTrace(
                        trace
                );


        Map<String, Object> response =
                new LinkedHashMap<>();


        response.put(
                "orderId",
                orderId
        );

        response.put(
                "found",
                true
        );

        response.put(
                "trace",
                orderedTrace
        );


        return orderJsonCodec.write(
                        response
                );
    }


    /**
     * =====================================================
     * Redis诊断信息。
     *
     * 根据 SecKillService + CancelOrderConsumer
     * 实际写入的 Field，目前会包含：
     *
     * redis.stock.deduct
     * redis.order.save
     * redis.order.query
     * redis.order.deserialize
     * order.lock.acquire
     * redis.order.delete
     * =====================================================
     */
    @Override
    public String getRedisDetail(
            String orderId
    ) {

        return getTraceByType(
                orderId,
                "REDIS"
        );
    }


    /**
     * =====================================================
     * MQ诊断信息。
     *
     * 实际会包含：
     *
     * mq.send.order.create
     * order.expire.check
     * mq.order.cancel.send
     * mq.stock.restock.send
     * mq.order.cancel.consume
     * =====================================================
     */
    @Override
    public String getMqDetail(
            String orderId
    ) {

        return getTraceByType(
                orderId,
                "MQ"
        );
    }


    /**
     * =====================================================
     * MySQL诊断信息。
     *
     * 实际会包含：
     *
     * mysql.seckill.product.query
     * mysql.order.insert
     * =====================================================
     */
    @Override
    public String getMysqlDetail(
            String orderId
    ) {

        return getTraceByType(
                orderId,
                "MYSQL"
        );
    }


    /**
     * =====================================================
     * 从完整 Trace 中筛选 Redis / MQ / MySQL。
     * =====================================================
     */
    private String getTraceByType(
            String orderId,
            String type
    ) {

        Long id =
                parseOrderId(
                        orderId
                );


        Map<String, TraceRecord> allTrace =
                orderTraceRedisStore.getAll(
                        id
                );


        if (allTrace == null
                || allTrace.isEmpty()) {

            return emptyResult(
                    orderId,
                    type,
                    "No order trace information found"
            );
        }


        Map<String, TraceRecord> result =
                new LinkedHashMap<>();


        /*
         * 先按照真实订单链路顺序放入。
         */
        for (String field : TRACE_STAGE_ORDER) {

            TraceRecord record =
                    allTrace.get(
                            field
                    );


            if (record == null) {
                continue;
            }


            if (matchTraceType(
                    field,
                    type
            )) {

                result.put(
                        field,
                        record
                );
            }
        }


        /*
         * 如果以后增加了新 Field，
         * 即使没及时加入 TRACE_STAGE_ORDER，
         * 也不会被 RPC 层漏掉。
         */
        allTrace.forEach(
                (field, record) -> {

                    if (!result.containsKey(field)
                            && matchTraceType(
                            field,
                            type
                    )) {

                        result.put(
                                field,
                                record
                        );
                    }
                }
        );


        if (result.isEmpty()) {

            return emptyResult(
                    orderId,
                    type,
                    "No component trace information found"
            );
        }


        Map<String, Object> response =
                new LinkedHashMap<>();


        response.put(
                "orderId",
                orderId
        );

        response.put(
                "component",
                type
        );

        response.put(
                "found",
                true
        );

        response.put(
                "trace",
                result
        );


        return orderJsonCodec.write(
                        response
                );
    }


    /**
     * =====================================================
     * 根据两个写入类中的真实 Field 判断组件。
     * =====================================================
     */
    private boolean matchTraceType(
            String field,
            String type
    ) {

        if (field == null
                || type == null) {

            return false;
        }


        return switch (
                type.toUpperCase()
                ) {

            case "REDIS" ->
                    field.startsWith(
                            "redis."
                    )
                            /*
                             * CancelOrderConsumer 中
                             * 这个操作 component=REDIS，
                             * 但 Field 是 order.lock.acquire。
                             */
                            || "order.lock.acquire"
                            .equals(field);


            case "MQ" ->
                    field.startsWith(
                            "mq."
                    )
                            /*
                             * CancelOrderConsumer 中
                             * order.expire.check 被当作 MQ 流程的一部分记录。
                             */
                            || "order.expire.check"
                            .equals(field);


            case "MYSQL" ->
                    field.startsWith(
                            "mysql."
                    );


            default ->
                    false;
        };
    }


    /**
     * =====================================================
     * Redis Hash 本身无序。
     *
     * 这里把完整订单 Trace 按真实业务流程重新排列，
     * 方便 AI 直接理解链路。
     * =====================================================
     */
    private Map<String, TraceRecord> orderTrace(
            Map<String, TraceRecord> source
    ) {

        Map<String, TraceRecord> result =
                new LinkedHashMap<>();


        for (String stage : TRACE_STAGE_ORDER) {

            TraceRecord record =
                    source.get(
                            stage
                    );


            if (record != null) {

                result.put(
                        stage,
                        record
                );
            }
        }


        /*
         * 未知的新阶段放到最后，
         * 避免未来增加 Trace 后这里漏数据。
         */
        source.forEach(
                (stage, record) ->
                        result.putIfAbsent(
                                stage,
                                record
                        )
        );


        return result;
    }


    /**
     * 构造没有数据时的统一 JSON。
     */
    private String emptyResult(
            String orderId,
            String component,
            String message
    ) {

        Map<String, Object> response =
                new LinkedHashMap<>();


        response.put(
                "orderId",
                orderId
        );

        response.put(
                "component",
                component
        );

        response.put(
                "found",
                false
        );

        response.put(
                "message",
                message
        );


        return orderJsonCodec.write(
                        response
                );
    }


    /**
     * =====================================================
     * String orderId -> Long
     * =====================================================
     */
    private Long parseOrderId(
            String orderId
    ) {

        if (orderId == null
                || orderId.isBlank()) {

            throw new IllegalArgumentException(
                    "orderId cannot be empty"
            );
        }


        try {

            return Long.valueOf(
                    orderId
            );


        } catch (NumberFormatException e) {

            throw new IllegalArgumentException(
                    "Invalid orderId: "
                            + orderId,
                    e
            );
        }
    }
}
