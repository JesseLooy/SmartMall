package org.agent.diagnosis.tools;

import lombok.RequiredArgsConstructor;
import org.agent.diagnosis.DTO.ServiceMetricsDTO;
import org.agent.diagnosis.service.MetricsService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;


@Component
@RequiredArgsConstructor
public class MetricsTools {

    private final MetricsService metricsService;


    @Tool(description = """
            查询微服务最近一段时间的运行指标。

            该工具用于故障诊断的第一阶段，
            判断某个服务当前是否存在整体异常。

            返回信息包括：

            HTTP QPS
            HTTP 5xx错误率
            P95/P99延迟
            CPU使用率

            数据库连接池：
            active
            max
            pending

            订单链路业务指标：
            MQ发送失败率
            MQ消费失败率
            MySQL订单落库失败率

            如果发现某项指标异常，
            再进一步查询 Trace 或日志，
            不要仅根据 Metrics 直接确定最终根因。
            """)
    public ServiceMetricsDTO queryServiceMetrics(
            @ToolParam(
                    description =
                            "查询时间范围，仅支持1m、5m、10m、30m、1h"
            )
            String timeRange
    ) {

        return metricsService
                .queryServiceMetrics(
                        "smartmall",
                        timeRange
                );
    }
}