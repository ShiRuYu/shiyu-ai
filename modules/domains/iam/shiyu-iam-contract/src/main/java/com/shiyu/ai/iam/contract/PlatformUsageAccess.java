package com.shiyu.ai.iam.contract;

import com.shiyu.ai.kernel.context.ActorContext;

/**
 * 平台用量读取的准入契约：供用量统计等跨域调用方判断当前 Actor 能否查看全平台数据。
 * <p>实现须同时校验默认租户与超级管理员身份，普通租户管理员不得借此跨租户读取用量。
 */
public interface PlatformUsageAccess {

    /**
     * 判断当前 Actor 是否满足平台用量入口的身份边界。
     *
     * @param actor 当前认证 Actor。
     * @return 满足默认租户超级管理员边界时返回 true。
     */
    boolean canReadPlatformUsage(ActorContext actor);
}
