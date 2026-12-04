package org.smartmall.user_service.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class User {

    private Long id;

    private Long userId;

    private String username;

    private String password;

    private String nickname;

    private Integer status;

    private LocalDateTime createTime;
}