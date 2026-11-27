package com.shiyu.ai.web.interceptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.iam.implementation.api.response.AuthUserResponse;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Map;

/**
 * 验证 PersistedSelectionParser 的两种失败策略：严格解析失败返回 null，宽松解析失败返回空选择。
 */
@Tag("dev")
class PersistedSelectionParserTest {

    @Test
    void parsesValidExtInfo() {
        AuthUserResponse user = userWithExtInfo(
                "{\"homeTenantId\":7,\"currentTenantId\":7,\"switchMode\":\"NORMAL\"}");

        Map<String, Object> parsed = PersistedSelectionParser.parseStrict(user);

        assertEquals(7, parsed.get("currentTenantId"));
        assertEquals("NORMAL", parsed.get("switchMode"));
        assertEquals(parsed, PersistedSelectionParser.parseLenient(user));
    }

    @Test
    void emptyExtInfoParsesToEmptySelection() {
        assertEquals(Map.of(), PersistedSelectionParser.parseStrict(userWithExtInfo(null)));
        assertEquals(Map.of(), PersistedSelectionParser.parseStrict(userWithExtInfo("")));
        assertEquals(Map.of(), PersistedSelectionParser.parseLenient(userWithExtInfo(null)));
    }

    @Test
    void unparseableExtInfoIsStrictNullAndLenientEmpty() {
        AuthUserResponse user = userWithExtInfo("{not-json");

        assertNull(PersistedSelectionParser.parseStrict(user));
        assertTrue(PersistedSelectionParser.parseLenient(user).isEmpty());
    }

    private static AuthUserResponse userWithExtInfo(String extInfo) {
        AuthUserResponse user = new AuthUserResponse();
        user.setId(42L);
        user.setExtInfo(extInfo);
        return user;
    }
}
