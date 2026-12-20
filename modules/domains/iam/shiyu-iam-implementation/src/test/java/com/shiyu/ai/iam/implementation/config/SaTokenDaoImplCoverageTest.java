package com.shiyu.ai.iam.implementation.config;

import com.shiyu.ai.iam.implementation.infrastructure.auth.SaTokenDaoImpl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import cn.dev33.satoken.session.SaSession;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.iam.implementation.domain.model.UserBO;
import com.shiyu.ai.iam.implementation.port.repository.SaTokenUserRepository;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 覆盖 SaTokenDao 缓存与持久化的令牌、登录及令牌会话过期失效、缩短有效期、冷缓存归属恢复，以及畸形键与损坏条目不放行。
 */
class SaTokenDaoImplCoverageTest {
    @Test
    void cachedTokenStopsResolvingAfterItsShortLifetime() throws InterruptedException {
        SaTokenUserRepository repository = mock(SaTokenUserRepository.class);
        UserBO user = user(7L, "{}");
        when(repository.selectById(7L)).thenReturn(user);
        mockExtInfoCas(repository, user);
        SaTokenDaoImpl dao = new SaTokenDaoImpl(repository);
        String token = "c9f2a1b4-6d3e-4f8a-9b1c-2e5d6a7b8c01";
        when(repository.findUserIdByToken(token)).thenReturn(7L);
        String key = "Authorization:login:token:" + token;
        try {
            dao.set(key, "7", 1);
            assertEquals("7", dao.get(key));

            Thread.sleep(1250);
            assertNull(dao.get(key));
        } finally {
            dao.destroy();
        }
    }

    @Test
    void cachedLoginAndTokenSessionsStopResolvingAfterExpiry() throws InterruptedException {
        SaTokenUserRepository repository = mock(SaTokenUserRepository.class);
        UserBO user = user(7L, "{}");
        when(repository.selectById(7L)).thenReturn(user);
        mockExtInfoCas(repository, user);
        SaTokenDaoImpl dao = new SaTokenDaoImpl(repository);
        String tokenValue = "d8e3b2c5-7f4a-4e9b-8c2d-3f6e7a8b9c02";
        when(repository.findUserIdByToken(tokenValue)).thenReturn(7L);
        SaSession login = new SaSession("Authorization:login:session:7");
        SaSession token = new SaSession(
                "Authorization:login:token-session:" + tokenValue);
        try {
            dao.setSession(login, 1);
            dao.setSession(token, 1);
            assertNotNull(dao.getSession(login.getId()));
            assertNotNull(dao.getSession(token.getId()));

            Thread.sleep(1250);
            assertNull(dao.getSession(login.getId()));
            assertNull(dao.getSession(token.getId()));
        } finally {
            dao.destroy();
        }
    }

    @Test
    void shorteningPersistedLifetimeInvalidatesCachedTokenAndSession()
            throws InterruptedException {
        SaTokenUserRepository repository = mock(SaTokenUserRepository.class);
        UserBO user = user(7L, "{}");
        when(repository.selectById(7L)).thenReturn(user);
        mockExtInfoCas(repository, user);
        SaTokenDaoImpl dao = new SaTokenDaoImpl(repository);
        String tokenValue = "e7f4c3d6-8a5b-4f9c-9d3e-4a7f8b9c0d03";
        when(repository.findUserIdByToken(tokenValue)).thenReturn(7L);
        String tokenKey = "Authorization:login:token:" + tokenValue;
        SaSession session = new SaSession("Authorization:login:session:7");
        try {
            dao.set(tokenKey, "7", 60);
            dao.setSession(session, 60);
            assertEquals("7", dao.get(tokenKey));
            assertNotNull(dao.getSession(session.getId()));

            dao.updateTimeout(tokenKey, 1);
            dao.updateSessionTimeout(session.getId(), 1);
            Thread.sleep(1250);
            assertNull(dao.get(tokenKey));
            assertNull(dao.getSession(session.getId()));
        } finally {
            dao.destroy();
        }
    }

    @Test
    void persistsTokensSessionsAndObjectsAcrossCacheMisses() {
        SaTokenUserRepository repository = mock(SaTokenUserRepository.class);
        UserBO user = user(7L, "{}");
        when(repository.selectById(7L)).thenAnswer(invocation -> user(7L, user.getExtInfo()));
        mockExtInfoCas(repository, user);
        SaTokenDaoImpl dao = new SaTokenDaoImpl(repository);
        String token = "f6a5d4e7-9b6c-4a8d-8e4f-5b8a9c0d1e04";
        when(repository.findUserIdByToken(token)).thenReturn(7L);
        String tokenKey = "Authorization:login:token:" + token;

        dao.set(tokenKey, "7", 60);
        assertEquals("7", dao.get(tokenKey));
        assertTrue(dao.getTimeout(tokenKey) > 0);
        dao.update(tokenKey, "8");
        assertEquals("8", dao.get(tokenKey));
        dao.updateTimeout(tokenKey, 120);
        dao.delete(tokenKey);
        assertNull(dao.get(tokenKey));
        assertNull(dao.get("other:key"));
        assertEquals(SaTokenDaoImpl.NOT_VALUE_EXPIRE, dao.getTimeout("other:key"));

        SaSession session = new SaSession("Authorization:login:session:7").set("user", "alice");
        dao.setSession(session, 60);
        assertNotNull(dao.getSession(session.getId()));
        assertTrue(dao.getSessionTimeout(session.getId()) > 0);
        dao.updateSession(session.set("role", "admin"));
        dao.updateSessionTimeout(session.getId(), 120);
        dao.deleteSession(session.getId());
        assertEquals(SaTokenDaoImpl.NOT_VALUE_EXPIRE, dao.getSessionTimeout(session.getId()));

        dao.setObject("k", "value", 1);
        assertEquals("value", dao.getObject("k", String.class));
        assertNull(dao.getObject("k", Integer.class));
        dao.updateObject("k", 3);
        assertEquals(3, dao.getObject("k"));
        dao.deleteObject("k");
        assertNull(dao.getObject("k"));
        assertEquals(SaTokenDaoImpl.NOT_VALUE_EXPIRE, dao.getObjectTimeout("k"));
        dao.updateObjectTimeout("k", 20);
        assertTrue(dao.searchData("", "", 0, 10, false).isEmpty());
        dao.destroy();
        verify(repository, atLeastOnce()).updateExtInfo(any(UserBO.class), nullable(String.class));
    }

    @Test
    void handlesMalformedAndExpiredEntriesWithoutOpeningAccess() {
        SaTokenUserRepository repository = mock(SaTokenUserRepository.class);
        UserBO user =
                user(
                        7L,
                        JSONUtils.toJsonString(
                                Map.of(
                                        "tokens",
                                                Map.of(
                                                        "expired",
                                                        Map.of("loginId", "7", "expireTime", 1L)),
                                        "sessions",
                                                Map.of(
                                                        "7",
                                                        Map.of("data", "bad", "expireTime", 1L)))));
        when(repository.selectById(7L)).thenReturn(user);
        mockExtInfoCas(repository, user);
        SaTokenDaoImpl dao = new SaTokenDaoImpl(repository);
        assertNull(dao.get("Authorization:login:token:expired"));
        assertEquals(
                SaTokenDaoImpl.NOT_VALUE_EXPIRE,
                dao.getTimeout("Authorization:login:token:expired"));
        assertNull(dao.getSession("Authorization:login:session:7"));
        assertEquals(
                SaTokenDaoImpl.NOT_VALUE_EXPIRE,
                dao.getSessionTimeout("Authorization:login:session:7"));
        assertNull(dao.get("Authorization:login:token:not-a-valid-token"));
        assertNull(dao.getSession("unknown"));
        dao.delete("Authorization:login:token:not-a-valid-token");
        dao.deleteSession("unknown");
        dao.destroy();
    }

    @Test
    void recoversTokenAndTokenSessionOwnershipWhenReverseCacheIsCold() {
        SaTokenUserRepository repository = mock(SaTokenUserRepository.class);
        UserBO user = user(7L, "{}");
        when(repository.selectById(7L)).thenReturn(user);
        mockExtInfoCas(repository, user);
        String tokenValue = "a5b6c7d8-9e0f-4a1b-8c2d-6e7f8a9b0c05";
        when(repository.findUserIdByToken(tokenValue)).thenReturn(7L);
        String tokenKey = "Authorization:login:token:" + tokenValue;
        user.setExtInfo(
                JSONUtils.toJsonString(
                        Map.of(
                                "tokens",
                                Map.of(
                                        tokenValue,
                                        Map.of("loginId", "7", "expireTime", Long.MAX_VALUE)))));

        SaTokenDaoImpl dao = new SaTokenDaoImpl(repository);
        assertEquals("7", dao.get(tokenKey));
        dao.update(tokenKey, "8");
        assertEquals("8", dao.get(tokenKey));
        dao.updateTimeout(tokenKey, 0);

        SaSession tokenSession =
                new SaSession("Authorization:login:token-session:" + tokenValue)
                        .set("scope", "agent");
        dao.setSession(tokenSession, 60);
        SaTokenDaoImpl reader = new SaTokenDaoImpl(repository);
        assertNotNull(reader.getSession(tokenSession.getId()));
        assertTrue(reader.getSessionTimeout(tokenSession.getId()) > 0);
        reader.updateSession(tokenSession.set("scope", "knowledge"));
        reader.updateSessionTimeout(tokenSession.getId(), 0);
        reader.deleteSession(tokenSession.getId());
        reader.destroy();
        dao.destroy();
    }

    @Test
    void rejectsMalformedKeysAndHandlesMissingSectionsWithoutExceptions() {
        SaTokenUserRepository repository = mock(SaTokenUserRepository.class);
        when(repository.selectById(7L)).thenReturn(user(7L, "{}"));
        SaTokenDaoImpl dao = new SaTokenDaoImpl(repository);
        String malformed = "Authorization:login:token:not_base64_";
        assertNull(dao.get(malformed));
        assertEquals(SaTokenDaoImpl.NOT_VALUE_EXPIRE, dao.getTimeout(malformed));
        dao.set("other:key", "7", 1);
        dao.update("other:key", "7");
        dao.updateTimeout("other:key", 1);
        dao.delete("other:key");
        dao.setSession(new SaSession("unknown-session"), 1);
        dao.updateSession(new SaSession("unknown-session"));
        dao.updateSessionTimeout("unknown-session", 1);
        dao.deleteSession("unknown-session");
        assertEquals(SaTokenDaoImpl.NOT_VALUE_EXPIRE, dao.getSessionTimeout("unknown-session"));
        dao.init();
        dao.destroy();
    }

    @Test
    void handlesMissingUsersSectionsAndSessionSerializationFallbacks() {
        SaTokenUserRepository repository = mock(SaTokenUserRepository.class);
        when(repository.selectById(anyLong())).thenReturn(null);
        SaTokenDaoImpl dao = new SaTokenDaoImpl(repository);

        assertNull(dao.get("Authorization:login:token:7_random"));
        assertEquals(
                SaTokenDaoImpl.NOT_VALUE_EXPIRE,
                dao.getTimeout("Authorization:login:token:7_random"));
        assertThrows(
                NumberFormatException.class,
                () -> dao.set("Authorization:login:token:7_random", "not-a-user", 1));

        dao.update("Authorization:login:token:7_random", "not-a-user");
        dao.updateTimeout("Authorization:login:token:7_random", 0);
        dao.delete("Authorization:login:token:7_random");
        assertNull(dao.getSession("Authorization:login:token-session:7"));
        assertEquals(
                SaTokenDaoImpl.NOT_VALUE_EXPIRE,
                dao.getSessionTimeout("Authorization:login:token-session:7"));
        dao.setSession(new SaSession("Authorization:login:token-session:7"), 1);
        dao.updateSession(new SaSession("Authorization:login:token-session:7"));
        dao.updateSessionTimeout("Authorization:login:token-session:7", 1);
        dao.deleteSession("Authorization:login:token-session:7");

        when(repository.selectById(7L))
                .thenReturn(
                        user(
                                7L,
                                JSONUtils.toJsonString(
                                        Map.of(
                                                "tokens",
                                                "wrong",
                                                "sessions",
                                                Map.of("7", Map.of()),
                                                "tokenSessions",
                                                Map.of("7_random", Map.of("data", "not-json"))))));
        assertNull(dao.get("Authorization:login:token:7_random"));
        assertNull(dao.getSession("Authorization:login:token-session:7_random"));
        dao.destroy();
    }

    @Test
    void coversTokenLookupTimeoutAndMapHelperBoundaries() throws Exception {
        SaTokenUserRepository repository = mock(SaTokenUserRepository.class);
        SaTokenDaoImpl dao = new SaTokenDaoImpl(repository);

        // 旧格式 token 不再被接受：服务端反查不到对应关系时一律拒绝。
        String encoded =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString("7".getBytes(StandardCharsets.UTF_8));
        String legacyToken = encoded + "_random";
        assertNull(dao.get("Authorization:login:token:" + legacyToken));
        assertEquals(
                SaTokenDaoImpl.NOT_VALUE_EXPIRE,
                dao.getTimeout("Authorization:login:token:" + legacyToken));
        assertNull(dao.get("Authorization:login:token:%%%_random"));

        // 正向对照：服务端映射里有的不透明 token 仍能反查到用户。
        String opaqueToken = "b4c5d6e7-8f9a-4b2c-9d3e-7f8a9b0c1d06";
        when(repository.findUserIdByToken(opaqueToken)).thenReturn(7L);
        when(repository.selectById(7L))
                .thenReturn(
                        user(
                                7L,
                                JSONUtils.toJsonString(
                                        Map.of(
                                                "tokens",
                                                Map.of(
                                                        opaqueToken,
                                                        Map.of(
                                                                "loginId",
                                                                "7",
                                                                "expireTime",
                                                                System.currentTimeMillis()
                                                                        + 60_000))))));
        assertEquals("7", dao.get("Authorization:login:token:" + opaqueToken));
        assertTrue(dao.getTimeout("Authorization:login:token:" + opaqueToken) > 0);

        Method key = SaTokenDaoImpl.class.getDeclaredMethod("extractSessionValueKey", String.class);
        key.setAccessible(true);
        assertEquals("7", key.invoke(dao, "Authorization:login:session:7"));
        assertEquals("token", key.invoke(dao, "Authorization:login:token-session:token"));
        assertNull(key.invoke(dao, "unknown"));

        Method cast = SaTokenDaoImpl.class.getDeclaredMethod("castMap", Object.class);
        cast.setAccessible(true);
        assertTrue(cast.invoke(dao, Map.of()) instanceof Map);
        assertNull(cast.invoke(dao, "wrong"));
        Method create =
                SaTokenDaoImpl.class.getDeclaredMethod("getOrCreateMap", Map.class, String.class);
        create.setAccessible(true);
        Map<String, Object> parent = new LinkedHashMap<>();
        assertTrue(create.invoke(dao, parent, "tokens") instanceof Map);
        assertSame(parent.get("tokens"), create.invoke(dao, parent, "tokens"));

        Method expired = SaTokenDaoImpl.class.getDeclaredMethod("isExpired", Map.class);
        expired.setAccessible(true);
        assertTrue((Boolean) expired.invoke(dao, Map.of("expireTime", 1L)));
        assertFalse((Boolean) expired.invoke(dao, Map.of("expireTime", Long.MAX_VALUE)));
        assertFalse((Boolean) expired.invoke(dao, Map.of("expireTime", "later")));
        Method remaining = SaTokenDaoImpl.class.getDeclaredMethod("getRemainingTimeout", Map.class);
        remaining.setAccessible(true);
        assertEquals(
                SaTokenDaoImpl.NEVER_EXPIRE,
                remaining.invoke(dao, Map.of("expireTime", Long.MAX_VALUE)));
        assertEquals(
                SaTokenDaoImpl.NOT_VALUE_EXPIRE, remaining.invoke(dao, Map.of("expireTime", 1L)));
        assertEquals(
                SaTokenDaoImpl.NOT_VALUE_EXPIRE,
                remaining.invoke(dao, Map.of("expireTime", "later")));

        Method cleanup = SaTokenDaoImpl.class.getDeclaredMethod("cleanupExpiredEntries", Map.class);
        cleanup.setAccessible(true);
        Map<String, Object> ext = new LinkedHashMap<>();
        ext.put(
                "tokens",
                new LinkedHashMap<>(
                        Map.of(
                                "expired",
                                Map.of("expireTime", 1L),
                                "live",
                                Map.of("expireTime", Long.MAX_VALUE))));
        cleanup.invoke(dao, ext);
        assertFalse(((Map<?, ?>) ext.get("tokens")).containsKey("expired"));
        dao.destroy();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMapStatic(Object value) {
        return value instanceof Map<?, ?> ? (Map<String, Object>) value : null;
    }

    private static void mockExtInfoCas(SaTokenUserRepository repository, UserBO persistedUser) {
        when(repository.updateExtInfo(any(UserBO.class), nullable(String.class)))
                .thenAnswer(invocation -> {
                    UserBO update = invocation.getArgument(0);
                    String expected = invocation.getArgument(1);
                    if (!java.util.Objects.equals(persistedUser.getExtInfo(), expected)) return false;
                    persistedUser.setExtInfo(update.getExtInfo());
                    return true;
                });
        when(repository.consumeToken(anyString())).thenAnswer(invocation -> {
            String value = invocation.getArgument(0);
            Map<String, Object> ext = JSONUtils.parseMap(persistedUser.getExtInfo());
            Map<String, Object> tokens = ext == null ? null : castMapStatic(ext.get("tokens"));
            Map<String, Object> entry = tokens == null ? null : castMapStatic(tokens.get(value));
            if (entry == null || !(entry.get("expireTime") instanceof Number expiry)) return null;
            if (expiry.longValue() != Long.MAX_VALUE
                    && expiry.longValue() <= System.currentTimeMillis()) return null;
            tokens.remove(value);
            Map<String, Object> tokenSessions = castMapStatic(ext.get("tokenSessions"));
            if (tokenSessions != null) tokenSessions.remove(value);
            persistedUser.setExtInfo(JSONUtils.toJsonString(ext));
            return persistedUser.getId();
        });
    }

    private static UserBO user(Long id, String extInfo) {
        UserBO user = new UserBO();
        user.setId(id);
        user.setExtInfo(extInfo);
        return user;
    }
}
