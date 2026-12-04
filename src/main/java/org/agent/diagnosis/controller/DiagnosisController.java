package org.agent.diagnosis.controller;

import lombok.AllArgsConstructor;
import org.agent.diagnosis.entity.DiagnosisResult;
import org.agent.diagnosis.impl.DiagnosisEvaluator;
import org.agent.diagnosis.service.DiagnosisService;
import org.agent.diagnosis.tools.QueryTools;
import org.agent.diagnosis.tools.SystemMetricsTools;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@AllArgsConstructor
public class DiagnosisController {
    private final DiagnosisService diagnosisService;
    private final DiagnosisEvaluator diagnosisEvaluator;

    private final QueryTools tools;
    @GetMapping("/ai/diagnosis")
    public String diagnosis(String msg){

        DiagnosisResult diagnosis = diagnosisService.diagnosis(msg);
        System.out.println(diagnosis.toString());
        return diagnosis.toString();
    }

    @GetMapping("/ai/show")
    public String show(String orderId){
        /**
         *
         *     Order getOrderByOrderId(String orderId);
         *
         *     String getOrderTraceInf(String orderId);
         *
         *     String getRedisDetail(String orderId);
         *
         *     String getMqDetail(String orderId);
         *
         *     String getMysqlDetail(String orderId);
         */
        System.out.println(tools.getOrderByUserId(orderId));
        System.out.println("----------------------------------------------------------");
        System.out.println(tools.getOrderByUserId(orderId));
        System.out.println("----------------------------------------------------------");
        System.out.println(tools.getRedisDetail(orderId));
        System.out.println("----------------------------------------------------------");
        System.out.println(tools.getMqDetail(orderId));
        System.out.println("----------------------------------------------------------");
        System.out.println(tools.getMysqlDetail(orderId));
        System.out.println("----------------------------------------------------------");
        return "";
    }

    private SystemMetricsTools systemMetricsTools;
    @GetMapping("/ai/show2")
    public String show2(){
        /**
         *
         *     Order getOrderByOrderId(String orderId);
         *
         *     String getOrderTraceInf(String orderId);
         *
         *     String getRedisDetail(String orderId);
         *
         *     String getMqDetail(String orderId);
         *
         *     String getMysqlDetail(String orderId);
         */
        System.out.println(systemMetricsTools.querySystemMetrics());
        System.out.println("----------------------------------------------------------");
        System.out.println(systemMetricsTools.queryHttpMetrics("5m"));
        System.out.println("----------------------------------------------------------");
        System.out.println(systemMetricsTools.queryJvmMetrics("5m"));
        System.out.println("----------------------------------------------------------");
        System.out.println(systemMetricsTools.queryDbPoolMetrics());
        System.out.println("----------------------------------------------------------");
        System.out.println("----------------------------------------------------------");
        return "";
    }
}
