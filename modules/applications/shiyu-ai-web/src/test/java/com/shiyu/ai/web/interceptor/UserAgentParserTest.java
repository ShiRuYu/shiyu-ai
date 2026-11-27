package com.shiyu.ai.web.interceptor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.shiyu.ai.common.foundation.enums.DeviceTypeEnum;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * 验证 UserAgentParser 的浏览器与操作系统映射（仅展示字段，不参与鉴权）。
 */
@Tag("dev")
class UserAgentParserTest {

    @Test
    void mapsKnownBrowsers() {
        assertEquals("Chrome", UserAgentParser.browser("Mozilla/5.0 Chrome/120.0"));
        assertEquals("Firefox", UserAgentParser.browser("Mozilla/5.0 Firefox/121.0"));
        assertEquals("Safari", UserAgentParser.browser("Mozilla/5.0 Safari/605.1.15"));
        assertEquals("Edge", UserAgentParser.browser("Mozilla/5.0 Edge/120.0"));
        assertEquals("IE", UserAgentParser.browser("Mozilla/5.0 Trident/7.0"));
        assertEquals("Unknown", UserAgentParser.browser("curl/8.0"));
    }

    @Test
    void mapsKnownOperatingSystems() {
        assertEquals(DeviceTypeEnum.WINDOWS, UserAgentParser.os("Windows NT 10.0"));
        assertEquals(DeviceTypeEnum.MAC, UserAgentParser.os("Mac OS X 10_15"));
        assertEquals(DeviceTypeEnum.LINUX, UserAgentParser.os("X11; Linux x86_64"));
        assertEquals(DeviceTypeEnum.IOS, UserAgentParser.os("iPhone; CPU iPhone OS 17_0"));
        assertEquals(DeviceTypeEnum.UNKNOWN, UserAgentParser.os("curl/8.0"));
        // 原实现先判 Linux 再判 Android：真实 Android UA 含 "Linux"，故落到 LINUX；
        // 只有不含 Linux 的 UA 才会落到 ANDROID。语义照原样保留，不改判断顺序。
        assertEquals(DeviceTypeEnum.LINUX, UserAgentParser.os("Linux; Android 14"));
        assertEquals(DeviceTypeEnum.ANDROID, UserAgentParser.os("Android 14"));
    }
}
