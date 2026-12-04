package org.smartmall.user_service.controller;

import org.smartmall.user_service.DTO.LoginRequest;
import org.smartmall.user_service.entity.User;
import org.smartmall.user_service.service.UserService;
import org.smartmall.user_service.util.JwtUtil;
import org.smartmall.user_service.util.PasswordUtil;
import org.smartmall.common.ResponseResult;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/user", "/user"})
public class UserController {

    @Autowired
    JwtUtil jwtUtil;

    @Autowired
    private UserService userService;
    @PostMapping("/login")
    public ResponseResult login(@RequestBody LoginRequest loginRequest) {
        String username = loginRequest.getUsername(), password = loginRequest.getPassword();
        User user = userService.getUserByUserName(username, password);
        if (user == null || !PasswordUtil.matches(password, user.getPassword()))
            return ResponseResult.fail("username or password is incorrect");
        return ResponseResult.success(jwtUtil.generateToken(user.getUserId(), user.getUsername()));
    }
}

