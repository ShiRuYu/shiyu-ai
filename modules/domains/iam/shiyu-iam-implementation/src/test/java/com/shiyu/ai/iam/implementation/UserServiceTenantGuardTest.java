package com.shiyu.ai.iam.implementation;

import static org.junit.jupiter.api.Assertions.assertThrows;

import com.shiyu.ai.iam.implementation.request.UserRequest;
import com.shiyu.ai.iam.implementation.service.impl.UserServiceImpl;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;

/**
 * 验证 UserService 创建、更新用户时先校验目标租户存在，缺失则不落库直接拒绝。
 */
class UserServiceTenantGuardTest {

    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(7L), new UserId(11L), false);

    @Test
    void createRejectsMissingTargetTenantBeforePersistence() {
        UserServiceImpl service = new UserServiceImpl(null, null, null, null, null, null, null);
        assertThrows(
                IllegalArgumentException.class,
                () -> service.createUser(ACTOR, new UserRequest(), null, null));
    }

    @Test
    void updateRejectsMissingTargetTenantBeforePersistence() {
        UserServiceImpl service = new UserServiceImpl(null, null, null, null, null, null, null);
        assertThrows(
                IllegalArgumentException.class,
                () -> service.updateUser(ACTOR, 42L, new UserRequest(), null, null));
    }
}
