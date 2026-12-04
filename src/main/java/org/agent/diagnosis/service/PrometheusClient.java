package org.agent.diagnosis.service;

import org.springframework.beans.factory.annotation.Value;

import lombok.Data;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

@Component
public class PrometheusClient {

    private final RestClient restClient;

    public PrometheusClient(RestClient.Builder builder,
            @Value("${prometheus.url}") String prometheusUrl) {

        this.restClient = builder
                .baseUrl(prometheusUrl)
                .build();
    }


    public double query(String promql) {

        PrometheusResponse response =
                restClient.get()

                        /*
                         * 关键：
                         *
                         * 不要直接把 promql 塞进 queryParam。
                         *
                         * 先把 query 当成 URI 模板变量，
                         * 再把 promql 作为变量值传进去。
                         *
                         * 这样 PromQL 自己的 {} 就不会
                         * 被 Spring 当成 URI 模板。
                         */
                        .uri(
                                uriBuilder ->
                                        uriBuilder
                                                .path("/api/v1/query")
                                                .queryParam(
                                                        "query",
                                                        "{query}"
                                                )
                                                .build(promql)
                        )

                        .retrieve()

                        .body(
                                PrometheusResponse.class
                        );


        if (response == null
                || response.getData() == null
                || response.getData().getResult() == null
                || response.getData().getResult().isEmpty()) {

            return 0D;
        }


        List<Object> value =
                response.getData()
                        .getResult()
                        .get(0)
                        .getValue();


        if (value == null
                || value.size() < 2) {

            return 0D;
        }


        return Double.parseDouble(
                value.get(1).toString()
        );
    }


    @Data
    public static class PrometheusResponse {

        private String status;

        private DataResult data;
    }


    @Data
    public static class DataResult {

        private String resultType;

        private List<Result> result;
    }


    @Data
    public static class Result {

        private Map<String, String> metric;

        /*
         * Prometheus格式：
         *
         * [
         *   1759657200.123,
         *   "1.23"
         * ]
         */
        private List<Object> value;
    }
}