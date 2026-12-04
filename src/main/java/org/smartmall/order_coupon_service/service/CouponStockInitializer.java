package org.smartmall.order_coupon_service.service;

import lombok.RequiredArgsConstructor;
import org.smartmall.order_coupon_service.mapper.CouponMapper;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class CouponStockInitializer implements ApplicationRunner {
    private static final RedisScript<Long> WARM_STOCK =
            RedisScript.of(new ClassPathResource("lua/warm_coupon.lua"), Long.class);
    private final CouponMapper couponMapper;
    private final StringRedisTemplate redisTemplate;

    @Override
    public void run(ApplicationArguments args) {
        for (var coupon : couponMapper.selectCouponList()) {
            redisTemplate.execute(WARM_STOCK, List.of("coupon:" + coupon.getCouponId()),
                    String.valueOf(coupon.getRemainStock()), String.valueOf(coupon.getLimitPerUser()));
        }
    }
}
