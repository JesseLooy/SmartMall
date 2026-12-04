package org.agent.diagnosis.impl;


import lombok.RequiredArgsConstructor;
import org.agent.diagnosis.entity.DiagnosisResult;
import org.agent.diagnosis.entity.DiagnosisTestCase;
import org.agent.diagnosis.impl.FaultDataGenerator;
import org.agent.diagnosis.service.DiagnosisService;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;


import java.util.*;


@Component
@RequiredArgsConstructor
public class DiagnosisEvaluator {


    private final FaultDataGenerator generator;


    private final DiagnosisService diagnosisService;


    private final StringRedisTemplate redisTemplate;



    public void run(){


        System.out.println(
                """
                
                ============================
                AI Diagnosis Benchmark Start
                ============================
                """
        );



        /*
         * 生成测试数据
         *
         * 每种异常2条
         */
        List<DiagnosisTestCase> cases =
                generator.generateAll();



        System.out.println(
                "测试数量:"
                        +
                        cases.size()
        );



        int total = cases.size();


        int successCount = 0;



        /*
         * 总错误统计
         */
        Map<String,Integer> totalError =
                new HashMap<>();


        Map<String,Integer> successError =
                new HashMap<>();



        /*
         * 失败案例保存
         */
        List<String> failedCases =
                new ArrayList<>();



        for(DiagnosisTestCase test : cases){



            String orderId =
                    test.getOrderId();



            String expected =
                    test.getExpectedCode();



            totalError.merge(
                    expected,
                    1,
                    Integer::sum
            );



            System.out.println(
                    """

                    ----------------------------
                    开始诊断订单:
                    %s
                    ----------------------------

                    """
                            .formatted(orderId)
            );



            /*
             * 查询AI Agent
             */
            DiagnosisResult result =
                    diagnosisService.diagnosis(
                            """
                            请帮我分析订单问题。
                            我的订单号:
                            """
                                    +
                                    orderId
                    );



            String actual =
                    result.getErrorCode();



            boolean pass =
                    expected.equals(actual);



            if(pass){

                successCount++;


                successError.merge(
                        expected,
                        1,
                        Integer::sum
                );
            }
            else {


                failedCases.add(
                        orderId
                );
            }



            /*
             * 输出Redis链路
             */
            printTrace(orderId);



            /*
             * 输出AI结果
             */
            System.out.println(
                    """
                    
                    AI诊断结果:
                    错误码:
                    %s
                    
                    原因:
                    %s
                    
                    预期:
                    %s
                    
                    实际:
                    %s
                    
                    判断:
                    %s
                    
                    """
                            .formatted(
                                    actual,
                                    result.getReason(),
                                    expected,
                                    actual,
                                    pass ? "PASS":"FAIL"
                            )
            );

        }




        printSummary(
                total,
                successCount,
                totalError,
                successError,
                failedCases
        );

    }





    /**
     * 输出订单完整链路
     */
    private void printTrace(
            String orderId
    ){


        System.out.println(
                """
                
                ===== Trace Information =====
                OrderId:
                %s
                
                """
                        .formatted(orderId)
        );



        Map<Object,Object> trace =
                redisTemplate.opsForHash()
                        .entries(
                                "trace:order:"
                                        +
                                        orderId
                        );



        if(trace.isEmpty()){


            System.out.println(
                    "没有找到链路信息"
            );

            return;
        }



        trace.forEach(
                (key,value)->{

                    System.out.println(
                            key
                                    +
                                    " : "
                                    +
                                    value
                    );
                }
        );


        System.out.println(
                "=============================="
        );

    }





    /**
     * 输出评测结果
     */
    private void printSummary(
            int total,
            int successCount,
            Map<String,Integer> totalError,
            Map<String,Integer> successError,
            List<String> failedCases
    ){


        System.out.println(
                """

                ============================
                AI Diagnosis Benchmark Result
                ============================

                """
        );


        System.out.println(
                "测试总数:"
                        +
                        total
        );


        System.out.println(
                "正确数量:"
                        +
                        successCount
        );


        System.out.println(
                "错误数量:"
                        +
                        (total-successCount)
        );



        System.out.println(
                "Root Cause Accuracy:"
                        +
                        successCount*100.0/total
                        +
                        "%"
        );



        System.out.println(
                """

                -------- 分类准确率 --------

                """
        );



        totalError.forEach(
                (error,count)->{


                    int success =
                            successError.getOrDefault(
                                    error,
                                    0
                            );


                    System.out.println(
                            error
                                    +
                                    " : "
                                    +
                                    success
                                    +
                                    "/"
                                    +
                                    count
                                    +
                                    " = "
                                    +
                                    success*100.0/count
                                    +
                                    "%"
                    );

                }
        );



        if(!failedCases.isEmpty()){


            System.out.println(
                    """

                    --------失败案例--------

                    """
            );


            failedCases.forEach(
                    id ->
                            System.out.println(
                                    "订单:"
                                            +
                                            id
                            )
            );
        }



        System.out.println(
                """

                ============================
                Benchmark Finished
                ============================

                """
        );
    }

}