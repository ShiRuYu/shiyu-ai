package com.shiyu.ai.knowledge.implementation.domain.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceMemberBO;

import java.util.Collection;
import java.util.List;

/**
 * 知识空间及其成员的持久化端口。
 */
public interface KnowledgeSpaceRepository {
    /** 按标识查询知识空间，不存在时返回 null。 */
    KnowledgeSpaceBO findSpace(TenantId tenantId, Long id);

    /** 按租户与标识查询知识空间，不存在或不属于该租户时返回 null。 */
    KnowledgeSpaceBO findSpaceByTenant(TenantId tenantId, Long id);

    /** 查询租户下全部启用中的知识空间。 */
    List<KnowledgeSpaceBO> findActiveSpacesByTenant(TenantId tenantId);

    /** 跨租户查询全部启用中的知识空间，供备份清单等系统级任务使用。 */
    List<KnowledgeSpaceBO> findAllActiveSpaces();

    /** 按租户与空间编码查询知识空间，不存在时返回 null。 */
    KnowledgeSpaceBO findSpaceByTenantAndCode(TenantId tenantId, String code);

    /** 跨租户分页查询知识空间，可按关键词过滤。 */
    PageData<KnowledgeSpaceBO> pageSpaces(int pageNum, int pageSize, String keyword);

    /** 跨租户分页查询知识空间，可按关键词过滤。 */
    PageData<KnowledgeSpaceBO> pageSpaces(
            int pageNum, int pageSize, String keyword, String domainCode);

    /** 分页查询租户下的知识空间，可按关键词与领域编码过滤。 */
    PageData<KnowledgeSpaceBO> pageSpacesByTenant(
            TenantId tenantId, int pageNum, int pageSize, String keyword, String domainCode);

    /**
     * 分页查询租户下限定空间集合内的知识空间，可按关键词与领域编码过滤；
     * 总条数为集合过滤后的计数。spaceIds 为 null 时不限定，空集合时返回空页。
     */
    PageData<KnowledgeSpaceBO> pageSpacesByTenant(
            TenantId tenantId,
            int pageNum,
            int pageSize,
            String keyword,
            String domainCode,
            Collection<Long> spaceIds);

    /**
     * 求用户在租户内可见的空间标识：TENANT 访问模式空间与用户/当前角色成员授权
     * （角色在 acceptedRoles 内）空间的并集，均限未删除。
     */
    List<Long> findVisibleSpaceIds(
            TenantId tenantId, Long userId, Long roleId, List<String> acceptedRoles);

    /** 插入知识空间并返回带生成标识的空间。 */
    KnowledgeSpaceBO insertSpace(TenantId tenantId, KnowledgeSpaceBO space);

    /** 更新知识空间。 */
    void updateSpace(TenantId tenantId, KnowledgeSpaceBO space);

    /** 删除租户下的指定知识空间。 */
    void deleteSpace(TenantId tenantId, Long id);

    /** 查询知识空间的成员列表。 */
    List<KnowledgeSpaceMemberBO> findMembers(TenantId tenantId, Long spaceId);

    /** 整体替换知识空间的成员列表。 */
    void replaceMembers(TenantId tenantId, Long spaceId, List<KnowledgeSpaceMemberBO> members);

    /** 判断主体是否为知识空间成员且角色在允许集合内。 */
    boolean hasMember(
            TenantId tenantId,
            Long spaceId,
            String principalType,
            Long principalId,
            List<String> acceptedRoles);
}
