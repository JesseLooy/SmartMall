package org.agent.ai_service.mcp;
import org.agent.ai_service.mcp.info.NacosConfigInfo;
import org.agent.ai_service.mcp.info.ServiceInstanceInfo;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class NacosDiagnosticTool {

    @Value("${nacos.addr}")
    private String nacosAddr;

    private final RestTemplate restTemplate = new RestTemplate();



    /**
     * 查询Nacos注册实例
     */
    @Tool(description = "查询Nacos注册服务实例，包括IP、端口、健康状态")
    public List<ServiceInstanceInfo> queryNacosService(
            @ToolParam(description = "服务名称，例如 seckill-service")
            String serviceName
    ){
        String url =
                "http://" + nacosAddr + "/nacos/v1/ns/instance/list" +
                        "?serviceName=" + serviceName;
        Map result =
                restTemplate.getForObject(url, Map.class);
        List<ServiceInstanceInfo> list = new ArrayList<>();
        if(result == null){
            return list;
        }

        List<Map<String,Object>> hosts =
                (List<Map<String,Object>>) result.get("hosts");


        for(Map<String,Object> host : hosts){

            ServiceInstanceInfo info =
                    new ServiceInstanceInfo();

            info.setServiceName(serviceName);
            info.setIp(
                    (String) host.get("ip")
            );
            info.setPort(
                    (Integer) host.get("port")
            );
            info.setHealthy(
                    (Boolean) host.get("healthy")
            );
            info.setEnabled(
                    (Boolean) host.get("enabled")
            );
            info.setWeight(
                    Double.valueOf(
                            host.get("weight").toString()
                    )
            );
            list.add(info);
        }
        return list;

    }
    /**
     * 查询Nacos配置
     */
    public NacosConfigInfo queryConfig(
            String dataId
    ){


        String url =
                "http://" + nacosAddr + "/nacos/v1/cs/configs"
                        + "?dataId=" + dataId;



        String content =
                restTemplate.getForObject(
                        url,
                        String.class
                );


        return new NacosConfigInfo(
                dataId,
                content
        );

    }


}
