package org.agent.diagnosis.tools;

import org.springframework.beans.factory.annotation.Value;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.regex.Pattern;

/**
 * 系统 / 服务级 Prometheus 指标查询 Tool。
 *
 * 主要给 AI Diagnosis Agent 使用。
 *
 * 查询范围：
 *
 * 1. CPU / 系统负载
 * 2. HTTP QPS / 错误率 / P95 / P99
 * 3. JVM 内存 / 线程 / GC
 * 4. HikariCP 数据库连接池
 *
 * 注意：
 * Prometheus 中默认使用：
 *
 * application="smartmall"
 *
 * 作为服务筛选条件。
 */
@Component
public class SystemMetricsTools {


    private static final Pattern TIME_RANGE_PATTERN =
            Pattern.compile("^\\d+[smhd]$");

    private static final Pattern SERVICE_PATTERN =
            Pattern.compile("^[a-zA-Z0-9_-]+$");

    private final RestClient prometheusClient;

    private final ObjectMapper objectMapper;


    public SystemMetricsTools(ObjectMapper objectMapper,
            @Value("${prometheus.url}") String prometheusUrl) {

        this.objectMapper = objectMapper;

        this.prometheusClient = RestClient.builder()
                .baseUrl(prometheusUrl)
                .build();
    }


    // =========================================================
    // 1. 系统资源
    // =========================================================

    @Tool(description = """
            查询指定微服务当前系统资源运行状态。

            返回：
            - Java进程CPU使用率
            - 整台机器CPU使用率
            - 系统1分钟平均负载
            - Java进程运行时间

            当需要判断服务是否因为CPU过高、
            机器负载过高或系统资源异常导致故障时调用。
            """)
    public SystemResourceMetrics querySystemMetrics() {

        String service = "smartmall";
        validateService(service);

        double processCpu = queryDouble("""
                avg(
                    process_cpu_usage{
                        application="%s"
                    }
                )
                """.formatted(service));

        double systemCpu = queryDouble("""
                avg(
                    system_cpu_usage{
                        application="%s"
                    }
                )
                """.formatted(service));

        double loadAverage = queryDouble("""
                avg(
                    system_load_average_1m{
                        application="%s"
                    }
                )
                """.formatted(service));

        double uptime = queryDouble("""
                max(
                    process_uptime_seconds{
                        application="%s"
                    }
                )
                """.formatted(service));

        return new SystemResourceMetrics(
                service,
                processCpu,
                systemCpu,
                loadAverage,
                uptime
        );
    }


    // =========================================================
    // 2. HTTP
    // =========================================================

    @Tool(description = """
            查询指定微服务最近一段时间的HTTP运行指标。

            返回：
            - QPS
            - HTTP 5xx错误率
            - P95响应时间
            - P99响应时间

            用于判断：
            - 是否突然出现高流量
            - 是否大量请求失败
            - 服务响应是否明显变慢
            
            timeRange示例：1m、5m、10m、1h
            """)
    public HttpMetrics queryHttpMetrics(
            String timeRange) {

        String service = "smartmall";
        validate(service, timeRange);

        double qps = queryDouble("""
                sum(
                    rate(
                        http_server_requests_seconds_count{
                            application="%s"
                        }[%s]
                    )
                )
                """.formatted(service, timeRange));

        double errorRate = queryDouble("""
                (
                    sum(
                        rate(
                            http_server_requests_seconds_count{
                                application="%s",
                                status=~"5.."
                            }[%s]
                        )
                    )
                )
                /
                clamp_min(
                    sum(
                        rate(
                            http_server_requests_seconds_count{
                                application="%s"
                            }[%s]
                        )
                    ),
                    0.000001
                )
                """.formatted(
                service,
                timeRange,
                service,
                timeRange
        ));

        double p95Ms = queryDouble("""
                histogram_quantile(
                    0.95,
                    sum by (le) (
                        rate(
                            http_server_requests_seconds_bucket{
                                application="%s"
                            }[%s]
                        )
                    )
                ) * 1000
                """.formatted(
                service,
                timeRange
        ));

        double p99Ms = queryDouble("""
                histogram_quantile(
                    0.99,
                    sum by (le) (
                        rate(
                            http_server_requests_seconds_bucket{
                                application="%s"
                            }[%s]
                        )
                    )
                ) * 1000
                """.formatted(
                service,
                timeRange
        ));

        return new HttpMetrics(
                service,
                timeRange,
                qps,
                errorRate,
                p95Ms,
                p99Ms
        );
    }


    // =========================================================
    // 3. JVM
    // =========================================================

    @Tool(description = """
            查询指定微服务JVM运行状态。

            返回：
            - Heap已使用内存
            - Heap最大内存
            - Heap使用率
            - NonHeap已使用内存
            - 当前存活线程数
            - 峰值线程数
            - 最近一段时间GC暂停总时间
            - 最近一段时间GC次数

            用于判断：
            - JVM内存压力
            - OOM风险
            - GC异常
            - 线程数量异常
            
            timeRange示例：5m
            """)
    public JvmMetrics queryJvmMetrics(
            String timeRange) {

        String service = "smartmall";
        validate(service, timeRange);

        // Heap 已使用
        double heapUsedBytes = queryDouble("""
                sum(
                    jvm_memory_used_bytes{
                        application="%s",
                        area="heap"
                    }
                )
                """.formatted(service));

        // Heap Max
        double heapMaxBytes = queryDouble("""
                sum(
                    jvm_memory_max_bytes{
                        application="%s",
                        area="heap"
                    }
                )
                """.formatted(service));

        double heapUsedMb =
                heapUsedBytes / 1024D / 1024D;

        double heapMaxMb =
                heapMaxBytes / 1024D / 1024D;

        double heapUsageRate =
                heapMaxBytes <= 0
                        ? 0D
                        : heapUsedBytes / heapMaxBytes;


        double nonHeapUsedBytes = queryDouble("""
                sum(
                    jvm_memory_used_bytes{
                        application="%s",
                        area="nonheap"
                    }
                )
                """.formatted(service));

        double nonHeapUsedMb =
                nonHeapUsedBytes / 1024D / 1024D;


        double liveThreads = queryDouble("""
                sum(
                    jvm_threads_live_threads{
                        application="%s"
                    }
                )
                """.formatted(service));


        double peakThreads = queryDouble("""
                sum(
                    jvm_threads_peak_threads{
                        application="%s"
                    }
                )
                """.formatted(service));


        double gcPauseSeconds = queryDouble("""
                sum(
                    increase(
                        jvm_gc_pause_seconds_sum{
                            application="%s"
                        }[%s]
                    )
                )
                """.formatted(
                service,
                timeRange
        ));


        double gcCount = queryDouble("""
                sum(
                    increase(
                        jvm_gc_pause_seconds_count{
                            application="%s"
                        }[%s]
                    )
                )
                """.formatted(
                service,
                timeRange
        ));


        return new JvmMetrics(
                service,
                timeRange,
                heapUsedMb,
                heapMaxMb,
                heapUsageRate,
                nonHeapUsedMb,
                liveThreads,
                peakThreads,
                gcPauseSeconds,
                gcCount
        );
    }


    // =========================================================
    // 4. 数据库连接池
    // =========================================================

    @Tool(description = """
            查询指定微服务当前HikariCP数据库连接池状态。

            返回：
            - Active正在使用连接数
            - Idle空闲连接数
            - Max最大连接数
            - Min最小连接数
            - Pending等待连接线程数
            - 连接池利用率

            当数据库操作变慢、MQ消费失败、
            MySQL写入超时或者怀疑数据库连接池耗尽时调用。

            如果Active接近Max并且Pending持续大于0，
            通常说明数据库连接池存在较大压力。

            """)
    public DbPoolMetrics queryDbPoolMetrics() {

        String service = "smartmall";
        validateService(service);

        double active = queryDouble("""
                sum(
                    hikaricp_connections_active{
                        application="%s"
                    }
                )
                """.formatted(service));

        double idle = queryDouble("""
                sum(
                    hikaricp_connections_idle{
                        application="%s"
                    }
                )
                """.formatted(service));

        double max = queryDouble("""
                sum(
                    hikaricp_connections_max{
                        application="%s"
                    }
                )
                """.formatted(service));

        double min = queryDouble("""
                sum(
                    hikaricp_connections_min{
                        application="%s"
                    }
                )
                """.formatted(service));

        double pending = queryDouble("""
                sum(
                    hikaricp_connections_pending{
                        application="%s"
                    }
                )
                """.formatted(service));

        double usageRate =
                max <= 0
                        ? 0D
                        : active / max;

        return new DbPoolMetrics(
                service,
                active,
                idle,
                max,
                min,
                pending,
                usageRate
        );
    }


    // =========================================================
    // Prometheus HTTP API
    // =========================================================
    private double queryDouble(String promql) {

        try {

            String response =
                    prometheusClient
                            .get()

                            .uri(uriBuilder ->
                                    uriBuilder
                                            .path("/api/v1/query")

                                            /*
                                             * 不能直接：
                                             *
                                             * queryParam("query", promql)
                                             *
                                             * 因为 PromQL 中的 {...}
                                             * 会被 Spring 当成 URI Template。
                                             *
                                             * 先放一个真正的URI模板变量，
                                             * 再通过 build(promql) 填进去。
                                             */
                                            .queryParam(
                                                    "query",
                                                    "{query}"
                                            )

                                            .build(
                                                    promql
                                            )
                            )

                            .retrieve()

                            .body(
                                    String.class
                            );


            if (response == null
                    || response.isBlank()) {

                return 0D;
            }


            JsonNode root =
                    objectMapper.readTree(
                            response
                    );


            if (!"success".equals(
                    root.path("status")
                            .asText()
            )) {

                return 0D;
            }


            JsonNode result =
                    root.path("data")
                            .path("result");


            if (!result.isArray()
                    || result.isEmpty()) {

                return 0D;
            }


            JsonNode value =
                    result.get(0)
                            .path("value");


            if (!value.isArray()
                    || value.size() < 2) {

                return 0D;
            }


            String str =
                    value.get(1)
                            .asText();


            if ("NaN".equalsIgnoreCase(str)
                    || "Inf".equalsIgnoreCase(str)
                    || "+Inf".equalsIgnoreCase(str)
                    || "-Inf".equalsIgnoreCase(str)) {

                return 0D;
            }


            return Double.parseDouble(
                    str
            );


        } catch (Exception e) {

            System.err.println(
                    "[Prometheus查询异常] PromQL="
                            + promql
                            + " error="
                            + e.getMessage()
            );


            return 0D;
        }
    }



    // =========================================================
    // 参数校验
    // =========================================================

    private void validate(
            String service,
            String timeRange) {

        validateService(service);

        if (timeRange == null
                || !TIME_RANGE_PATTERN
                .matcher(timeRange)
                .matches()) {

            throw new IllegalArgumentException(
                    "timeRange格式错误，例如：1m、5m、10m、1h"
            );
        }
    }


    private void validateService(String service) {

        if (service == null
                || !SERVICE_PATTERN
                .matcher(service)
                .matches()) {

            throw new IllegalArgumentException(
                    "service格式错误"
            );
        }
    }


    // =========================================================
    // DTO
    // =========================================================

    public record SystemResourceMetrics(

            String service,

            /**
             * 0.50 = 50%
             */
            double processCpuUsage,

            /**
             * 0.80 = 80%
             */
            double systemCpuUsage,

            double systemLoadAverage,

            double processUptimeSeconds

    ) {
    }


    public record HttpMetrics(

            String service,

            String timeRange,

            double qps,

            /**
             * 0.05 = 5%
             */
            double errorRate,

            double p95Ms,

            double p99Ms

    ) {
    }


    public record JvmMetrics(

            String service,

            String timeRange,

            double heapUsedMb,

            double heapMaxMb,

            /**
             * 0.8 = 80%
             */
            double heapUsageRate,

            double nonHeapUsedMb,

            double liveThreads,

            double peakThreads,

            double gcPauseSeconds,

            double gcCount

    ) {
    }


    public record DbPoolMetrics(

            String service,

            double active,

            double idle,

            double max,

            double min,

            double pending,

            /**
             * active / max
             */
            double usageRate

    ) {
    }
}