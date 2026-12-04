package org.smartmall.seckill_service.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;


/**
 * 故障注入器。
 *
 * 配置示例：
 *
 * fault:
 *   type: REDIS_STOCK_ERROR
 *
 * NONE 表示关闭故障注入。
 *
 * 注意：
 * inject(...) 可以出现在多个业务位置，
 * 只有当前注入点名称与 fault.type 相等时才真正执行故障。
 */
@Component
public class FaultInjector {

    @Value("${fault.type:NONE}")
    private String faultType;


    public void inject(
            String injectionPoint
    ) {

        if (injectionPoint == null
                || injectionPoint.isBlank()) {

            return;
        }


        if (faultType == null
                || "NONE".equalsIgnoreCase(faultType)) {

            return;
        }


        /*
         * 非当前配置的故障点直接跳过。
         *
         * 这样 SecKillService 可以在每个组件调用前都放 inject()，
         * 而不会出现 MQ_SEND_ERROR 在 Redis 阶段就提前被抛出的情况。
         */
        if (!faultType.equalsIgnoreCase(
                injectionPoint
        )) {

            return;
        }


        System.out.println(
                "开始注入故障: "
                        + faultType
        );


        switch (
                faultType.toUpperCase()
        ) {
            case "MQ_CONSUME_ERROR" ->
                    throw new RuntimeException(
                            "MQ consumer failure"
                    );

            case "REDIS_QUERY_ERROR" ->
                    throw new RuntimeException(
                            "Redis order query failure"
                    );

            case "REDIS_LOCK_ERROR" ->
                    throw new RuntimeException(
                            "Redis distributed lock failure"
                    );

            case "MYSQL_INSERT_ERROR" ->
                    throw new RuntimeException(
                            "MySQL order insert failure"
                    );

            case "REDIS_DELETE_ERROR" ->
                    throw new RuntimeException(
                            "Redis order delete failure"
                    );

            case "MQ_CANCEL_RESEND_ERROR" ->
                    throw new RuntimeException(
                            "MQ cancel resend failure"
                    );

            case "MQ_RESTOCK_SEND_ERROR" ->
                    throw new RuntimeException(
                            "MQ restock send failure"
                    );

            case "REDIS_QUERY_SLOW" -> {
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException(e);
                }
            }
            case "REDIS_STOCK_ERROR" ->

                    throw new RuntimeException(
                            "Redis stock deduction failure"
                    );


            case "REDIS_SAVE_ERROR" ->

                    throw new RuntimeException(
                            "Redis order save failure"
                    );


            case "MQ_SEND_ERROR" ->

                    throw new RuntimeException(
                            "RocketMQ send failure"
                    );


            /*
             * SecKillService 中使用：
             * 查询秒杀商品信息时模拟 MySQL 查询异常。
             */
            case "MYSQL_QUERY_ERROR" ->

                    throw new RuntimeException(
                            "MySQL query failure"
                    );

            default ->

                    throw new IllegalArgumentException(
                            "Unknown fault type: "
                                    + faultType
                    );
        }
    }
}
