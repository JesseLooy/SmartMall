package org.agent.diagnosis.impl;


import cn.hutool.core.util.IdUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.agent.diagnosis.entity.DiagnosisTestCase;
import org.agent.diagnosis.entity.FaultType;
import org.smartmall.rpc.dto.TraceRecord;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;


import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;


@Component
@RequiredArgsConstructor
public class FaultDataGenerator {


    private final StringRedisTemplate redisTemplate;

    private final ObjectMapper objectMapper;


    private static final String PREFIX =
            "trace:order:";



    /**
     * 生成全部测试数据
     *
     * 10种异常
     * 每种10条
     */
    public List<DiagnosisTestCase> generateAll(){


        List<DiagnosisTestCase> result =
                new ArrayList<>();


        for(FaultType type : FaultType.values()){

            System.out.println(type);
            // TRACE不存在单独处理
            if(type == FaultType.TRACE_NOT_FOUND){
                continue;
            }

            for(int i = 0; i < 1; i++){


                String orderId =
                        String.valueOf(
                                IdUtil.getSnowflakeNextId()
                        );


                String key =
                        PREFIX + orderId;



                generate(
                        key,
                        type
                );


                // 30分钟过期
                redisTemplate.expire(
                        key,
                        Duration.ofMinutes(30)
                );


                result.add(
                        new DiagnosisTestCase(
                                orderId,
                                type.getCode()
                        )
                );
            }
        }


        return result;
    }





    private void generate(
            String key,
            FaultType type
    ){


        switch(type){


            case REDIS_ERROR ->
                    redisError(key);


            case REDIS_TIMEOUT ->
                    redisTimeout(key);


            case REDIS_STOCK_EMPTY ->
                    redisStockEmpty(key);



            case MQ_SEND_ERROR ->
                    mqSendError(key);


            case MQ_CONSUME_ERROR ->
                    mqConsumeError(key);


            case MQ_DUPLICATE ->
                    mqDuplicate(key);



            case MYSQL_ERROR ->
                    mysqlError(key);


            case MYSQL_TIMEOUT ->
                    mysqlTimeout(key);

            default -> {
            }
        }
    }



    /**
     * Redis连接异常
     */
    private void redisError(String key){


        save(
                key,
                "redis.stock.deduct",

                failed(
                        "redis-service",
                        "RedisConnectionFailureException",
                        "Unable to connect Redis server",

                        Map.of(
                                "host","127.0.0.1",
                                "port",6379,
                                "operation","EVAL",
                                "timeoutMs",3000
                        )
                )
        );
    }





    /**
     * Redis超时
     */
    private void redisTimeout(String key){


        save(
                key,
                "redis.stock.deduct",

                failed(
                        "redis-service",
                        "RedisTimeoutException",
                        "Redis command timeout after 3000ms",

                        Map.of(
                                "command","EVAL",
                                "timeoutMs",3000,
                                "retryCount",3
                        )
                )
        );
    }




    /**
     * 库存不足
     */
    private void redisStockEmpty(String key){


        save(
                key,
                "redis.stock.deduct",

                failed(
                        "redis-service",
                        "StockNotEnoughException",
                        "Seckill stock is empty",

                        Map.of(
                                "productId",10001,
                                "stock",0,
                                "requestQuantity",1
                        )
                )
        );
    }





    /**
     * MQ发送失败
     */
    private void mqSendError(String key){


        redisSuccess(key);


        save(
                key,
                "mq.send.order.create",

                failed(
                        "seckill-service",
                        "MQClientException",
                        "Failed to send message to RocketMQ broker",

                        Map.of(
                                "topic","seckill-order-topic",
                                "tag","create",
                                "messageId","",
                                "broker","192.168.16.131:10911"
                        )
                )
        );
    }





    /**
     * MQ消费失败
     */
    private void mqConsumeError(String key){


        redisSuccess(key);


        save(
                key,
                "mq.send.order.create",
                success("seckill-service")
        );


        save(
                key,
                "mq.consume.order.create",

                failed(
                        "order-service",
                        "ConsumerException",
                        "RocketMQ consumer process failed",

                        Map.of(
                                "topic","seckill-order-topic",
                                "consumerGroup","order-consumer-group",
                                "retryTimes",3,
                                "msgId","A123456"
                        )
                )
        );
    }





    /**
     * MQ重复消费
     */
    private void mqDuplicate(String key){


        redisSuccess(key);


        save(
                key,
                "mq.send.order.create",
                success("seckill-service")
        );


        save(
                key,
                "mq.consume.order.create",
                success("order-service")
        );


        save(
                key,
                "mysql.order.insert",

                failed(
                        "order-service",
                        "DuplicateKeyException",
                        "Duplicate message caused order insert conflict",

                        Map.of(
                                "topic","seckill-order-topic",
                                "msgId","A123456",
                                "consumeTimes",2,
                                "orderId","2104105125177577472"
                        )
                )
        );
    }





    /**
     * MySQL异常
     */
    private void mysqlError(String key){

        mysqlFailed(
                key,
                "SQLException",
                "Database operation failed",

                Map.of(
                        "database","seckill",
                        "table","orders",
                        "operation","INSERT",
                        "sqlState","08006"
                )
        );
    }





    /**
     * MySQL超时
     */
    private void mysqlTimeout(String key){

        mysqlFailed(
                key,
                "SQLTimeoutException",
                "SQL execution timeout after 3000ms",

                Map.of(
                        "database","seckill",
                        "table","orders",
                        "operation","INSERT",
                        "timeoutMs",3000,
                        "slowQuery",true
                )
        );
    }


    /**
     * MySQL阶段失败公共方法
     */
    private void mysqlFailed(
            String key,
            String errorType,
            String message,
            Map<String,Object> extra
    ){


        redisSuccess(key);


        save(
                key,
                "mq.send.order.create",
                success("seckill-service")
        );


        save(
                key,
                "mq.consume.order.create",
                success("order-service")
        );


        save(
                key,
                "mysql.order.insert",

                failed(
                        "order-service",
                        errorType,
                        message,
                        extra
                )
        );
    }




    /**
     * Redis前置成功
     */
    private void redisSuccess(String key){


        save(
                key,
                "redis.stock.deduct",
                success("seckill-service")
        );


        save(
                key,
                "redis.order.save",
                success("seckill-service")
        );
    }






    private TraceRecord success(
            String service
    ){

        return TraceRecord.builder()
                .stage("normal")
                .status("SUCCESS")
                .service(service)
                .costMs(10L)
                .build();
    }






    private TraceRecord failed(
            String service,
            String errorType,
            String message,
            Map<String,Object> extra
    ){

        return TraceRecord.builder()
                .stage("diagnosis")
                .status("FAILED")
                .service(service)
                .errorType(errorType)
                .errorMessage(message)
                .extra(extra)
                .build();
    }






    private void save(
            String key,
            String field,
            TraceRecord record
    ){


        try {


            redisTemplate.opsForHash()
                    .put(
                            key,
                            field,
                            objectMapper.writeValueAsString(record)
                    );


        }catch(Exception e){

            throw new RuntimeException(e);
        }
    }

}