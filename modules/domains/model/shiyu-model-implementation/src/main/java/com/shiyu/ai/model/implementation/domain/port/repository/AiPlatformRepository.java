package com.shiyu.ai.model.implementation.domain.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.vo.IdNameOptionVO;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.model.implementation.domain.model.AiPlatformBO;

import java.util.List;

/**
 * AI 平台仓储端口：所有读写都限定在给定租户内，默认平台以 isDefault=Y 标记，apiKey 落库前加密、读出时解密。
 */
public interface AiPlatformRepository {
    /**
     * 分页查询未删除的平台，名称与编码支持模糊匹配，按 isDefault、id 升序排列。
     *
     * @param tenantId 租户
     * @param pageNo 页码，从 1 开始
     * @param pageSize 每页条数
     * @param name 名称关键字，null 表示不限
     * @param code 编码关键字，null 表示不限
     * @return total 为总数，items 为当前页平台（apiKey 已解密）
     */
    PageData<AiPlatformBO> selectPage(
            TenantId tenantId, Number pageNo, Number pageSize, String name, String code);

    /**
     * 查询未删除且启用的全部平台，按 isDefault 升序排列。
     *
     * @param tenantId 租户
     * @return 平台列表（apiKey 已解密），无匹配时为空列表
     */
    List<AiPlatformBO> selectAllEnabled(TenantId tenantId);

    /**
     * 按租户与 ID 查单个平台，不附加删除/状态过滤。
     *
     * @param tenantId 租户
     * @param id 平台 ID
     * @return 平台（apiKey 已解密），不存在时为 null
     */
    AiPlatformBO selectById(TenantId tenantId, Long id);

    /**
     * 按租户与编码查未删除的平台。
     *
     * @param tenantId 租户
     * @param code 平台编码
     * @return 平台（apiKey 已解密），不存在时为 null
     */
    AiPlatformBO selectByCode(TenantId tenantId, String code);

    /**
     * 查询未删除且启用的默认平台（isDefault=Y）。
     *
     * @param tenantId 租户
     * @return 默认平台（apiKey 已解密），未配置时为 null
     */
    AiPlatformBO selectDefault(TenantId tenantId);

    /**
     * 新增平台，apiKey 加密后落库并回填自增 ID。
     *
     * @param tenantId 租户
     * @param bo 待保存的平台
     * @return 已回填 ID 的平台
     */
    AiPlatformBO create(TenantId tenantId, AiPlatformBO bo);

    /**
     * 按租户与 bo.id 更新平台字段，apiKey 加密后落库。
     *
     * @param tenantId 租户
     * @param bo 含 ID 的平台新值
     * @return 更新后的平台
     */
    AiPlatformBO update(TenantId tenantId, AiPlatformBO bo);

    /**
     * 删除指定平台。
     *
     * @param tenantId 租户
     * @param id 平台 ID
     */
    void deleteById(TenantId tenantId, Long id);

    /**
     * 查询未删除且启用的平台下拉选项，含 ID、名称与编码，按 isDefault、id 升序排列。
     *
     * @param tenantId 租户
     * @return 平台选项列表
     */
    List<IdNameOptionVO> selectOptions(TenantId tenantId);

    /**
     * 把除 excludeId 外的默认平台全部改为非默认（isDefault=N），用于维护租户至多一个默认平台。
     *
     * @param tenantId 租户
     * @param excludeId 保留默认标记的平台 ID，null 表示全部清除
     */
    void clearDefaultExcept(TenantId tenantId, Long excludeId);
}
