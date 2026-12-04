package org.smartmall.order_coupon_service.trace;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

@Component
@RequiredArgsConstructor
public class OrderMetrics {

    private final MeterRegistry meterRegistry;


    /**
     * 统计一个操作的整体耗时。
     *
     * TraceExecutor：记录某一次请求耗时
     * Timer：统计整体 P95/P99 等
     */
    public <T> T recordTime(
            String operation,
            Supplier<T> task
    ) {

        Timer timer = Timer.builder("seckill_operation_duration")
                .tag("operation", operation)
                .register(meterRegistry);

        return timer.record(task);
    }


    public void recordTime(
            String operation,
            Runnable task
    ) {

        Timer timer = Timer.builder("seckill_operation_duration")
                .tag("operation", operation)
                .register(meterRegistry);

        timer.record(task);
    }


    /*
     * ==============================
     * Redis Lua 技术调用
     * ==============================
     */

    public void redisStockSuccess() {

        meterRegistry.counter(
                "seckill_redis_stock_total",
                "result", "success"
        ).increment();
    }


    public void redisStockFail() {

        meterRegistry.counter(
                "seckill_redis_stock_total",
                "result", "failed"
        ).increment();
    }


    /*
     * ==============================
     * 秒杀业务结果
     *
     * 注意：
     * 库存不足并不是 Redis 故障，
     * 所以和 Redis 技术失败分开统计。
     * ==============================
     */

    public void seckillResult(String result) {

        meterRegistry.counter(
                "seckill_business_total",
                "result", result
        ).increment();
    }


    /*
     * ==============================
     * Redis订单缓存
     * ==============================
     */

    public void redisOrderSaveSuccess() {

        meterRegistry.counter(
                "seckill_redis_save_total",
                "result", "success"
        ).increment();
    }


    public void redisOrderSaveFail() {

        meterRegistry.counter(
                "seckill_redis_save_total",
                "result", "failed"
        ).increment();
    }


    /*
     * ==============================
     * RocketMQ Producer
     * ==============================
     */

    public void mqSendSuccess(
            String topic,
            String tag
    ) {

        meterRegistry.counter(
                "seckill_mq_send_total",
                "topic", topic,
                "tag", tag,
                "result", "success"
        ).increment();
    }


    public void mqSendFail(
            String topic,
            String tag
    ) {

        meterRegistry.counter(
                "seckill_mq_send_total",
                "topic", topic,
                "tag", tag,
                "result", "failed"
        ).increment();
    }

    public void querySuccess(String source) {

        meterRegistry.counter(
                "seckill_query_total",
                "source", source,
                "result", "success"
        ).increment();
    }


    public void queryFail(String source) {

        meterRegistry.counter(
                "seckill_query_total",
                "source", source,
                "result", "failed"
        ).increment();
    }

    public void mysqlInsertSuccess() {

        meterRegistry.counter(
                "seckill_mysql_insert_total",
                "result", "success"
        ).increment();
    }


    public void mysqlInsertFail() {

        meterRegistry.counter(
                "seckill_mysql_insert_total",
                "result", "failed"
        ).increment();
    }

    public void mqConsumeSuccess(
            String topic,
            String tag
    ) {

        meterRegistry.counter(
                "seckill_mq_consume_total",
                "topic", topic,
                "tag", tag,
                "result", "success"
        ).increment();
    }


    public void mqConsumeFail(
            String topic,
            String tag
    ) {

        meterRegistry.counter(
                "seckill_mq_consume_total",
                "topic", topic,
                "tag", tag,
                "result", "failed"
        ).increment();
    }
}