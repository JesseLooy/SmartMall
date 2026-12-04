package org.smartmall.user_service.mapper;


import org.smartmall.user_service.entity.User;
import org.apache.ibatis.annotations.*;

@Mapper
public interface UserMapper {

    @Insert("""
        INSERT INTO user(user_id, username, password, nickname)
        VALUES(#{userId}, #{username}, #{password}, #{nickname})
    """)
    int insert(User user);

    @Select("""
        SELECT password 
        FROM user
        WHERE username=#{username}
    """)
    String getPasswordByUserName(@Param("username") String username);

    @Select("""
        SELECT id, user_id, username, password,
               nickname, status, create_time
        FROM user
        WHERE user_id = #{userId}
    """)
    User selectByUserId(Long userId);


    @Select("""
        SELECT id
        FROM user
        WHERE user_id = #{userId}
    """)
    Long selectIdByUserId(Long userId);

    @Select("""
        SELECT id, user_id, username, password,
               nickname, status, create_time
        FROM user
        WHERE username = #{username}
    """)
    User selectByUsername(String username);


    @Update("""
        UPDATE user
        SET nickname = #{nickname}
        WHERE user_id = #{userId}
    """)
    int updateNickname(
            @Param("userId") Long userId,
            @Param("nickname") String nickname
    );


    @Delete("""
        DELETE FROM user
        WHERE user_id = #{userId}
    """)
    int deleteByUserId(Long userId);
}