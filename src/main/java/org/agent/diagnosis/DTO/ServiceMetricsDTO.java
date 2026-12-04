package org.agent.diagnosis.DTO;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ServiceMetricsDTO {

    /**
     * 服务名称
     * 例如：
     * seckill-service
     * order-service
     */
    private String service;

    /**
     * 查询时间范围
     * 例如：
     * 1m / 5m / 10m / 30m / 1h
     */
    private String timeRange;


    /*
     * =========================
     * HTTP指标
     * =========================
     */

    /**
     * 每秒请求数
     */
    private Double qps;

    /**
     * HTTP 5xx错误率
     *
     * 这里建议直接保存百分比：
     * 例如 3.2 表示 3.2%
     */
    private Double errorRate;

    /**
     * HTTP P95延迟，单位ms
     */
    private Double p95Ms;

    /**
     * HTTP P99延迟，单位ms
     */
    private Double p99Ms;


    /*
     * =========================
     * JVM / Process指标
     * =========================
     */

    /**
     * CPU使用率
     *
     * 例如：
     * 35.2 表示 35.2%
     */
    private Double cpuUsage;


    /*
     * =========================
     * 数据库连接池 Hikari
     * =========================
     */

    /**
     * 当前正在使用的数据库连接数
     */
    private Double dbActive;

    /**
     * 最大数据库连接数
     */
    private Double dbMax;

    /**
     * 当前等待获取数据库连接的线程数
     */
    private Double dbPending;


    /*
     * =========================
     * 订单业务指标
     * =========================
     */

    /**
     * MQ Producer发送失败率
     *
     * 百分比
     */
    private Double mqSendFailRate;

    /**
     * MQ Consumer消费失败率
     *
     * 百分比
     */
    private Double mqConsumeFailRate;

    /**
     * MySQL订单落库失败率
     *
     * 百分比
     */
    private Double mysqlInsertFailRate;
}