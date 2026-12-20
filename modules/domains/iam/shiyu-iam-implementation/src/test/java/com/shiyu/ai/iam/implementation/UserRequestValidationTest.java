package com.shiyu.ai.iam.implementation;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.shiyu.ai.iam.implementation.request.UserRequest;

import jakarta.validation.constraints.NotNull;

import org.junit.jupiter.api.Test;

/**
 * 验证用户创建与更新命令必须携带目标租户，缺失时在校验阶段被拒绝。
 */
class UserRequestValidationTest {

    @Test
    void tenantIsRequiredForUserCommands() throws NoSuchFieldException {
        assertNotNull(
                UserRequest.class.getDeclaredField("tenantId").getAnnotation(NotNull.class),
                "user commands must not fall back to the ambient tenant");
    }
}
