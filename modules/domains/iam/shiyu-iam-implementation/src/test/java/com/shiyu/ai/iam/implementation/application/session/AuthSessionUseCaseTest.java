package com.shiyu.ai.iam.implementation.application.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.iam.implementation.utils.SaTokenHelper;

import org.junit.jupiter.api.Test;

/** 验证会话刷新/注销区分 token 无效（业务拒绝）与系统异常（上抛保留根因）。 */
class AuthSessionUseCaseTest {
    private final SaTokenHelper helper = mock(SaTokenHelper.class);
    private final AuthSessionUseCase sessions = new AuthSessionUseCase(helper);

    @Test
    void refreshInvalidTokenReturnsNullButSystemFailureThrows() {
        when(helper.refreshToken("bad")).thenReturn(null);
        assertNull(sessions.refreshToken("bad"));

        IllegalStateException dbDown = new IllegalStateException("db down");
        when(helper.refreshToken("token")).thenThrow(dbDown);
        ServiceException thrown =
                assertThrows(ServiceException.class, () -> sessions.refreshToken("token"));
        assertEquals(dbDown, thrown.getCause());
    }

    @Test
    void logoutInvalidTokenIsSilentButSystemFailureThrows() {
        when(helper.getUserIdByToken("bad")).thenReturn(null);
        sessions.logout("bad");
        verify(helper, never()).logoutToken("bad");

        when(helper.getUserIdByToken("token")).thenReturn(11L);
        IllegalStateException dbDown = new IllegalStateException("db down");
        doThrow(dbDown).when(helper).logoutToken("token");
        ServiceException thrown =
                assertThrows(ServiceException.class, () -> sessions.logout("token"));
        assertEquals(dbDown, thrown.getCause());
    }
}
