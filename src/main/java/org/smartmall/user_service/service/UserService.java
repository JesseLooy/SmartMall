package org.smartmall.user_service.service;

import org.smartmall.user_service.entity.User;
import org.smartmall.user_service.mapper.PreferenceMapper;
import org.smartmall.user_service.mapper.UserMapper;
import org.smartmall.user_service.util.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.TimeUnit;

@Service
public class UserService {

    @Autowired
    UserMapper userMapper;

    @Autowired
    PreferenceMapper preferenceMapper;


    @Autowired
    StringRedisTemplate stringRedisTemplate;

    public User getUserByUserName(String username, String password) {
        return userMapper.selectByUsername(username);
    }

    public Long getIdByUserId(Long userId){
        Map<Object, Object> map = stringRedisTemplate.opsForHash().entries("userid:" + String.valueOf(userId));
        if(map != null && map.containsKey("id")){
            if(map.get("id") == null || "null".equals(map.get("id"))){ return 0L;}
            return Long.parseLong((String) map.get("id"));
        }
        Long l = userMapper.selectIdByUserId(userId);
        stringRedisTemplate.opsForHash().put("userid:" + String.valueOf(userId), "id", String.valueOf(l));

//      如果这个key是查到不存在的 直接设置一个过期时间
        if(l == null || l <= 0) stringRedisTemplate.expire("userid:" + String.valueOf(userId), 30, TimeUnit.MINUTES);
        return l;
    }

//    public boolean updateUserPreference(String preference){
//        try {
//            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
//            User user = (User) authentication.getDetails();
//            preferenceMapper.updateUserPreference(user.getId(), preference);
//        } catch (Exception e) {
//            return false;
//        }
//        return true;
//    }
}
