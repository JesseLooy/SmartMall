package org.agent.ai_service.mcp.info;


import lombok.AllArgsConstructor;
import lombok.Data;


@Data
@AllArgsConstructor
public class NacosConfigInfo {


    /**
     * DataId
     */
    private String dataId;


    /**
     * 配置内容
     */
    private String content;

}