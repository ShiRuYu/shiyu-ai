package com.shiyu.ai.web.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * 验证 HTTP 认证上下文到强类型 ActorContext 的适配：缺失认证被拒、可选遥测适配不把匿名请求变成失败、租户/用户/角色正确拷贝。
 */
@Tag("dev")
class ActorContextHttpAdapterTest {

    @AfterEach
    void clearContext() {
        UserContextHolder.clearContext();
    }

    @Test
    void rejectsMissingAuthenticationContext() {
        assertThrows(ServiceException.class, ActorContextHttpAdapter::currentActor);
    }

    @Test
    void optionalTelemetryAdapterDoesNotTurnAnonymousRequestsIntoFailures() {
        assertNull(ActorContextHttpAdapter.currentActorOrNull());
    }

    @Test
    void copiesTenantUserAndRoleIntoStronglyTypedContext() {
        UserContext source = new UserContext();
        source.setCurrentTenantId(11L);
        source.setUserId(12L);
        source.setCurrentRoleId(13L);
        source.setCurrentRoleCode("member");
        source.setHomeTenantId(10L);
        source.setSwitchMode("PARENT_SUPER_ADMIN");
        UserContextHolder.setContext(source);

        var actor = ActorContextHttpAdapter.currentActor();

        assertEquals(11L, actor.tenantId().value());
        assertEquals(12L, actor.userId().value());
        assertEquals(13L, actor.activeRoleId().value());
        assertEquals("member", actor.activeRoleCode());
        assertEquals(10L, actor.homeTenantId().value());
        assertEquals("PARENT_SUPER_ADMIN", actor.switchMode());
        assertTrue(actor.parentSuperAdminSwitch());
        assertFalse(actor.platformAdmin());
    }
}
