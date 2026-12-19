package com.shiyu.ai.iam.implementation.application.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.iam.implementation.application.identity.LoginContext.CurrentRole;
import com.shiyu.ai.iam.implementation.application.identity.LoginContext.SwitchMode;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * 验证登录上下文编解码与存量 ext_info JSON 兼容：键名、值类型、缺失键与类型异常的兜底语义
 * 与历史字符串键读写一致，写入时不触碰登录上下文之外的键。
 */
class LoginContextCodecTest {

    @Test
    void roundTripsFullDelegatedContext() {
        LoginContext context =
                new LoginContext(
                        10L,
                        20L,
                        10L,
                        SwitchMode.PARENT_SUPER_ADMIN,
                        new CurrentRole(90L, "Child Admin", "tenant_super"));

        Map<String, Object> extInfo = LoginContextCodec.toMap(context);

        assertEquals(10L, extInfo.get("homeTenantId"));
        assertEquals(20L, extInfo.get("currentTenantId"));
        assertEquals(10L, extInfo.get("switchFromTenantId"));
        assertEquals("PARENT_SUPER_ADMIN", extInfo.get("switchMode"));
        assertEquals(
                Map.of("roleId", 90L, "roleName", "Child Admin", "roleKey", "tenant_super"),
                extInfo.get("currentRole"));
        assertEquals(context, LoginContextCodec.decode(extInfo));
    }

    @Test
    void decodesLegacyJsonWithIntegerTenantIds() {
        LoginContext context =
                LoginContextCodec.decode(
                        "{\"homeTenantId\":10,\"currentTenantId\":20,"
                                + "\"switchMode\":\"NORMAL\","
                                + "\"currentRole\":{\"roleId\":30,\"roleName\":\"Member\","
                                + "\"roleKey\":\"member\"},"
                                + "\"lastLoginIp\":\"127.0.0.1\"}");

        assertEquals(10L, context.homeTenantId());
        assertEquals(20L, context.currentTenantId());
        assertNull(context.switchFromTenantId());
        assertEquals(SwitchMode.NORMAL, context.switchMode());
        assertEquals(new CurrentRole(30L, "Member", "member"), context.currentRole());
        assertFalse(context.isParentSuperAdmin());
    }

    @Test
    void missingKeysDecodeToNullFields() {
        assertEquals(LoginContext.empty(), LoginContextCodec.decode((Map<String, Object>) null));
        assertEquals(LoginContext.empty(), LoginContextCodec.decode(Map.of()));
        assertEquals(LoginContext.empty(), LoginContextCodec.decode((String) null));
        assertEquals(LoginContext.empty(), LoginContextCodec.decode(""));
        assertEquals(LoginContext.empty(), LoginContextCodec.decode("{}"));
        assertEquals(LoginContext.empty(), LoginContextCodec.decode("  "));

        LoginContext partial = LoginContextCodec.decode(Map.of("currentTenantId", 7));
        assertEquals(7L, partial.currentTenantId());
        assertNull(partial.homeTenantId());
        assertNull(partial.switchMode());
        assertNull(partial.currentRole());
    }

    @Test
    void typeAnomaliesDecodeToNullLikeHistoricalInstanceofReads() {
        Map<String, Object> extInfo = new LinkedHashMap<>();
        extInfo.put("homeTenantId", "10");
        extInfo.put("currentTenantId", true);
        extInfo.put("switchFromTenantId", Map.of("nested", 1));
        extInfo.put("switchMode", 42);
        extInfo.put("currentRole", "tenant_super");

        assertEquals(LoginContext.empty(), LoginContextCodec.decode(extInfo));
    }

    @Test
    void unknownSwitchModeDecodesToNullAndNeverCountsAsDelegated() {
        LoginContext context =
                LoginContextCodec.decode(
                        Map.of("switchMode", "SOMETHING_ELSE", "homeTenantId", 10L));

        assertNull(context.switchMode());
        assertFalse(context.isParentSuperAdmin());
        assertEquals(10L, context.homeTenantId());
    }

    @Test
    void partialCurrentRoleKeepsOnlyWellTypedFields() {
        LoginContext context =
                LoginContextCodec.decode(
                        Map.of(
                                "currentRole",
                                Map.of("roleId", "90", "roleName", 7, "roleKey", "member")));

        assertEquals(new CurrentRole(null, null, "member"), context.currentRole());
    }

    @Test
    void applyToPreservesUnrelatedKeysAndRemovesNullFields() {
        Map<String, Object> extInfo = new LinkedHashMap<>();
        extInfo.put("tokens", Map.of("t1", Map.of("expireTime", 123L)));
        extInfo.put("lastLoginTime", "2026-12-19T10:00:00");
        extInfo.put("switchFromTenantId", 10L);
        extInfo.put("currentRole", Map.of("roleId", 90L));

        LoginContextCodec.applyTo(
                LoginContext.empty()
                        .withHomeTenantId(10L)
                        .withCurrentTenantId(10L)
                        .withSwitchMode(SwitchMode.NORMAL),
                extInfo);

        assertEquals(Map.of("t1", Map.of("expireTime", 123L)), extInfo.get("tokens"));
        assertEquals("2026-12-19T10:00:00", extInfo.get("lastLoginTime"));
        assertEquals(10L, extInfo.get("homeTenantId"));
        assertEquals(10L, extInfo.get("currentTenantId"));
        assertEquals("NORMAL", extInfo.get("switchMode"));
        assertFalse(extInfo.containsKey("switchFromTenantId"));
        assertFalse(extInfo.containsKey("currentRole"));
    }

    @Test
    void malformedJsonPropagatesLikeHistoricalParse() {
        assertThrows(RuntimeException.class, () -> LoginContextCodec.decode("{invalid"));
    }

    @Test
    void withersReplaceSingleFieldAndKeepOthers() {
        LoginContext context =
                new LoginContext(10L, 20L, 10L, SwitchMode.PARENT_SUPER_ADMIN, null);

        LoginContext returned =
                context.withCurrentTenantId(10L)
                        .withSwitchMode(SwitchMode.NORMAL)
                        .withSwitchFromTenantId(null);

        assertEquals(10L, returned.homeTenantId());
        assertEquals(10L, returned.currentTenantId());
        assertNull(returned.switchFromTenantId());
        assertTrue(context.isParentSuperAdmin());
        assertFalse(returned.isParentSuperAdmin());
    }
}
