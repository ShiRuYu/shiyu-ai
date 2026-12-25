package com.shiyu.ai.model.implementation.domain.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.vo.IdNameOptionVO;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.model.implementation.domain.model.AiModelBO;

import java.util.List;

/**
 * AI 模型仓储端口：所有读写都限定在给定租户内，默认模型以 isDefault=Y 标记。
 */
public interface AiModelRepository {
    /**
     * 分页查询未删除的模型，可按平台过滤，按 isDefault、sort 升序排列。
     *
     * @param tenantId 租户
     * @param platformId 平台 ID，null 表示不限平台
     * @param pageNo 页码，从 1 开始
     * @param pageSize 每页条数
     * @return total 为总数，items 为当前页模型
     */
    PageData<AiModelBO> selectPage(
            TenantId tenantId, Long platformId, Number pageNo, Number pageSize);

    /**
     * 查询某平台下未删除且启用的全部模型，按 isDefault、sort 升序排列。
     *
     * @param tenantId 租户
     * @param platformId 平台 ID
     * @return 模型列表，无匹配时为空列表
     */
    List<AiModelBO> selectByPlatformId(TenantId tenantId, Long platformId);

    /**
     * 按租户与 ID 查单个模型，不附加删除/状态过滤。
     *
     * @param tenantId 租户
     * @param id 模型 ID
     * @return 模型，不存在时为 null
     */
    AiModelBO selectById(TenantId tenantId, Long id);

    /**
     * 查询某平台未删除且启用的默认模型（isDefault=Y）。
     *
     * @param tenantId 租户
     * @param platformId 平台 ID
     * @return 默认模型，未配置时为 null
     */
    AiModelBO selectDefaultByPlatformId(TenantId tenantId, Long platformId);

    /**
     * 新增模型并回填自增 ID。
     *
     * @param tenantId 租户
     * @param bo 待保存的模型
     * @return 已回填 ID 的模型
     */
    AiModelBO create(TenantId tenantId, AiModelBO bo);

    /**
     * 按租户与 bo.id 更新模型字段。
     *
     * @param tenantId 租户
     * @param bo 含 ID 的模型新值
     * @return 更新后的模型
     */
    AiModelBO update(TenantId tenantId, AiModelBO bo);

    /**
     * 删除指定模型。
     *
     * @param tenantId 租户
     * @param id 模型 ID
     */
    void deleteById(TenantId tenantId, Long id);

    /**
     * 逐个删除指定模型。
     *
     * @param tenantId 租户
     * @param ids 模型 ID 列表
     */
    void deleteByIds(TenantId tenantId, List<Long> ids);

    /**
     * 查询未删除且启用的模型下拉选项，可按平台过滤，名称取 displayName、值取 modelName。
     *
     * @param tenantId 租户
     * @param platformId 平台 ID，null 表示不限平台
     * @return 模型选项列表
     */
    List<IdNameOptionVO> selectOptions(TenantId tenantId, Long platformId);

    /**
     * 把同平台除 excludeId 外的默认模型全部改为非默认（isDefault=N），用于维护每平台至多一个默认。
     *
     * @param tenantId 租户
     * @param platformId 平台 ID
     * @param excludeId 保留默认标记的模型 ID，null 表示全部清除
     */
    void clearDefaultExcept(TenantId tenantId, Long platformId, Long excludeId);
}
