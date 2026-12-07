package org.smartmall;

import cn.hutool.core.lang.Snowflake;
import cn.hutool.core.util.IdUtil;
import dev.evidence.ai.AppProperties;
import dev.evidence.probe.ProbeProperties;
import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = {"org.smartmall", "org.agent.ai_service", "org.agent.diagnosis", "dev.evidence"})
@MapperScan(basePackages = {"org.smartmall", "org.agent.ai_service.mapper"}, annotationClass = Mapper.class)
@EnableConfigurationProperties({AppProperties.class, ProbeProperties.class})
@EnableScheduling
public class SmartMallApplication {
    public static void main(String[] args) {
        SpringApplication.run(SmartMallApplication.class, args);
    }

    @Bean
    ChatClient chatClient(ChatClient.Builder builder) {
        return builder.build();
    }

    @Bean
    Snowflake snowflake() {
        return IdUtil.getSnowflake();
    }
}
