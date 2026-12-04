package org.smartmall.rpc.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TraceRecord {

    /**
     * 执行阶段
     */
    private String stage;


    /**
     * SUCCESS / FAILED
     */
    private String status;


    /**
     * 执行耗时
     */
    private Long costMs;


    /**
     * 服务名称
     */
    private String service;


    /**
     * 错误类型
     */
    private String errorType;


    /**
     * 错误信息
     */
    private String errorMessage;


    /**
     * 扩展信息
     */
    private Map<String,Object> extra;
}