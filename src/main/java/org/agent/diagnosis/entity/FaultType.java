package org.agent.diagnosis.entity;

import lombok.Getter;

public enum FaultType {


    REDIS_ERROR(
            "REDIS_001",
            "Redis异常"
    ),

    REDIS_TIMEOUT(
            "REDIS_002",
            "Redis超时"
    ),

    REDIS_STOCK_EMPTY(
            "REDIS_003",
            "库存不足"
    ),


    MQ_SEND_ERROR(
            "MQ_001",
            "MQ发送失败"
    ),

    MQ_CONSUME_ERROR(
            "MQ_002",
            "MQ消费失败"
    ),

    MQ_DUPLICATE(
            "MQ_003",
            "MQ重复消费"
    ),


    MYSQL_ERROR(
            "MYSQL_001",
            "MySQL异常"
    ),

    MYSQL_TIMEOUT(
            "MYSQL_002",
            "MySQL执行超时"
    ),

    TRACE_NOT_FOUND(
            "TRACE_001",
            "链路不存在"
    );


    @Getter
    private final String code;

    private final String message;


    FaultType(
            String code,
            String message
    ){
        this.code = code;
        this.message = message;
    }


}