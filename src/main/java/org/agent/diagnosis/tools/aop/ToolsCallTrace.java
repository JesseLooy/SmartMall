package org.agent.diagnosis.tools.aop;


import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.*;
import org.springframework.stereotype.Component;


@Aspect
@Component
@Slf4j
public class ToolsCallTrace {


    @Around("execution(* org.agent.diagnosis.tools..*(..))")
    public Object traceToolCall(ProceedingJoinPoint joinPoint) throws Throwable {
        // 获取类名
        String className = joinPoint.getTarget().getClass().getSimpleName();

        // 方法名
        String methodName = joinPoint.getSignature().getName();

        long start = System.currentTimeMillis();

        log.info("Tool开始调用 class={}, method={}", className, methodName);
        try {
            Object result = joinPoint.proceed();
            long cost = System.currentTimeMillis() - start;
            log.info("Tool调用成功 class={}, cost={}ms", className, cost);
            return result;
        } catch (Exception e) {
            //log.error("Tool调用失败 class={}", className, e);
            throw e;
        }
    }


}