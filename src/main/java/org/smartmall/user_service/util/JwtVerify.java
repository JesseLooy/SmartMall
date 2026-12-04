package org.smartmall.user_service.util;

public interface JwtVerify {
    /**
     * 判断 JWT 是否有效
     */
    boolean validateToken(String token);
}
