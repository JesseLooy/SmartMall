package org.smartmall.rpc;

import org.springframework.stereotype.Service;

import org.smartmall.user_service.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;

@Service
public class UserProfile implements UserProfileIF {
    @Autowired
    UserService userService;


    @Override
    public Long getId(Long userId) {
        return userService.getIdByUserId(userId);
    }

    @Override
    public boolean updateUserPreference(String preference) {
        return false;
    }


}
