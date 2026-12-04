package org.smartmall.order_coupon_service.DTO;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderTrace {

    /**
     * 订单ID
     */
    private Long orderId;

    /**
     * 第一次创建这条 Trace 的时间
     */
    private Long createTime;

    /**
     * 最近一次更新时间
     */
    private Long updateTime;

    /**
     * 当前订单经历的所有步骤
     */
    @Builder.Default
    private List<TraceStep> steps =
            new ArrayList<>();


    /**
     * 追加一个链路步骤
     */
    public void addStep(TraceStep step) {

        if (steps == null) {
            steps = new ArrayList<>();
        }

        steps.add(step);

        updateTime =
                System.currentTimeMillis();
    }


    /**
     * 单个执行步骤
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TraceStep {

        /**
         * REDIS / MQ / MYSQL
         */
        private String component;

        /**
         * 具体操作，例如：
         *
         * redis.order.query
         * redis.order.save
         * mq.order.cancel.send
         * mysql.order.insert
         */
        private String operation;

        /**
         * SUCCESS / FAILED
         */
        private String status;

        /**
         * 操作耗时
         */
        private Long costMs;

        /**
         * 具体说明
         *
         * 例如：
         * HIT
         * MISS
         * SEND_OK
         * ORDER_NOT_FOUND
         */
        private String message;

        /**
         * 异常类型
         *
         * 正常情况下为空
         */
        private String errorType;

        /**
         * 发生时间
         */
        private Long timestamp;
    }
}