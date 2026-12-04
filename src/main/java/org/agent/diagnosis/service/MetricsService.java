package org.agent.diagnosis.service;

import lombok.RequiredArgsConstructor;
import org.agent.diagnosis.DTO.ServiceMetricsDTO;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class MetricsService {

    private final PrometheusClient prometheusClient;


    public ServiceMetricsDTO queryServiceMetrics(
            String service,
            String timeRange
    ) {

        /*
         * 防止 LLM 随便生成 PromQL 时间表达式
         */
        timeRange = normalizeTimeRange(
                timeRange
        );


        double qps =
                queryQps(
                        service,
                        timeRange
                );


        double errorRate =
                queryHttpErrorRate(
                        service,
                        timeRange
                );


        double p95 =
                queryHttpPercentile(
                        service,
                        timeRange,
                        0.95
                );


        double p99 =
                queryHttpPercentile(
                        service,
                        timeRange,
                        0.99
                );


        double cpu =
                queryCpu(
                        service
                );


        double dbActive =
                queryGauge(
                        service,
                        "hikaricp_connections_active"
                );


        double dbMax =
                queryGauge(
                        service,
                        "hikaricp_connections_max"
                );


        double dbPending =
                queryGauge(
                        service,
                        "hikaricp_connections_pending"
                );


        double mqSendFailRate =
                queryBusinessFailRate(
                        service,
                        "order_mq_send_total",
                        timeRange
                );


        double mqConsumeFailRate =
                queryBusinessFailRate(
                        service,
                        "order_mq_consume_total",
                        timeRange
                );


        double mysqlInsertFailRate =
                queryBusinessFailRate(
                        service,
                        "order_mysql_insert_total",
                        timeRange
                );


        return ServiceMetricsDTO.builder()

                .service(service)

                .timeRange(timeRange)

                .qps(qps)

                /*
                 * 转换成百分比
                 */
                .errorRate(
                        errorRate * 100
                )

                .p95Ms(
                        p95 * 1000
                )

                .p99Ms(
                        p99 * 1000
                )

                .cpuUsage(
                        cpu * 100
                )

                .dbActive(dbActive)

                .dbMax(dbMax)

                .dbPending(dbPending)

                .mqSendFailRate(
                        mqSendFailRate * 100
                )

                .mqConsumeFailRate(
                        mqConsumeFailRate * 100
                )

                .mysqlInsertFailRate(
                        mysqlInsertFailRate * 100
                )

                .build();
    }


    /**
     * HTTP QPS
     */
    private double queryQps(
            String service,
            String range
    ) {

        String promql =
                """
                sum(
                    rate(
                        http_server_requests_seconds_count{
                            application="%s"
                        }[%s]
                    )
                )
                """
                .formatted(
                        service,
                        range
                );


        return prometheusClient.query(
                promql
        );
    }


    /**
     * HTTP 5xx错误率
     */
    private double queryHttpErrorRate(
            String service,
            String range
    ) {

        String promql =
                """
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
                (
                    sum(
                        rate(
                            http_server_requests_seconds_count{
                                application="%s"
                            }[%s]
                        )
                    )
                )
                """
                .formatted(
                        service,
                        range,
                        service,
                        range
                );


        return prometheusClient.query(
                promql
        );
    }


    /**
     * HTTP P95 / P99
     */
    private double queryHttpPercentile(
            String service,
            String range,
            double percentile
    ) {

        String promql =
                """
                histogram_quantile(
                    %s,
                    sum by (le) (
                        rate(
                            http_server_requests_seconds_bucket{
                                application="%s"
                            }[%s]
                        )
                    )
                )
                """
                .formatted(
                        percentile,
                        service,
                        range
                );


        return prometheusClient.query(
                promql
        );
    }


    /**
     * CPU
     */
    private double queryCpu(
            String service
    ) {

        String promql =
                """
                max(
                    process_cpu_usage{
                        application="%s"
                    }
                )
                """
                .formatted(service);


        return prometheusClient.query(
                promql
        );
    }


    /**
     * Gauge类型指标
     */
    private double queryGauge(
            String service,
            String metric
    ) {

        String promql =
                """
                max(
                    %s{
                        application="%s"
                    }
                )
                """
                .formatted(
                        metric,
                        service
                );


        return prometheusClient.query(
                promql
        );
    }


    /**
     * 业务失败率
     *
     * failed / total
     */
    private double queryBusinessFailRate(
            String service,
            String metric,
            String range
    ) {

        String promql =
                """
                (
                    sum(
                        rate(
                            %s{
                                application="%s",
                                result="failed"
                            }[%s]
                        )
                    )
                )
                /
                (
                    sum(
                        rate(
                            %s{
                                application="%s"
                            }[%s]
                        )
                    )
                )
                """
                .formatted(
                        metric,
                        service,
                        range,

                        metric,
                        service,
                        range
                );


        return prometheusClient.query(
                promql
        );
    }


    /**
     * 防止 AI 传入任意PromQL语法
     */
    private String normalizeTimeRange(
            String timeRange
    ) {

        if (timeRange == null) {

            return "5m";
        }


        return switch (timeRange) {

            case "1m",
                 "5m",
                 "10m",
                 "30m",
                 "1h"

                    -> timeRange;

            default -> "5m";
        };
    }
}