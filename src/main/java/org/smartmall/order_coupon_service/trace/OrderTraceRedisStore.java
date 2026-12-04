package org.smartmall.order_coupon_service.trace;

import lombok.RequiredArgsConstructor;
import org.smartmall.rpc.dto.TraceRecord;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.smartmall.common.Json;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class OrderTraceRedisStore {

    /**
     * Redis Key：
     *
     * trace:order:{orderId}
     */
    private static final String TRACE_PREFIX =
            "trace:order:";

    /**
     * Trace只用于短期故障诊断。
     *
     * 每次有新链路写入时重新刷新TTL。
     */
    private static final Duration TRACE_TTL =
            Duration.ofMinutes(30);


    private final StringRedisTemplate redisTemplate;

    private final Json orderJsonCodec;


    /**
     * ==========================================
     * 写入某一个链路阶段
     * ==========================================
     *
     * Redis最终结构：
     *
     * trace:order:123456
     *
     * Hash：
     *
     * redis.stock.deduct
     *      -> TraceRecord JSON
     *
     * redis.order.save
     *      -> TraceRecord JSON
     *
     * mq.order.cancel.send
     *      -> TraceRecord JSON
     *
     * mq.order.cancel.consume
     *      -> TraceRecord JSON
     *
     * mysql.order.insert
     *      -> TraceRecord JSON
     */
    public void save(
            Long orderId,
            String field,
            TraceRecord record
    ) {

        if (orderId == null) {
            throw new IllegalArgumentException(
                    "orderId cannot be null"
            );
        }

        if (field == null
                || field.isBlank()) {

            throw new IllegalArgumentException(
                    "trace field cannot be empty"
            );
        }

        if (record == null) {
            throw new IllegalArgumentException(
                    "TraceRecord cannot be null"
            );
        }


        String key =
                buildKey(orderId);


        String json =
                orderJsonCodec.write(
                        record
                );


        /*
         * HSET
         *
         * trace:order:{orderId}
         *      field
         *      TraceRecord JSON
         */
        redisTemplate
                .opsForHash()
                .put(
                        key,
                        field,
                        json
                );


        /*
         * 每次有新链路写入，
         * 延长该订单 Trace 的生命周期。
         */
        redisTemplate.expire(
                key,
                TRACE_TTL
        );
    }


    /**
     * ==========================================
     * 查询指定阶段
     * ==========================================
     */
    public TraceRecord get(
            Long orderId,
            String field
    ) {

        String key =
                buildKey(orderId);


        Object value =
                redisTemplate
                        .opsForHash()
                        .get(
                                key,
                                field
                        );


        if (value == null) {

            return null;
        }


        return orderJsonCodec.read(
                value.toString(),
                TraceRecord.class
        );
    }


    /**
     * ==========================================
     * 查询某订单完整链路
     * ==========================================
     */
    public Map<String, TraceRecord> getAll(
            Long orderId
    ) {

        String key =
                buildKey(orderId);


        Map<Object, Object> values =
                redisTemplate
                        .opsForHash()
                        .entries(key);


        Map<String, TraceRecord> result =
                new LinkedHashMap<>();


        if (values == null
                || values.isEmpty()) {

            return result;
        }


        values.forEach(
                (field, value) -> {

                    TraceRecord record =
                            orderJsonCodec.read(
                                    value.toString(),
                                    TraceRecord.class
                            );

                    result.put(
                            field.toString(),
                            record
                    );
                }
        );


        return result;
    }


    /**
     * ==========================================
     * AI / RPC如果只想直接拿JSON
     * ==========================================
     */
    public String getAllJson(
            Long orderId
    ) {

        return orderJsonCodec.write(
                        getAll(orderId)
                );
    }


    /**
     * ==========================================
     * 判断该订单是否存在Trace
     * ==========================================
     */
    public boolean exists(
            Long orderId
    ) {

        Boolean exists =
                redisTemplate.hasKey(
                        buildKey(orderId)
                );


        return Boolean.TRUE.equals(
                exists
        );
    }


    /**
     * ==========================================
     * 删除完整Trace
     * ==========================================
     */
    public void delete(
            Long orderId
    ) {

        redisTemplate.delete(
                buildKey(orderId)
        );
    }


    /**
     * ==========================================
     * 删除某一个阶段
     * ==========================================
     */
    public void deleteField(
            Long orderId,
            String field
    ) {

        redisTemplate
                .opsForHash()
                .delete(
                        buildKey(orderId),
                        field
                );
    }


    /**
     * 构造Redis Key
     */
    private String buildKey(
            Long orderId
    ) {

        if (orderId == null) {

            throw new IllegalArgumentException(
                    "orderId cannot be null"
            );
        }


        return TRACE_PREFIX
                + orderId;
    }
}