package org.smartmall.user_service.util;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

public final class PasswordUtil {

    private static final BCryptPasswordEncoder ENCODER =
            new BCryptPasswordEncoder();

    private PasswordUtil() {
    }

    /**
     * 加密密码
     */
    public static String encode(String rawPassword) {
        return ENCODER.encode(rawPassword);
    }

    /**
     * 校验密码
     *
     * @param rawPassword     用户输入的明文密码
     * @param encodedPassword 数据库中的密码
     */
    public static boolean matches(String rawPassword,
                                  String encodedPassword) {

        return ENCODER.matches(rawPassword, encodedPassword);
    }
}