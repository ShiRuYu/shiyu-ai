package com.shiyu.ai.common.foundation.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Arrays;

/**
 * 用户类型：系统用户（sys_user）与应用用户（app_user）。
 */
@Getter
@AllArgsConstructor
public enum UserTypeEnum {

    /** pc端 */
    SYS_USER("sys_user"),

    /** app端 */
    APP_USER("app_user");

    /** 用户类型标识字符串。 */
    private final String type;

    /** 根据类型获取枚举 */
    public static UserTypeEnum fromName(String type) {
        return Arrays.stream(values())
                .filter(userTypeEnum -> userTypeEnum.getType().equals(type))
                .findFirst()
                .orElse(null);
    }
}
