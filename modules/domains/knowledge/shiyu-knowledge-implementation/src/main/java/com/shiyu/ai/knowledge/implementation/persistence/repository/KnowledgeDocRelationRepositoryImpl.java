package com.shiyu.ai.knowledge.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocRelationBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocRelationRepository;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeDocRelationDO;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeDocRelationMapper;

import jakarta.annotation.Resource;


import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 文档-知识点关联仓储实现：按租户与空间批量插入、按文档或知识点查询/删除关联，并为 space_id 为空的历史关联回填默认空间。
 */
@Component
public class KnowledgeDocRelationRepositoryImpl implements KnowledgeDocRelationRepository {
    /**
     * knowledge_doc_relation 映射器。
     */
    @Resource private KnowledgeDocRelationMapper mapper;

    @Override
    public void insertBatch(TenantId tenantId, List<KnowledgeDocRelationBO> relations) {
        relations.forEach(relation -> relation.setTenantId(tenantId.value()));
        mapper.insertBatch(MapstructUtils.convert(relations, KnowledgeDocRelationDO.class));
    }

    /**
     * 删除指定租户、空间下某知识点的全部未删除文档关联。
     *
     * @param tenantId 记录所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 知识空间标识
     * @param id 知识点标识
     */
    @Override
    public void deleteByKnowledgeId(TenantId tenantId, Long spaceId, Long id) {
        mapper.deleteByQuery(
                base(tenantId)
                        .eq(KnowledgeDocRelationDO::getSpaceId, spaceId)
                        .eq(KnowledgeDocRelationDO::getKnowledgeId, id));
    }

    /**
     * 查询指定租户、空间下某文档的全部未删除文档-知识点关联（无排序）。
     *
     * @param tenantId 记录所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 知识空间标识
     * @param id 文档标识
     * @return 关联列表；无匹配时返回空列表
     */
    @Override
    public List<KnowledgeDocRelationBO> selectByDocId(TenantId tenantId, Long spaceId, Long id) {
        return convert(
                mapper.selectListByQuery(
                        base(tenantId)
                                .eq(KnowledgeDocRelationDO::getSpaceId, spaceId)
                                .eq(KnowledgeDocRelationDO::getDocId, id)));
    }

    /**
     * 查询指定租户、空间下某知识点的全部未删除文档-知识点关联（无排序）。
     *
     * @param tenantId 记录所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 知识空间标识
     * @param id 知识点标识
     * @return 关联列表；无匹配时返回空列表
     */
    @Override
    public List<KnowledgeDocRelationBO> selectByKnowledgeId(
            TenantId tenantId, Long spaceId, Long id) {
        return convert(
                mapper.selectListByQuery(
                        base(tenantId)
                                .eq(KnowledgeDocRelationDO::getSpaceId, spaceId)
                                .eq(KnowledgeDocRelationDO::getKnowledgeId, id)));
    }

    /**
     * 删除指定租户、空间下某文档的全部未删除文档-知识点关联。
     *
     * @param tenantId 记录所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 知识空间标识
     * @param id 文档标识
     */
    @Override
    public void deleteByDocId(TenantId tenantId, Long spaceId, Long id) {
        mapper.deleteByQuery(
                base(tenantId)
                        .eq(KnowledgeDocRelationDO::getSpaceId, spaceId)
                        .eq(KnowledgeDocRelationDO::getDocId, id));
    }

    /**
     * 为该租户 space_id 为空的未删除关联逐条回填默认空间。
     *
     * @param tenantId 记录所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 要回填的默认知识空间标识
     */
    @Override
    public void assignDefaultSpace(TenantId tenantId, Long spaceId) {
        List<KnowledgeDocRelationDO> records =
                mapper.selectListByQuery(base(tenantId).isNull(KnowledgeDocRelationDO::getSpaceId));
        for (KnowledgeDocRelationDO record : records) {
            record.setSpaceId(spaceId);
            mapper.update(record);
        }
    }

    private QueryWrapper base(TenantId tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId must not be null");
        return QueryWrapper.create()
                .eq(KnowledgeDocRelationDO::getTenantId, tenantId.value())
                .eq(KnowledgeDocRelationDO::getDelFlag, 0);
    }

    private List<KnowledgeDocRelationBO> convert(List<KnowledgeDocRelationDO> records) {
        return MapstructUtils.convert(records, KnowledgeDocRelationBO.class);
    }
}
