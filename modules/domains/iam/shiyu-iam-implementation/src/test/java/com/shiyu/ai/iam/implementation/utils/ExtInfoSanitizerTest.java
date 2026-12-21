package com.shiyu.ai.iam.implementation.utils;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * extInfo 脱敏：Sa-Token 分区绝不下发，非敏感键保留，损坏 JSON 整体丢弃。
 */
class ExtInfoSanitizerTest {

    @Test
    void stripsTokenPartitionsKeepsSafeKeys() {
        String extInfo =
                "{\"tokens\":{\"abc-token\":{}},\"sessions\":{},\"tokenSessions\":{},"
                        + "\"lastLoginIp\":\"127.0.0.1\",\"currentTenantId\":1}";
        String safe = ExtInfoSanitizer.sanitize(extInfo);
        assertFalse(safe.contains("abc-token"));
        assertFalse(safe.contains("tokens"));
        assertTrue(safe.contains("lastLoginIp"));
    }

    @Test
    void brokenJsonReturnsNull() {
        assertNull(ExtInfoSanitizer.sanitize("{broken"));
        assertNull(ExtInfoSanitizer.sanitize(null));
        assertNull(ExtInfoSanitizer.sanitize("{\"tokens\":{}}"));
    }
}
