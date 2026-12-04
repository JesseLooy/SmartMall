package org.smartmall.user_service.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface PreferenceMapper {

    @Insert("""
        INSERT INTO userprofile(userId, preference)
        VALUES (#{id}, #{preference})
    """)
    boolean updateUserPreference(Long id, String preference);
}
