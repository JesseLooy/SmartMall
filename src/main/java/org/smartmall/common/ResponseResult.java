package org.smartmall.common;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class ResponseResult<T> {

    private Integer code;
    private String message;
    private T data;

    public static <T> ResponseResult<T> success(T data) {
        return new ResponseResult<>(200, "success", data);
    }
    public static <T> ResponseResult<T> returnForEntity(T data) {
        return new ResponseResult<>(200, "entity", data);
    }

    public static <T> ResponseResult<T> fail(String message) {
        return new ResponseResult<>(400, message, null);
    }
}