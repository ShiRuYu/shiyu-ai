package com.shiyu.ai.common.foundation.enums;

/**
 * 整型编码枚举的统一契约：code 落库，desc 面向前端展示。
 */
public interface IntEnum {

    /** 获取枚举整数值（对应数据库存储的值） */
    Integer getCode();

    /** 获取枚举描述（用于前端展示） */
    String getDesc();
}
