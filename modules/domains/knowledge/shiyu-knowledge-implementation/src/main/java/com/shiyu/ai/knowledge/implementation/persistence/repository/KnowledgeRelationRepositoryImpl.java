package com.shiyu.ai.knowledge.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.RelationType;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeRelationBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRelationRepository;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeRelationDO;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeRelationMapper;

import jakarta.annotation.Resource;


import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 知识点关系仓储实现：按租户与空间查询、删除未删除关系（可按源、目标、类型过滤），并为 space_id 为空的历史关系回填默认空间。
 */
@Component
public class KnowledgeRelationRepositoryImpl implements KnowledgeRelationRepository {
    /**
     * 知识点关系映射器。
     */
    @Resource private KnowledgeRelationMapper relationMapper;

    @Override
    public List<KnowledgeRelationBO> findBySourceId(
            TenantId tenantId, Long spaceId, Long sourceId) {
        return convert(
                relationMapper.selectListByQuery(
                        base(tenantId)
                                .eq(KnowledgeRelationDO::getSpaceId, spaceId)
                                .eq(KnowledgeRelationDO::getSourceId, sourceId)));
    }

    /**
     * 查询指定租户、空间下以该知识点为目标的全部未删除关系（无排序）。
     *
     * @param tenantId 关系所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 知识空间标识
     * @param targetId 目标知识点标识
     * @return 关系列表；无匹配时返回空列表
     */
    @Override
    public List<KnowledgeRelationBO> findByTargetId(
            TenantId tenantId, Long spaceId, Long targetId) {
        return convert(
                relationMapper.selectListByQuery(
                        base(tenantId)
                                .eq(KnowledgeRelationDO::getSpaceId, spaceId)
                                .eq(KnowledgeRelationDO::getTargetId, targetId)));
    }

    /**
     * 按租户、知识空间、源知识点和关系类型编码查询未删除的关系。
     *
     * @param tenantId 关系所属租户标识
     * @param spaceId 知识空间标识
     * @param sourceId 源知识点标识
     * @param type 关系类型枚举，以其编码匹配持久化的关系类型列
     * @return 匹配的关系列表；没有匹配项时返回空列表
     */
    @Override
    public List<KnowledgeRelationBO> findBySourceIdAndType(
            TenantId tenantId, Long spaceId, Long sourceId, RelationType type) {
        return convert(
                relationMapper.selectListByQuery(
                        base(tenantId)
                                .eq(KnowledgeRelationDO::getSpaceId, spaceId)
                                .eq(KnowledgeRelationDO::getSourceId, sourceId)
                                .eq(KnowledgeRelationDO::getRelationType, type.code())));
    }

    /**
     * 按租户、知识空间、目标知识点和关系类型编码查询未删除的关系。
     *
     * @param tenantId 关系所属租户标识
     * @param spaceId 知识空间标识
     * @param targetId 目标知识点标识
     * @param type 关系类型枚举，以其编码匹配持久化的关系类型列
     * @return 匹配的关系列表；没有匹配项时返回空列表
     */
    @Override
    public List<KnowledgeRelationBO> findByTargetIdAndType(
            TenantId tenantId, Long spaceId, Long targetId, RelationType type) {
        return convert(
                relationMapper.selectListByQuery(
                        base(tenantId)
                                .eq(KnowledgeRelationDO::getSpaceId, spaceId)
                                .eq(KnowledgeRelationDO::getTargetId, targetId)
                                .eq(KnowledgeRelationDO::getRelationType, type.code())));
    }

    /**
     * 插入知识点关系：将租户标识写入 BO 与 DO（不回填自增标识）。
     *
     * @param tenantId 关系所属租户标识
     * @param bo 待插入关系
     * @return 插入影响行数
     */
    @Override
    public int insert(TenantId tenantId, KnowledgeRelationBO bo) {
        bo.setTenantId(tenantId.value());
        KnowledgeRelationDO data = MapstructUtils.convert(bo, KnowledgeRelationDO.class);
        data.setTenantId(tenantId.value());
        return relationMapper.insert(data);
    }

    /**
     * 按租户、知识空间、源与目标知识点及关系类型编码删除关系行。
     *
     * @param tenantId 关系所属租户标识
     * @param spaceId 知识空间标识
     * @param sourceId 源知识点标识
     * @param targetId 目标知识点标识
     * @param type 要删除的关系类型枚举，以其编码匹配持久化的关系类型列
     * @return 实际删除的关系行数；关系不存在时返回 0
     */
    @Override
    public int deleteBySourceAndTargetAndType(
            TenantId tenantId, Long spaceId, Long sourceId, Long targetId, RelationType type) {
        return relationMapper.deleteByQuery(
                base(tenantId)
                        .eq(KnowledgeRelationDO::getSpaceId, spaceId)
                        .eq(KnowledgeRelationDO::getSourceId, sourceId)
                        .eq(KnowledgeRelationDO::getTargetId, targetId)
                        .eq(KnowledgeRelationDO::getRelationType, type.code()));
    }

    /**
     * 分两次删除指定租户、空间下以该知识点为源、为目标的未删除关系。
     *
     * @param tenantId 关系所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 知识空间标识
     * @param knowledgeId 知识点标识
     * @return 两次删除影响行数之和；无匹配时返回 0
     */
    @Override
    public int deleteBySourceIdOrTargetId(TenantId tenantId, Long spaceId, Long knowledgeId) {
        int count =
                relationMapper.deleteByQuery(
                        base(tenantId)
                                .eq(KnowledgeRelationDO::getSpaceId, spaceId)
                                .eq(KnowledgeRelationDO::getSourceId, knowledgeId));
        count +=
                relationMapper.deleteByQuery(
                        base(tenantId)
                                .eq(KnowledgeRelationDO::getSpaceId, spaceId)
                                .eq(KnowledgeRelationDO::getTargetId, knowledgeId));
        return count;
    }

    /**
     * 查询指定租户、空间下全部未删除知识点关系（无排序）。
     *
     * @param tenantId 关系所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 知识空间标识
     * @return 关系列表；无匹配时返回空列表
     */
    @Override
    public List<KnowledgeRelationBO> findBySpace(TenantId tenantId, Long spaceId) {
        return convert(
                relationMapper.selectListByQuery(
                        base(tenantId).eq(KnowledgeRelationDO::getSpaceId, spaceId)));
    }

    /**
     * 按租户、知识空间、源与目标知识点及关系类型编码统计未删除关系是否存在。
     *
     * @param tenantId 关系所属租户标识
     * @param spaceId 知识空间标识
     * @param sourceId 源知识点标识
     * @param targetId 目标知识点标识
     * @param type 关系类型枚举，以其编码匹配持久化的关系类型列
     * @return 匹配行数大于 0 时返回 {@code true}，否则返回 {@code false}
     */
    @Override
    public boolean exists(
            TenantId tenantId, Long spaceId, Long sourceId, Long targetId, RelationType type) {
        return relationMapper.selectCountByQuery(
                        base(tenantId)
                                .eq(KnowledgeRelationDO::getSpaceId, spaceId)
                                .eq(KnowledgeRelationDO::getSourceId, sourceId)
                                .eq(KnowledgeRelationDO::getTargetId, targetId)
                                .eq(KnowledgeRelationDO::getRelationType, type.code()))
                > 0;
    }

    /**
     * 为该租户 space_id 为空的未删除关系逐条回填默认空间。
     *
     * @param tenantId 关系所属租户标识，为 null 时抛 IllegalArgumentException
     * @param spaceId 要回填的默认知识空间标识
     */
    @Override
    public void assignDefaultSpace(TenantId tenantId, Long spaceId) {
        List<KnowledgeRelationDO> records =
                relationMapper.selectListByQuery(
                        base(tenantId).isNull(KnowledgeRelationDO::getSpaceId));
        for (KnowledgeRelationDO record : records) {
            record.setSpaceId(spaceId);
            relationMapper.update(record);
        }
    }

    private QueryWrapper base(TenantId tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId must not be null");
        return QueryWrapper.create()
                .eq(KnowledgeRelationDO::getTenantId, tenantId.value())
                .eq(KnowledgeRelationDO::getDelFlag, 0);
    }

    private List<KnowledgeRelationBO> convert(List<KnowledgeRelationDO> records) {
        return MapstructUtils.convert(records, KnowledgeRelationBO.class);
    }
}
