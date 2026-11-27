package com.shiyu.ai.memory.implementation.domain.magma.service;

import com.shiyu.ai.memory.implementation.domain.magma.port.MemoryAccessPolicy;
import com.shiyu.ai.memory.implementation.domain.magma.port.MemoryAccessRequest;

/**
 * 默认记忆访问策略：同租户且同所有者放行，其余一律拒绝。
 *
 * <p>记忆没有共享/可见性语义：跨租户、跨所有者的读取默认都不放行，
 * 需要共享时由业务方提供自定义 {@link MemoryAccessPolicy} Bean 覆盖
 * （MagmaMemoryConfiguration 用 @ConditionalOnMissingBean 注册本类，
 * 已有自定义策略时不生效）。请求方主体类型为空时只比对主体标识——
 * Web 层只用用户标识认请求方，USER/STUDENT 是事件侧的区分，
 * 同一用户标识同时拥有两种主体；请求方主体标识为空（例如未指定
 * 主体的管理员调用）时拒绝。
 */
public class DefaultMemoryAccessPolicy implements MemoryAccessPolicy {

    @Override
    public boolean canRead(MemoryAccessRequest request) {
        if (request == null) {
            return false;
        }
        if (request.eventTenantId() == null
                || !request.eventTenantId().equals(request.requesterTenantId())) {
            return false;
        }
        if (request.requesterSubjectId() == null || request.requesterSubjectId().isBlank()) {
            return false;
        }
        if (!request.requesterSubjectId().equals(request.eventSubjectId())) {
            return false;
        }
        return request.requesterSubjectType() == null
                || request.requesterSubjectType().isBlank()
                || request.requesterSubjectType().equalsIgnoreCase(request.eventSubjectType());
    }
}
