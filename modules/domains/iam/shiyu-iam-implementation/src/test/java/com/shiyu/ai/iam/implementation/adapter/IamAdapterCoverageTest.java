package com.shiyu.ai.iam.implementation.adapter;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import cn.dev33.satoken.SaManager;
import cn.dev33.satoken.config.SaTokenConfig;
import cn.dev33.satoken.context.SaTokenContextForThreadLocal;
import cn.dev33.satoken.context.mock.SaRequestForMock;
import cn.dev33.satoken.context.mock.SaResponseForMock;
import cn.dev33.satoken.context.mock.SaStorageForMock;
import com.shiyu.ai.iam.implementation.infrastructure.auth.SaTokenDaoImpl;
import com.shiyu.ai.iam.implementation.port.repository.SaTokenUserRepository;
import cn.dev33.satoken.dao.SaTokenDaoDefaultImpl;
import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;

import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.iam.implementation.domain.model.UserScopeRoleBO;
import com.shiyu.ai.iam.implementation.port.repository.UserScopeRoleRepository;
import com.shiyu.ai.iam.implementation.utils.SaTokenHelper;
import com.shiyu.ai.kernel.context.TenantId;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;

/**
 * 覆盖 IAM 令牌适配器的登出与刷新不影响其他用户会话、会话上下文解析及框架异常时按未认证处理，并校验作用域角色查询的扁平化与空输入安全。
 */
class IamAdapterCoverageTest {
    @Test
    void tokenLogoutAndRefreshLeaveOtherUserSessionsValid() {
        var previousConfig = SaManager.getConfig();
        var previousDao = SaManager.getSaTokenDao();
        var previousContext = SaManager.getSaTokenContext();
        var previousLogic = StpUtil.getStpLogic();
        StpUtil.setStpLogic(new cn.dev33.satoken.stp.StpLogic("login"));
        SaTokenUserRepository repository = mock(SaTokenUserRepository.class);
        java.util.Map<String, Object> persisted = new java.util.HashMap<>();
        when(repository.selectById(7L)).thenAnswer(invocation -> {
            var user = new com.shiyu.ai.iam.implementation.domain.model.UserBO();
            user.setId(7L);
            user.setExtInfo((String) persisted.getOrDefault("extInfo", "{}"));
            return user;
        });
        when(repository.findUserIdByToken(anyString())).thenAnswer(invocation -> {
            String value = invocation.getArgument(0);
            var ext = com.shiyu.ai.common.foundation.utils.JSONUtils.parseMap(
                    (String) persisted.getOrDefault("extInfo", "{}"));
            Object tokens = ext == null ? null : ext.get("tokens");
            return tokens instanceof java.util.Map<?, ?> tokenMap && tokenMap.containsKey(value)
                    ? 7L
                    : null;
        });
        when(repository.updateExtInfo(any(), nullable(String.class))).thenAnswer(invocation -> {
            var update = invocation.getArgument(0, com.shiyu.ai.iam.implementation.domain.model.UserBO.class);
            String expected = invocation.getArgument(1);
            String current = (String) persisted.getOrDefault("extInfo", "{}");
            if (!java.util.Objects.equals(current, expected)) return false;
            persisted.put("extInfo", update.getExtInfo());
            return true;
        });
        when(repository.consumeToken(anyString())).thenAnswer(invocation -> {
            String value = invocation.getArgument(0);
            String current = (String) persisted.getOrDefault("extInfo", "{}");
            var ext = com.shiyu.ai.common.foundation.utils.JSONUtils.parseMap(current);
            if (ext == null || !(ext.get("tokens") instanceof java.util.Map<?, ?> tokens)) return null;
            Object tokenEntry = tokens.get(value);
            if (!(tokenEntry instanceof java.util.Map<?, ?> tokenMap)) return null;
            Object expiry = tokenMap.get("expireTime");
            if (!(expiry instanceof Number number)
                    || (number.longValue() != Long.MAX_VALUE
                            && number.longValue() <= System.currentTimeMillis())) return null;
            @SuppressWarnings("unchecked")
            var mutableTokens = (java.util.Map<String, Object>) tokens;
            mutableTokens.remove(value);
            if (ext.get("tokenSessions") instanceof java.util.Map<?, ?> sessions) {
                @SuppressWarnings("unchecked")
                var mutableSessions = (java.util.Map<String, Object>) sessions;
                mutableSessions.remove(value);
            }
            persisted.put("extInfo", com.shiyu.ai.common.foundation.utils.JSONUtils.toJsonString(ext));
            return 7L;
        });
        SaTokenDaoImpl dao = new SaTokenDaoImpl(repository);
        SaManager.setConfig(
                new SaTokenConfig().setTokenName("Authorization").setTokenStyle("uuid"));
        SaManager.setSaTokenDao(dao);
        SaTokenContextForThreadLocal context = new SaTokenContextForThreadLocal();
        SaManager.setSaTokenContext(context);
        SaTokenHelper helper = new SaTokenHelper();
        try {
            context.setContext(
                    new SaRequestForMock(), new SaResponseForMock(), new SaStorageForMock());
            SaManager.getConfig().setIsConcurrent(true).setIsShare(false);
            String tokenA = helper.login(7L);
            String tokenB = helper.login(7L);
            assertNotEquals(tokenA, tokenB);
            assertEquals(7L, helper.getUserIdByToken(tokenA));
            String replacement = helper.refreshToken(tokenA);
            assertNotNull(replacement);
            assertNull(helper.getUserIdByToken(tokenA));
            assertEquals(7L, helper.getUserIdByToken(tokenB));
            assertEquals(7L, helper.getUserIdByToken(replacement));

            helper.logoutToken(tokenB);
            assertNull(helper.getUserIdByToken(tokenB));
            assertEquals(7L, helper.getUserIdByToken(replacement));
            assertNull(helper.refreshToken(tokenB));
        } finally {
            context.clearContext();
            dao.destroy();
            SaManager.setConfig(previousConfig);
            SaManager.setSaTokenDao(previousDao);
            SaManager.setSaTokenContext(previousContext);
            StpUtil.setStpLogic(previousLogic);
        }
    }

    @Test
    void resolvesTokensAndSessionContextWithoutOpeningOnFrameworkErrors() {
        var previousDao = SaManager.getSaTokenDao();
        var atomicDao =
                mock(
                        cn.dev33.satoken.dao.SaTokenDao.class,
                        withSettings().extraInterfaces(
                                com.shiyu.ai.iam.implementation.infrastructure.auth.AtomicTokenConsumer.class));
        when(((com.shiyu.ai.iam.implementation.infrastructure.auth.AtomicTokenConsumer) atomicDao)
                        .consumeToken("valid"))
                .thenReturn(7L);
        SaManager.setSaTokenDao(atomicDao);
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            SaTokenHelper helper = new SaTokenHelper();
            stp.when(() -> StpUtil.getLoginIdByToken("valid")).thenReturn("7");
            stp.when(() -> StpUtil.getLoginIdByToken("other")).thenReturn("7");
            assertEquals(7L, helper.getUserIdByToken("valid"));
            stp.when(() -> StpUtil.getLoginIdByToken("missing")).thenReturn(null);
            assertNull(helper.getUserIdByToken("missing"));
            stp.when(() -> StpUtil.getLoginIdByToken("broken"))
                    .thenThrow(new cn.dev33.satoken.exception.NotLoginException(
                            "expired", "login", "expired"));
            assertNull(helper.getUserIdByToken("broken"));
            stp.when(() -> StpUtil.getLoginIdByToken("db-down"))
                    .thenThrow(new IllegalStateException("db down"));
            assertThrows(
                    com.shiyu.ai.common.foundation.exception.ServiceException.class,
                    () -> helper.getUserIdByToken("db-down"));

            stp.when(StpUtil::getTokenTimeout).thenReturn(30L);
            stp.when(StpUtil::isLogin).thenReturn(true);
            stp.when(StpUtil::getTokenValue).thenReturn("token");
            stp.when(() -> StpUtil.getTokenSessionByToken("valid"))
                    .thenReturn(mock(SaSession.class));
            assertEquals(30L, helper.getTokenTimeout());
            assertTrue(helper.isFrameworkLogin());
            assertEquals("token", helper.login(7L));
            helper.logout(7L);
            helper.logoutToken("valid");
            stp.verify(() -> StpUtil.logoutByTokenValue("valid"));
            stp.verify(() -> StpUtil.logout(7L));
            assertEquals("token", helper.refreshToken(7L));
            assertEquals("token", helper.refreshToken("valid"));
            stp.verify(() -> StpUtil.logoutByTokenValue("valid"), times(1));

            SaSession session = mock(SaSession.class);
            stp.when(StpUtil::getSession).thenReturn(session);
            UserContext context = mock(UserContext.class);
            helper.saveUserContextToSession(context);
            stp.verify(() -> StpUtil.getSession(), atLeastOnce());
            stp.when(() -> session.get("userContext")).thenReturn(context);
            assertSame(context, helper.getUserContextFromSession());
            helper.clearUserContextSession();
            verify(session).delete("userContext");
        } finally {
            SaManager.setSaTokenDao(previousDao);
        }
    }

    @Test
    void resolvesTenantFromTokenLoginStateAndFailsClosedOtherwise() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            SaTokenHelper helper = new SaTokenHelper();
            SaSession session = mock(SaSession.class);
            UserContext context = new UserContext();
            context.setUserId(7L);
            context.setCurrentTenantId(9L);
            stp.when(() -> StpUtil.getLoginIdByToken("valid")).thenReturn("7");
            stp.when(() -> StpUtil.getSessionByLoginId(7L, false)).thenReturn(session);
            when(session.get("userContext")).thenReturn(context);
            assertEquals(9L, helper.getTenantIdByToken("valid"));

            // 登录上下文尚未写入 Session（首个 HTTP 请求前）时无法解析租户
            when(session.get("userContext")).thenReturn(null);
            assertNull(helper.getTenantIdByToken("valid"));

            // 上下文用户与 Token 所属用户不一致时不串用他人租户
            context.setUserId(8L);
            when(session.get("userContext")).thenReturn(context);
            assertNull(helper.getTenantIdByToken("valid"));
            context.setUserId(7L);

            // 无账号 Session / Token 无效 / 空白 Token 一律无法解析
            stp.when(() -> StpUtil.getSessionByLoginId(7L, false)).thenReturn(null);
            assertNull(helper.getTenantIdByToken("valid"));
            stp.when(() -> StpUtil.getLoginIdByToken("missing")).thenReturn(null);
            assertNull(helper.getTenantIdByToken("missing"));
            assertNull(helper.getTenantIdByToken(" "));
            assertNull(helper.getTenantIdByToken(null));
        }
    }

    @Test
    void handlesUnavailableSessionAsUnauthenticated() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getSession).thenThrow(new IllegalStateException("session expired"));
            SaTokenHelper helper = new SaTokenHelper();
            assertNull(helper.getUserContextFromSession());
            assertDoesNotThrow(helper::clearUserContextSession);
        }
    }

    @Test
    void distinguishesNoLoginFromSessionStoreFailureButFailsClosedForBoth() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            SaTokenHelper helper = new SaTokenHelper();
            stp.when(StpUtil::isLogin)
                    .thenThrow(
                            new cn.dev33.satoken.exception.NotLoginException(
                                    "not login", "login", "not login"));
            assertNull(helper.currentLoginUserIdOrNull());
            stp.when(StpUtil::isLogin).thenThrow(new IllegalStateException("store down"));
            assertNull(helper.currentLoginUserIdOrNull());
            stp.when(StpUtil::getSession)
                    .thenThrow(
                            new cn.dev33.satoken.exception.NotLoginException(
                                    "not login", "login", "not login"));
            assertNull(helper.getUserContextFromSession());
            assertDoesNotThrow(helper::clearUserContextSession);
        }
    }

    @Test
    void flattensScopedRoleQueriesAndRejectsNullInputSafely() {
        UserScopeRoleRepository repository =
                new UserScopeRoleRepository() {
                    @Override
                    public List<UserScopeRoleBO> selectByUserId(Long userId) {
                        return List.of(new UserScopeRoleBO());
                    }

                    @Override
                    public void insert(UserScopeRoleBO value) {}

                    @Override
                    public void deleteByUserIdAndTenantId(Long userId, TenantId tenantId) {}

                    @Override
                    public void deleteByUserIdRoleIdAndTenantId(
                            Long userId, Long roleId, TenantId tenantId) {}
                };
        assertTrue(repository.selectByUserIds(null).isEmpty());
        assertEquals(2, repository.selectByUserIds(List.of(1L, 2L)).size());
    }
}
