package dev.evidence.ai;

import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;

import java.util.Map;

@RestControllerAdvice(basePackageClasses = ApiController.class)
public class ErrorAdvice {
    @ExceptionHandler(ApiException.class)
    ResponseEntity<?> api(ApiException e) {
        return ResponseEntity.status(e.status).body(Map.of("code", e.code, "message", e.getMessage()));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class, IllegalArgumentException.class})
    ResponseEntity<?> invalid(Exception e) {
        return ResponseEntity.badRequest().body(Map.of("code", "INVALID_INPUT", "message", "请求参数或 JSON 格式不正确"));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<?> unknown(Exception e) {
        org.slf4j.LoggerFactory.getLogger(getClass()).error("request failed: {}", e.getClass().getSimpleName());
        return ResponseEntity.internalServerError().body(Map.of("code", "INTERNAL_ERROR", "message", "请求失败，请查看服务端日志"));
    }
}
