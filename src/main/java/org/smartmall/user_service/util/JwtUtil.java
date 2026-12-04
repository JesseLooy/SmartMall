package org.smartmall.user_service.util;

import org.springframework.stereotype.Service;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;

import javax.crypto.SecretKey;
import java.util.Date;

@Service
public class JwtUtil implements JwtVerify {

    @Value("${jwt.secret}")
    private String secret;

    @Value("${jwt.expiration}")
    private long expiration;

    /**
     * 获取 JWT 签名密钥
     */
    private SecretKey getKey() {

        byte[] keyBytes =
                Decoders.BASE64.decode(secret);

        return Keys.hmacShaKeyFor(keyBytes);
    }

    /**
     * 生成 JWT
     */
    public String generateToken(Long userId,
                                String username) {

        Date now = new Date();

        Date expireTime =
                new Date(now.getTime() + expiration);

        return Jwts.builder()

                // 我建议直接把 userId 放 subject
                .subject(String.valueOf(userId))

                // 其他信息放 claim
                .claim("username", username)

                .issuedAt(now)

                .expiration(expireTime)

                .signWith(getKey())

                .compact();
    }

    /**
     * 解析 JWT
     */
    private Claims parseToken(String token) {

        return Jwts.parser()
                .verifyWith(getKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    /**
     * 判断 JWT 是否有效
     */
    public boolean validateToken(String token) {

        try {
            parseToken(token);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 获取 userId
     */
    public Long getUserId(String token) {

        String userId =
                parseToken(token).getSubject();

        return Long.valueOf(userId);
    }

    /**
     * 获取 username
     */
    public String getUsername(String token) {

        return parseToken(token)
                .get("username", String.class);
    }
}