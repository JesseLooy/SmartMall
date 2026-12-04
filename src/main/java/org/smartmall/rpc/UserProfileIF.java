package org.smartmall.rpc;

public interface UserProfileIF {
    Long getId(Long userId);

    boolean updateUserPreference(String preference);
}
