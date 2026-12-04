package org.agent.diagnosis.entity;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResultCode {

    // Redis
    REDIS_ERROR("REDIS_001", "Redis异常"),
    REDIS_TIMEOUT("REDIS_002", "Redis超时"),
    REDIS_STOCK_EMPTY("REDIS_003", "库存不足"),


    // MQ
    MQ_SEND_ERROR("MQ_001", "MQ发送失败"),
    MQ_CONSUME_ERROR("MQ_002", "MQ消费失败"),
    MQ_DUPLICATE("MQ_003", "MQ重复消费"),


    // MySQL
    MYSQL_ERROR("MYSQL_001", "MySQL异常"),
    MYSQL_TIMEOUT("MYSQL_002", "MySQL执行超时"),
    MYSQL_DUPLICATE("MYSQL_003", "MySQL主键重复"),


    // Trace
    TRACE_NOT_FOUND("TRACE_001", "未找到链路信息");


    private final String code;

    private final String message;

    public static ResultCode valueOfCode(String code){

        for(ResultCode result : values()){

            if(result.code.equals(code)){
                return result;
            }
        }

        return null;
    }
}