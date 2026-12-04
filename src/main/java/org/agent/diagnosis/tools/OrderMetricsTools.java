package org.agent.diagnosis.tools;

import org.springframework.beans.factory.annotation.Value;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Component
public class OrderMetricsTools {

    // =========================================================
    // Prometheus
    // =========================================================


    private static final Pattern TIME_RANGE_PATTERN =
            Pattern.compile("^\\d+[smhd]$");

    private static final Pattern SERVICE_PATTERN =
            Pattern.compile("^[a-zA-Z0-9_-]+$");


    // =========================================================
    // Metric 名称
    //
    // 必须与 OrderMetrics 中注册的名字完全一致
    // =========================================================

    private static final String OPERATION_DURATION =
            "seckill_operation_duration";

    private static final String REDIS_STOCK_TOTAL =
            "seckill_redis_stock_total";

    private static final String BUSINESS_TOTAL =
            "seckill_business_total";

    private static final String REDIS_SAVE_TOTAL =
            "seckill_redis_save_total";

    private static final String MQ_SEND_TOTAL =
            "seckill_mq_send_total";

    private static final String QUERY_TOTAL =
            "seckill_query_total";

    private static final String MYSQL_INSERT_TOTAL =
            "seckill_mysql_insert_total";

    private static final String MQ_CONSUME_TOTAL =
            "seckill_mq_consume_total";


    /**
     * CancelOrderConsumer 中已经使用的 operation。
     */
    private static final String MYSQL_INSERT_OPERATION =
            "mysql.order.insert";


    private final RestClient prometheusClient;

    private final ObjectMapper objectMapper;


    public OrderMetricsTools(ObjectMapper objectMapper,
            @Value("${prometheus.url}") String prometheusUrl) {

        this.objectMapper = objectMapper;

        this.prometheusClient = RestClient.builder()
                .baseUrl(prometheusUrl)
                .build();
    }


    // =========================================================
    // 1. 秒杀业务结果
    // =========================================================

    /**
     * OrderMetrics 中：
     *
     * seckill_business_total{
     *     result="xxx"
     * }
     *
     * result 是动态传入的，所以这里不假定：
     *
     * success
     * cancel
     * stock_insufficient
     *
     * 等固定值，而是直接把 Prometheus 中真实存在的
     * result 分组返回给 AI。
     */
    @Tool(description = """
            查询秒杀业务最近一段时间的业务结果统计。

            数据来自：
            seckill_business_total

            返回：
            - 秒杀业务事件总数
            - 按result分类后的数量

            result具体有哪些值取决于业务服务实际写入的数据，
            Tool不会自行假设业务状态。

            用于判断：
            - 秒杀成功情况
            - 库存不足等业务结果
            - 某类业务结果是否突然大量增加

            service示例：smartmall
            timeRange示例：5m、10m、1h
            """)
    public BusinessMetrics queryOrderMetrics(
            String service,
            String timeRange) {

        validate(service, timeRange);

        double total = increase(
                BUSINESS_TOTAL,
                service,
                timeRange
        );

        Map<String, Double> resultCounts =
                queryIncreaseGroupByLabel(
                        BUSINESS_TOTAL,
                        service,
                        timeRange,
                        "result"
                );

        return new BusinessMetrics(
                service,
                timeRange,
                total,
                resultCounts
        );
    }


    // =========================================================
    // 2. Redis
    // =========================================================

    @Tool(description = """
            查询秒杀订单Redis阶段最近一段时间的运行情况。

            数据来自：
            - seckill_redis_stock_total
            - seckill_redis_save_total

            返回：
            - Redis库存操作总数
            - Redis库存操作成功数
            - Redis库存操作失败数
            - Redis库存失败率
            - Redis订单保存总数
            - Redis订单保存成功数
            - Redis订单保存失败数
            - Redis订单保存失败率

            当单个订单显示Redis阶段异常时调用，
            用于判断是否存在Redis系统性故障。

            service示例：smartmall
            timeRange示例：5m
            """)
    public RedisMetrics queryRedisMetrics(
            String service,
            String timeRange) {

        validate(service, timeRange);


        // =========================
        // Redis 库存操作
        // =========================

        double stockTotal = increase(
                REDIS_STOCK_TOTAL,
                service,
                timeRange
        );

        double stockSuccess = increaseByResult(
                REDIS_STOCK_TOTAL,
                service,
                timeRange,
                "success"
        );

        double stockFail = increaseByResult(
                REDIS_STOCK_TOTAL,
                service,
                timeRange,
                "failed"
        );

        double stockFailRate =
                calculateRate(
                        stockFail,
                        stockTotal
                );


        // =========================
        // Redis 订单保存
        // =========================

        double saveTotal = increase(
                REDIS_SAVE_TOTAL,
                service,
                timeRange
        );

        double saveSuccess = increaseByResult(
                REDIS_SAVE_TOTAL,
                service,
                timeRange,
                "success"
        );

        double saveFail = increaseByResult(
                REDIS_SAVE_TOTAL,
                service,
                timeRange,
                "failed"
        );

        double saveFailRate =
                calculateRate(
                        saveFail,
                        saveTotal
                );


        return new RedisMetrics(
                service,
                timeRange,

                stockTotal,
                stockSuccess,
                stockFail,
                stockFailRate,

                saveTotal,
                saveSuccess,
                saveFail,
                saveFailRate
        );
    }


    // =========================================================
    // 3. RocketMQ Producer
    // =========================================================

    @Tool(description = """
            查询秒杀系统RocketMQ消息发送端最近一段时间的运行情况。

            数据来自：
            seckill_mq_send_total

            Counter包含：
            - topic
            - tag
            - result

            当前Tool统计所有topic和tag的整体情况。

            返回：
            - MQ发送总数
            - MQ发送成功数
            - MQ发送失败数
            - MQ发送失败率

            当订单已经写入Redis，
            但后续消息链路异常时调用。

            service示例：smartmall
            timeRange示例：5m
            """)
    public MqProducerMetrics queryMqProducerMetrics(
            String service,
            String timeRange) {

        validate(service, timeRange);

        double sendTotal = increase(
                MQ_SEND_TOTAL,
                service,
                timeRange
        );

        double sendSuccess = increaseByResult(
                MQ_SEND_TOTAL,
                service,
                timeRange,
                "success"
        );

        double sendFail = increaseByResult(
                MQ_SEND_TOTAL,
                service,
                timeRange,
                "failed"
        );

        double sendFailRate =
                calculateRate(
                        sendFail,
                        sendTotal
                );

        return new MqProducerMetrics(
                service,
                timeRange,
                sendTotal,
                sendSuccess,
                sendFail,
                sendFailRate
        );
    }


    // =========================================================
    // 4. RocketMQ Consumer
    // =========================================================

    @Tool(description = """
            查询秒杀系统RocketMQ消费者最近一段时间的运行情况。

            数据来自：
            seckill_mq_consume_total

            Counter包含：
            - topic
            - tag
            - result

            返回：
            - MQ消费总数
            - MQ消费成功数
            - MQ消费失败数
            - MQ消费失败率

            注意：
            当前OrderMetrics没有单独记录MQ重试次数，
            所以这里不会查询不存在的retry指标。

            当MQ Producer发送成功但后续订单没有正常处理时调用。

            service示例：smartmall
            timeRange示例：5m
            """)
    public MqConsumerMetrics queryMqConsumerMetrics(
            String service,
            String timeRange) {

        validate(service, timeRange);

        double consumeTotal = increase(
                MQ_CONSUME_TOTAL,
                service,
                timeRange
        );

        double consumeSuccess = increaseByResult(
                MQ_CONSUME_TOTAL,
                service,
                timeRange,
                "success"
        );

        double consumeFail = increaseByResult(
                MQ_CONSUME_TOTAL,
                service,
                timeRange,
                "failed"
        );

        double consumeFailRate =
                calculateRate(
                        consumeFail,
                        consumeTotal
                );

        return new MqConsumerMetrics(
                service,
                timeRange,
                consumeTotal,
                consumeSuccess,
                consumeFail,
                consumeFailRate
        );
    }


    // =========================================================
    // 5. MySQL
    // =========================================================

    @Tool(description = """
            查询秒杀订单MySQL落库阶段最近一段时间的运行情况。

            数据来自：
            - seckill_mysql_insert_total
            - seckill_operation_duration

            返回：
            - MySQL插入总数
            - 插入成功数
            - 插入失败数
            - 插入失败率
            - MySQL插入平均耗时
            - MySQL插入操作次数

            当前OrderMetrics并没有显式开启Histogram，
            因此这里不强行查询P95/P99 bucket。

            service示例：smartmall
            timeRange示例：5m
            """)
    public MysqlMetrics queryMysqlMetrics(
            String service,
            String timeRange) {

        validate(service, timeRange);


        // =========================
        // INSERT 成功 / 失败
        // =========================

        double insertTotal = increase(
                MYSQL_INSERT_TOTAL,
                service,
                timeRange
        );

        double insertSuccess = increaseByResult(
                MYSQL_INSERT_TOTAL,
                service,
                timeRange,
                "success"
        );

        double insertFail = increaseByResult(
                MYSQL_INSERT_TOTAL,
                service,
                timeRange,
                "failed"
        );

        double insertFailRate =
                calculateRate(
                        insertFail,
                        insertTotal
                );


        // =========================
        // Timer
        //
        // seckill_operation_duration
        // operation=mysql.order.insert
        // =========================

        OperationDurationMetrics operation =
                queryOperationDurationInternal(
                        service,
                        timeRange,
                        MYSQL_INSERT_OPERATION
                );


        return new MysqlMetrics(
                service,
                timeRange,

                insertTotal,
                insertSuccess,
                insertFail,
                insertFailRate,

                operation.count(),
                operation.avgDurationMs()
        );
    }


    // =========================================================
    // 6. 查询数据源成功率
    // =========================================================

    /**
     * OrderMetrics.querySuccess(source)
     * OrderMetrics.queryFail(source)
     *
     * 写入的是：
     *
     * seckill_query_total{
     *     source="xxx",
     *     result="success|failed"
     * }
     */
    @Tool(description = """
            查询秒杀系统不同数据源的查询成功率。

            数据来自：
            seckill_query_total

            Counter包含：
            - source
            - result

            Tool会自动按照source分类返回：

            - 查询总数
            - 查询成功数
            - 查询失败数
            - 查询失败率

            用于判断Redis、MySQL或其他数据源查询是否出现异常。

            service示例：smartmall
            timeRange示例：5m
            """)
    public QueryMetrics queryDataSourceMetrics(
            String service,
            String timeRange) {

        validate(service, timeRange);

        String promql = """
                sum by (source, result) (
                    increase(
                        %s{
                            application="%s"
                        }[%s]
                    )
                )
                """.formatted(
                QUERY_TOTAL,
                service,
                timeRange
        );

        List<PrometheusSample> samples =
                queryVector(promql);

        Map<String, MutableQueryStats> temp =
                new LinkedHashMap<>();


        for (PrometheusSample sample : samples) {

            String source =
                    sample.labels().get("source");

            String result =
                    sample.labels().get("result");

            if (source == null || result == null) {
                continue;
            }

            MutableQueryStats stats =
                    temp.computeIfAbsent(
                            source,
                            ignored -> new MutableQueryStats()
                    );

            if ("success".equals(result)) {

                stats.success += sample.value();

            } else if ("failed".equals(result)) {

                stats.failed += sample.value();
            }
        }


        Map<String, QuerySourceMetrics> sourceMetrics =
                new LinkedHashMap<>();


        for (Map.Entry<String, MutableQueryStats> entry
                : temp.entrySet()) {

            MutableQueryStats stats =
                    entry.getValue();

            double total =
                    stats.success + stats.failed;

            sourceMetrics.put(
                    entry.getKey(),
                    new QuerySourceMetrics(
                            total,
                            stats.success,
                            stats.failed,
                            calculateRate(
                                    stats.failed,
                                    total
                            )
                    )
            );
        }


        return new QueryMetrics(
                service,
                timeRange,
                sourceMetrics
        );
    }


    // =========================================================
    // 7. 通用操作耗时
    // =========================================================

    @Tool(description = """
            查询秒杀系统某一个具体操作最近一段时间的平均执行耗时。

            数据来自：
            seckill_operation_duration

            该Timer通过operation标签区分具体操作。

            operation示例：
            - redis.order.query
            - mysql.order.insert
            - mq.order.cancel.send
            - mq.stock.restock.send

            返回：
            - 操作执行次数
            - 平均执行耗时，单位毫秒

            service示例：smartmall
            timeRange示例：5m
            """)
    public OperationDurationMetrics queryOperationDuration(
            String service,
            String timeRange,
            String operation) {

        validate(service, timeRange);

        if (operation == null
                || operation.isBlank()) {

            throw new IllegalArgumentException(
                    "operation不能为空"
            );
        }

        return queryOperationDurationInternal(
                service,
                timeRange,
                operation
        );
    }


    // =========================================================
    // Timer 查询
    // =========================================================

    private OperationDurationMetrics queryOperationDurationInternal(
            String service,
            String timeRange,
            String operation) {

        String escapedOperation =
                escapeLabelValue(operation);


        /*
         * Micrometer Timer:
         *
         * seckill_operation_duration
         *
         * Prometheus中：
         *
         * seckill_operation_duration_seconds_count
         * seckill_operation_duration_seconds_sum
         */

        double count = queryDouble("""
                sum(
                    increase(
                        seckill_operation_duration_seconds_count{
                            application="%s",
                            operation="%s"
                        }[%s]
                    )
                )
                """.formatted(
                service,
                escapedOperation,
                timeRange
        ));


        double totalSeconds = queryDouble("""
                sum(
                    increase(
                        seckill_operation_duration_seconds_sum{
                            application="%s",
                            operation="%s"
                        }[%s]
                    )
                )
                """.formatted(
                service,
                escapedOperation,
                timeRange
        ));


        double avgDurationMs =
                count <= 0
                        ? 0D
                        : totalSeconds * 1000D / count;


        return new OperationDurationMetrics(
                service,
                timeRange,
                operation,
                count,
                avgDurationMs
        );
    }


    // =========================================================
    // Counter查询
    // =========================================================

    /**
     * 查询某个Counter最近一段时间的总增长量。
     */
    private double increase(
            String metric,
            String service,
            String timeRange) {

        String promql = """
                sum(
                    increase(
                        %s{
                            application="%s"
                        }[%s]
                    )
                )
                """.formatted(
                metric,
                service,
                timeRange
        );

        return queryDouble(promql);
    }


    /**
     * 根据result标签查询。
     *
     * 例如：
     *
     * seckill_mysql_insert_total{
     *     result="failed"
     * }
     */
    private double increaseByResult(
            String metric,
            String service,
            String timeRange,
            String result) {

        String promql = """
                sum(
                    increase(
                        %s{
                            application="%s",
                            result="%s"
                        }[%s]
                    )
                )
                """.formatted(
                metric,
                service,
                result,
                timeRange
        );

        return queryDouble(promql);
    }


    // =========================================================
    // Group By Label
    // =========================================================

    /**
     * 例如：
     *
     * sum by(result) (
     *     increase(
     *         seckill_business_total{
     *             application="smartmall"
     *         }[5m]
     *     )
     * )
     */
    private Map<String, Double> queryIncreaseGroupByLabel(
            String metric,
            String service,
            String timeRange,
            String label) {

        String promql = """
                sum by (%s) (
                    increase(
                        %s{
                            application="%s"
                        }[%s]
                    )
                )
                """.formatted(
                label,
                metric,
                service,
                timeRange
        );


        List<PrometheusSample> samples =
                queryVector(promql);


        Map<String, Double> result =
                new LinkedHashMap<>();


        for (PrometheusSample sample : samples) {

            String labelValue =
                    sample.labels().get(label);

            if (labelValue == null) {
                continue;
            }

            result.put(
                    labelValue,
                    sample.value()
            );
        }


        return result;
    }


    // =========================================================
    // 失败率
    // =========================================================

    private double calculateRate(
            double fail,
            double total) {

        if (total <= 0) {
            return 0D;
        }

        return fail / total;
    }


    // =========================================================
    // Prometheus API
    // =========================================================

    private double queryDouble(String promql) {

        List<PrometheusSample> result =
                queryVector(promql);

        if (result.isEmpty()) {
            return 0D;
        }

        return result.get(0).value();
    }


    /**
     * 通用Prometheus Vector解析。
     */
    private List<PrometheusSample> queryVector(
            String promql) {

        try {

            String response = prometheusClient
                    .get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/api/v1/query")
                            .queryParam(
                                    "query",
                                    "{query}"
                            )
                            .build(
                                    promql
                            )
                    )
                    .retrieve()
                    .body(String.class);


            if (response == null
                    || response.isBlank()) {

                return List.of();
            }


            JsonNode root =
                    objectMapper.readTree(response);


            if (!"success".equals(
                    root.path("status").asText())) {

                return List.of();
            }


            JsonNode resultNode =
                    root.path("data")
                            .path("result");


            if (!resultNode.isArray()
                    || resultNode.isEmpty()) {

                return List.of();
            }


            List<PrometheusSample> samples =
                    new ArrayList<>();


            for (JsonNode node : resultNode) {

                JsonNode valueNode =
                        node.path("value");


                if (!valueNode.isArray()
                        || valueNode.size() < 2) {

                    continue;
                }


                String valueString =
                        valueNode.get(1).asText();


                if ("NaN".equalsIgnoreCase(valueString)
                        || "Inf".equalsIgnoreCase(valueString)
                        || "+Inf".equalsIgnoreCase(valueString)
                        || "-Inf".equalsIgnoreCase(valueString)) {

                    continue;
                }


                double value =
                        Double.parseDouble(valueString);


                Map<String, String> labels =
                        new LinkedHashMap<>();


                JsonNode metricNode =
                        node.path("metric");


                metricNode.fields()
                        .forEachRemaining(
                                entry ->
                                        labels.put(
                                                entry.getKey(),
                                                entry.getValue()
                                                        .asText()
                                        )
                        );


                samples.add(
                        new PrometheusSample(
                                labels,
                                value
                        )
                );
            }


            return samples;


        } catch (Exception e) {

            System.err.println(
                    "[Prometheus查询异常] PromQL="
                            + promql
                            + " error="
                            + e.getMessage()
            );

            return List.of();
        }
    }


    // =========================================================
    // 参数校验
    // =========================================================

    private void validate(
            String service,
            String timeRange) {

        if (service == null
                || !SERVICE_PATTERN
                .matcher(service)
                .matches()) {

            throw new IllegalArgumentException(
                    "service格式错误"
            );
        }


        if (timeRange == null
                || !TIME_RANGE_PATTERN
                .matcher(timeRange)
                .matches()) {

            throw new IllegalArgumentException(
                    "timeRange格式错误，例如：1m、5m、10m、1h"
            );
        }
    }


    /**
     * Prometheus Label转义。
     */
    private String escapeLabelValue(
            String value) {

        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n");
    }


    // =========================================================
    // DTO
    // =========================================================


    /**
     * 秒杀业务结果。
     *
     * resultCounts例如：
     *
     * {
     *   "success": 100,
     *   "stock_insufficient": 20
     * }
     */
    public record BusinessMetrics(

            String service,

            String timeRange,

            double total,

            Map<String, Double> resultCounts

    ) {
    }


    public record RedisMetrics(

            String service,

            String timeRange,

            double stockTotal,

            double stockSuccess,

            double stockFail,

            double stockFailRate,

            double orderSaveTotal,

            double orderSaveSuccess,

            double orderSaveFail,

            double orderSaveFailRate

    ) {
    }


    public record MqProducerMetrics(

            String service,

            String timeRange,

            double sendTotal,

            double sendSuccess,

            double sendFail,

            double sendFailRate

    ) {
    }


    public record MqConsumerMetrics(

            String service,

            String timeRange,

            double consumeTotal,

            double consumeSuccess,

            double consumeFail,

            double consumeFailRate

    ) {
    }


    public record MysqlMetrics(

            String service,

            String timeRange,

            double insertTotal,

            double insertSuccess,

            double insertFail,

            double insertFailRate,

            double operationCount,

            double avgInsertDurationMs

    ) {
    }


    public record QueryMetrics(

            String service,

            String timeRange,

            Map<String, QuerySourceMetrics> sources

    ) {
    }


    public record QuerySourceMetrics(

            double total,

            double success,

            double failed,

            double failRate

    ) {
    }


    public record OperationDurationMetrics(

            String service,

            String timeRange,

            String operation,

            double count,

            double avgDurationMs

    ) {
    }


    /**
     * Prometheus内部解析结果。
     */
    private record PrometheusSample(

            Map<String, String> labels,

            double value

    ) {
    }


    /**
     * queryDataSourceMetrics内部临时统计对象。
     */
    private static class MutableQueryStats {

        private double success;

        private double failed;
    }
}