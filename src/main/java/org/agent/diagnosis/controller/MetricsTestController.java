package org.agent.diagnosis.controller;

import lombok.RequiredArgsConstructor;
import org.agent.diagnosis.DTO.ServiceMetricsDTO;
import org.agent.diagnosis.service.MetricsService;
import org.agent.diagnosis.service.PrometheusClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/test")
public class MetricsTestController {

    private final MetricsService metricsService;
    private final PrometheusClient prometheusClient;

    @GetMapping("/metrics")
    public ServiceMetricsDTO metrics(String m) {

        return metricsService
                .queryServiceMetrics(
                        m,
                        "5m"
                );
    }

    @GetMapping("/2")
    public double queryCpu(String service) {

        String promql = """
            max(
                system_cpu_usage{
                    job="%s"
                }
            )
            """.formatted(service);

        return prometheusClient.query(promql);
    }
}