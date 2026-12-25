package com.shiyu.ai.common.mybatis.handler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.foundation.domain.BaseEntity;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

/**
 * 验证审计字段监听：操作人取注入供应器（此处以用户上下文实现，用户名优先、
 * 用户 ID 兜底），无供应器/无上下文时为 "unknown"；insert 不覆盖已显式设置
 * 的值，update 无条件刷新 updateBy/updateTime 且不覆盖 create 字段。
 */
class AuditFieldListenerTest {

    private final AuditFieldListener listener =
            new AuditFieldListener(
                    () -> {
                        String username = UserContextHolder.getUsername();
                        if (username != null && !username.isBlank()) {
                            return username;
                        }
                        Long userId = UserContextHolder.getUserId();
                        return userId == null ? null : String.valueOf(userId);
                    });

    @AfterEach
    void clearContext() {
        UserContextHolder.clearContext();
    }

    @Test
    void insertStampsCurrentUsernameAsOperator() {
        bindUser(42L, "alice");
        BaseEntity entity = new BaseEntity();

        listener.onInsert(entity);

        assertEquals("alice", entity.getCreateBy());
        assertEquals("alice", entity.getUpdateBy());
        assertNotNull(entity.getCreateTime());
        assertEquals(entity.getCreateTime(), entity.getUpdateTime());
    }

    @Test
    void updateStampsCurrentUsernameAndLeavesCreateFieldsAlone() {
        bindUser(42L, "alice");
        BaseEntity entity = new BaseEntity();

        listener.onUpdate(entity);

        assertEquals("alice", entity.getUpdateBy());
        assertNotNull(entity.getUpdateTime());
        assertNull(entity.getCreateBy());
        assertNull(entity.getCreateTime());
    }

    @Test
    void fallsBackToUserIdWhenUsernameMissing() {
        bindUser(42L, " ");
        BaseEntity entity = new BaseEntity();

        listener.onInsert(entity);

        assertEquals("42", entity.getCreateBy());
        assertEquals("42", entity.getUpdateBy());
    }

    @Test
    void unknownWhenNoUserContextBound() {
        UserContextHolder.clearContext();
        BaseEntity entity = new BaseEntity();

        listener.onInsert(entity);

        assertEquals("unknown", entity.getCreateBy());
        assertEquals("unknown", entity.getUpdateBy());
    }

    @Test
    void explicitInsertOperatorIsNotOverwrittenButUpdateRefreshesUpdateOperator() {
        bindUser(42L, "alice");
        BaseEntity entity = new BaseEntity();
        entity.setCreateBy("system");
        entity.setUpdateBy("system");

        listener.onInsert(entity);

        assertEquals("system", entity.getCreateBy());
        assertEquals("system", entity.getUpdateBy());

        listener.onUpdate(entity);

        assertEquals("system", entity.getCreateBy());
        assertEquals("alice", entity.getUpdateBy());
    }

    @Test
    void updateRefreshesStaleAuditFieldsAndPreservesCreateFields() {
        bindUser(42L, "alice");
        LocalDateTime stale = LocalDateTime.now().minusDays(1);
        BaseEntity entity = new BaseEntity();
        entity.setCreateBy("bob");
        entity.setCreateTime(stale);
        entity.setUpdateBy("bob");
        entity.setUpdateTime(stale);

        listener.onUpdate(entity);

        assertEquals("bob", entity.getCreateBy());
        assertEquals(stale, entity.getCreateTime());
        assertEquals("alice", entity.getUpdateBy());
        assertTrue(entity.getUpdateTime().isAfter(stale));
    }

    private void bindUser(Long userId, String username) {
        UserContext context = new UserContext();
        context.setUserId(userId);
        context.setUsername(username);
        UserContextHolder.setContext(context);
    }
}
