package com.shiyu.ai.common.foundation.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 登录设备/操作系统类型，device 为落库/传输的标识字符串。
 */
@Getter
@AllArgsConstructor
public enum DeviceTypeEnum {

    /** pc端 */
    PC("pc"),

    /** app端 */
    APP("app"),

    /** 小程序端 */
    XCX("xcx"),

    /** Windows系统 */
    WINDOWS("windows"),

    /** Mac系统 */
    MAC("mac"),

    /** Linux系统 */
    LINUX("linux"),

    /** Android系统 */
    ANDROID("android"),

    /** iOS系统 */
    IOS("ios"),

    /** 未知设备 */
    UNKNOWN("unknown");

    /** 设备标识字符串，如 pc、android。 */
    private final String device;
}
