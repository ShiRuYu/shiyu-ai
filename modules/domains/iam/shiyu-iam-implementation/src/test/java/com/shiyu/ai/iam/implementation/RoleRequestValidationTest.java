package com.shiyu.ai.iam.implementation;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.shiyu.ai.iam.implementation.request.RoleRequest;

import jakarta.validation.constraints.NotNull;

import org.junit.jupiter.api.Test;

/**
 * 验证角色创建与更新命令必须携带目标租户，缺失时在校验阶段被拒绝。
 */
class RoleRequestValidationTest {

    @Test
    void tenantIsRequiredForRoleCommands() throws NoSuchFieldException {
        assertNotNull(
                RoleRequest.class.getDeclaredField("tenantId").getAnnotation(NotNull.class),
                "role commands must not fall back to the ambient tenant");
    }
}
