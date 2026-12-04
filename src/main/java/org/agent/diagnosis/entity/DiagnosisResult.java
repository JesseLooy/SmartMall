package org.agent.diagnosis.entity;

import lombok.Data;
import lombok.ToString;

@Data
@ToString
public class DiagnosisResult {

    /**
     * 故障阶段
     */
    private String stage;


    /**
     * 错误码
     */
    private String errorCode;


    /**
     * 错误描述
     */
    private String message;


    /**
     * 诊断原因
     */
    private String reason;
}