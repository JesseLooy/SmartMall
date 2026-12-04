package dev.evidence.ai;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.context.annotation.*;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.http.client.JdkClientHttpRequestFactory;

@Configuration
public class HttpConfiguration {
    @Bean
    RestClientCustomizer modelHttpTimeouts(AppProperties cfg) {
        return builder -> {
            var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
            factory.setReadTimeout(Duration.ofMillis(cfg.llmTimeoutMs()));
            builder.requestFactory(factory);
        };
    }
}
