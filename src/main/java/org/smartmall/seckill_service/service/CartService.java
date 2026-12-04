package org.smartmall.seckill_service.service;


import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;


@Service
public class CartService {

    @Autowired
    StringRedisTemplate stringRedisTemplate;
    
    public Long addToCart(Long productId, Long userId){
        return stringRedisTemplate.opsForHash().increment("cart:" + userId, productId.toString(), 1);
    }
    public Long deleteFromCart(Long productId, Long userId){
        return stringRedisTemplate.opsForHash().increment("cart:" + userId, productId.toString(), -1);
    }
}
