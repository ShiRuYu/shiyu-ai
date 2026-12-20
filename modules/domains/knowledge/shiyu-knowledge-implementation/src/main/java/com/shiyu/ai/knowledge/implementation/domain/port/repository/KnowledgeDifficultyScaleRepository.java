package com.shiyu.ai.knowledge.implementation.domain.port.repository;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDifficultyScaleBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDifficultyScaleLevelBO;

import java.util.List;

/**
 * 难度量表仓储端口：只读地按标识取量表及其级别，
 * 仅返回启用（status=1）且未删除的行。
 */
public interface KnowledgeDifficultyScaleRepository {
    /**
     * 按标识读取租户内一张启用且未删除的难度量表。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param scaleId 量表标识
     * @return 难度量表；不存在、已删除或已停用时返回 null
     */
    KnowledgeDifficultyScaleBO findScale(TenantId tenantId, Long scaleId);

    /**
     * 读取一张量表的全部启用且未删除级别，按级别数值升序。
     *
     * @param tenantId 租户标识，所有查询与写入都限定在该租户内
     * @param scaleId 量表标识
     * @return 级别列表；量表无级别时返回空列表
     */
    List<KnowledgeDifficultyScaleLevelBO> findLevels(TenantId tenantId, Long scaleId);
}
