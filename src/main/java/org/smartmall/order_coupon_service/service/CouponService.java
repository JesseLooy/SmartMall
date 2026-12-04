package org.smartmall.order_coupon_service.service;

import cn.hutool.core.lang.Snowflake;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.smartmall.common.ResponseResult;
import org.smartmall.order_coupon_service.entity.Coupon;
import org.smartmall.order_coupon_service.mapper.CouponMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
public class CouponService {

    private final CouponMapper couponMapper;

    private final StringRedisTemplate redisTemplate;

    private final RedissonClient redissonClient;

    private static final DefaultRedisScript<Long> RECEIVE_COUPON_SCRIPT;

    static {
        RECEIVE_COUPON_SCRIPT = new DefaultRedisScript<>();
        RECEIVE_COUPON_SCRIPT.setLocation(
                new ClassPathResource("lua/receiveCoupon.lua")
        );
        RECEIVE_COUPON_SCRIPT.setResultType(Long.class);
    }

    private final Snowflake snowflake;

    public CouponService(CouponMapper couponMapper,
                         StringRedisTemplate redisTemplate, Snowflake snowflake,
                         RedissonClient redissonClient) {
        this.couponMapper = couponMapper;
        this.redisTemplate = redisTemplate;
        this.snowflake = snowflake;
        this.redissonClient =redissonClient;
    }

    public ResponseResult receiveCoupon(Long userId, Long couponId) {
        // 1. 基本参数检查
        if (userId == null || couponId == null) {
            return ResponseResult.fail("参数错误");
        }

        /*
         * 2. 查询优惠券基本信息
         *
         * 这里主要判断：
         * - 优惠券是否存在
         * - status 是否允许领取
         * - 是否处于领取时间范围
         *
         * 库存和用户领取次数不在 MySQL 判断。
         */
        String couponKey = "coupon:" + couponId;
        String receiveKey = "coupon:receive:" + couponId + ":" + userId;

        //      防止缓存击穿 采取的策略函数，
        // 先查询redis 存在就返回，不存在就获取锁
        // 如果锁获取失败(已经被获取) 直接返回redis的查询结果
        // 如果成功就查询数据库并且更新redis 释放锁并返回
        String receive = getUserReceiveNumber(userId, couponId);
        if(receive == null) return ResponseResult.fail("活动太火爆了 请稍后再试");
        // 4. Lua 原子执行
        Long result = redisTemplate.execute(
                RECEIVE_COUPON_SCRIPT,
                List.of(couponKey, receiveKey)
        );

        if (result == null) {
            return ResponseResult.fail("领取优惠券失败");
        }

        // 5. Lua 返回结果
        if (result == 1) {
            return ResponseResult.fail("已达到优惠券领取上限");
        }

        if (result == 2) {
            return ResponseResult.fail("优惠券库存不足");
        }

        if (result != 0) {
            return ResponseResult.fail("领取优惠券失败");
        }

        /*
         * 6. Lua 成功
         *
         * 推荐：
         * 发送 MQ，让消费者异步插入 user_coupon。
         *
         * 不建议这里继续：
         *
         * couponMapper.decreaseStock()
         *
         * 因为 Redis 已经扣过库存。
         */


        couponMapper.receiveCoupon(userId, couponId, snowflake.nextId());
        return ResponseResult.success("receive coupon success");
    }

    public List<Coupon> selectCouponList() {
        return couponMapper.selectCouponList();
    }

    public ResponseResult selectMyCoupons(Long userId, Integer status) {
        return ResponseResult.success(couponMapper.selectMyCoupons(userId, status));

    }

    //  先查Redis，如果没有结果直接获取锁 再去查询数据库，并且把结果写回去
    private String getUserReceiveNumber(Long userId, Long couponId) {

        String receiveKey = "coupon:receive:" + couponId + ":" + userId;
        String lockKey = "lock:" + receiveKey;

        // 1. 先查 Redis
        String receive = redisTemplate.opsForValue().get(receiveKey);

        if (receive != null) {
            return receive;
        }

        // 2. 获取 Redisson 分布式锁对象
        RLock lock = redissonClient.getLock(lockKey);

        try {

            // 最多等待 1 秒获取锁
            boolean locked = lock.tryLock(
                    1,
                    TimeUnit.SECONDS
            );

            if (!locked) {
                // 没拿到锁，不查数据库
                return redisTemplate.opsForValue().get(receiveKey);
            }

            try {

                // 3. Double Check
                receive = redisTemplate.opsForValue().get(receiveKey);

                if (receive != null) {
                    return receive;
                }

                // 4. 只有拿到锁的线程查数据库
                receive =
                        String.valueOf(couponMapper.countUserCoupon(userId, couponId));

                // 5. 写 Redis
                redisTemplate.opsForValue().set(
                        receiveKey,
                        receive,
                        30,
                        TimeUnit.MINUTES
                );

                return receive;

            } finally {

                // 6. 释放锁
                lock.unlock();
            }

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();
            return null;
        }
    }
}