package org.smartmall.seckill_service.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class SeckillActivity {

    private String activityId;

    private String activityName;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private Integer status;

    private LocalDateTime createTime;
}