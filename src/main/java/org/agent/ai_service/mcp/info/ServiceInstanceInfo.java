package org.agent.ai_service.mcp.info;


import lombok.Data;


@Data
public class ServiceInstanceInfo {


    /**
     * 服务名
     */
    private String serviceName;


    /**
     * IP
     */
    private String ip;


    /**
     * 端口
     */
    private Integer port;


    /**
     * 是否健康
     */
    private Boolean healthy;


    /**
     * 是否上线
     */
    private Boolean enabled;


    /**
     * 权重
     */
    private Double weight;

}