package com.shiyu.ai.knowledge.implementation.application.service;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeAuditService;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeAuditLogBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRecordRepository;
import com.shiyu.ai.knowledge.implementation.web.response.KnowledgeAuditResponse;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

/**
 * 审计日志实现：把知识域变更动作（资源、动作、JSON 详情）按租户落库，并提供分页查询；不做空间权限校
 * 验，由调用方保证。
 */
@Service
@RequiredArgsConstructor
public class KnowledgeAuditServiceImpl implements KnowledgeAuditService {

    /**
     * 审计日志仓储，插入与分页查询。
     */
    private final KnowledgeRecordRepository repository;

    /**
     * 校验操作者含租户与用户后，组装审计记录（detail 转 JSON、状态置启用）并插入。
     *
     * @param actor 操作者上下文，提供租户标识
     * @param spaceId 知识空间标识，动作发生的空间，可为空
     * @param resourceType 资源类型代码，如 DOCUMENT、SPACE
     * @param resourceId 资源标识
     * @param action 动作代码，如 CREATE、PUBLISH、DELETE
     * @param detail 动作详情对象，序列化为 JSON 保存，为空时存空
     */
    @Override
    public void record(
            ActorContext actor,
            Long spaceId,
            String resourceType,
            Long resourceId,
            String action,
            Object detail) {
        requireActor(actor);
        KnowledgeAuditLogBO audit = new KnowledgeAuditLogBO();
        audit.setTenantId(actor.tenantId().value());
        audit.setSpaceId(spaceId);
        audit.setResourceType(resourceType);
        audit.setResourceId(resourceId);
        audit.setAction(action);
        audit.setDetailJson(detail == null ? null : JSONUtils.toJsonString(detail));
        audit.setStatus(1);
        audit.setDelFlag(0);
        repository.insertAudit(actor.tenantId(), audit);
    }

    /**
     * 校验操作者后按租户分页查审计日志，可按空间过滤，结果转响应对象。
     *
     * @param actor 操作者上下文，限定查询租户
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param spaceId 知识空间标识过滤条件，为空时查全租户
     * @return 当前页审计日志与总条数
     */
    @Override
    public PageData<KnowledgeAuditResponse> page(
            ActorContext actor, int pageNum, int pageSize, Long spaceId) {
        requireActor(actor);
        PageData<KnowledgeAuditLogBO> data =
                repository.pageAudit(
                        actor.tenantId(),
                        PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize),
                        spaceId);
        return new PageData<>(
                MapstructUtils.convert(data.getItems(), KnowledgeAuditResponse.class),
                data.getTotal());
    }

    private void requireActor(ActorContext actor) {
        if (actor == null || actor.tenantId() == null || actor.userId() == null) {
            throw new ServiceException("当前租户或用户上下文不存在");
        }
    }
}
