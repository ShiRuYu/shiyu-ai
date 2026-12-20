package com.shiyu.ai.iam.implementation.config;

import com.shiyu.ai.iam.implementation.infrastructure.auth.SaTokenDaoImpl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.iam.implementation.domain.model.UserBO;
import com.shiyu.ai.iam.implementation.port.repository.SaTokenUserRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 验证 SaTokenDao 令牌的存取改删与租户无关的用户仓储协作、重启后随机令牌仍可解析，对象缓存与畸形键不抛异常。
 */
class SaTokenDaoImplTest {
    private SaTokenUserRepository users;
    private SaTokenDaoImpl dao;
    private UserBO user;
    private final String tokenValue = "7f3a2c1e-9b4d-4a6f-8c2e-1d5f6a7b8c9d";
    private final String key = "Authorization:login:token:" + tokenValue;

    @BeforeEach
    void setUp() {
        users = mock(SaTokenUserRepository.class);
        user = new UserBO();
        user.setId(42L);
        user.setExtInfo("{}");
        when(users.selectById(42L)).thenAnswer(invocation -> {
            UserBO snapshot = new UserBO();
            snapshot.setId(user.getId());
            snapshot.setExtInfo(user.getExtInfo());
            return snapshot;
        });
        when(users.updateExtInfo(any(UserBO.class), nullable(String.class)))
                .thenAnswer(invocation -> {
                    UserBO update = invocation.getArgument(0);
                    String expected = invocation.getArgument(1);
                    if (!java.util.Objects.equals(user.getExtInfo(), expected)) return false;
                    user.setExtInfo(update.getExtInfo());
                    return true;
                });
        // token 与 userId 的对应关系只存在服务端：DAO 不再从 token 前缀解析 userId。
        when(users.findUserIdByToken(tokenValue)).thenReturn(42L);
        dao = new SaTokenDaoImpl(users);
    }

    @AfterEach
    void tearDown() {
        dao.destroy();
    }

    @Test
    void storesReadsUpdatesAndDeletesTokenWithTenantIndependentUserRepository() {
        assertNull(dao.get("other:key"));
        dao.set(key, "42", 60);
        assertEquals("42", dao.get(key));
        assertTrue(dao.getTimeout(key) > 0);
        dao.update(key, "43");
        assertEquals("43", dao.get(key));
        dao.updateTimeout(key, 120);
        assertTrue(dao.getTimeout(key) > 0);
        dao.delete(key);
        assertNull(dao.get(key));
        verify(users, atLeastOnce()).updateExtInfo(any(UserBO.class), nullable(String.class));
    }

    @Test
    void tokenLookupStorageFailurePropagatesInsteadOfInvalidToken() {
        when(users.findUserIdByToken(tokenValue))
                .thenThrow(new IllegalStateException("db down"));

        IllegalStateException thrown =
                assertThrows(IllegalStateException.class, () -> dao.get(key));
        assertEquals("db down", thrown.getMessage());
    }

    @Test
    void validRandomTokenStillResolvesAfterDaoRestart() {
        String randomTokenKey = "Authorization:login:token:"
                + "bcf38261-60f9-4790-83bb-a5e33e917d17";
        dao.set(randomTokenKey, "42", 3600);
        dao.destroy();
        dao = new SaTokenDaoImpl(users);
        when(users.findUserIdByToken("bcf38261-60f9-4790-83bb-a5e33e917d17"))
                .thenReturn(42L);

        assertEquals("42", dao.get(randomTokenKey));
        assertTrue(dao.getTimeout(randomTokenKey) > 0);
        verify(users, times(2)).findUserIdByToken("bcf38261-60f9-4790-83bb-a5e33e917d17");
    }

    @Test
    void handlesObjectCacheAndMalformedKeysWithoutThrowing() {
        dao.setObject("object", "value", 10);
        assertEquals("value", dao.getObject("object"));
        assertEquals("value", dao.getObject("object", String.class));
        assertNull(dao.getObject("object", Long.class));
        dao.updateObject("object", 7L);
        assertEquals(7L, dao.getObject("object"));
        dao.deleteObject("object");
        assertNull(dao.getObject("object"));
        assertEquals(SaTokenDaoImpl.NOT_VALUE_EXPIRE, dao.getObjectTimeout("object"));
        assertEquals(SaTokenDaoImpl.NOT_VALUE_EXPIRE, dao.getTimeout("bad"));
        dao.update("bad", "not-a-user");
        dao.delete("bad");
        assertTrue(dao.searchData("", "", 0, 10, false).isEmpty());
    }
}
