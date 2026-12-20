package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.education.implementation.domain.model.ResourceBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 学习资源的存取端口：列表与分页只暴露启用（status=1）的资源，
 * 按主键查询不限 status，供管理端编辑禁用资源。
 */
public interface ResourceRepository {
    /**
     * 按主键取资源，不限 status，禁用资源也能查到以便编辑。
     *
     * @param tenantId 学习资源所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 学习资源主键。
     * @return 命中的学习资源；该租户下不存在时返回 null。
     */
    ResourceBO selectById(TenantId tenantId, Long id);

    /**
     * 列出某学科下启用的学习资源。
     *
     * @param tenantId 学习资源所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param subjectCode 学科编码。
     * @return 资源列表；该学科无启用资源时返回空列表。
     */
    List<ResourceBO> selectBySubjectCode(TenantId tenantId, String subjectCode);

    /**
     * 按资源类型列出启用的学习资源。
     *
     * @param tenantId 学习资源所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param type 资源类型编码，如 VIDEO、PDF。
     * @return 资源列表；该类型无启用资源时返回空列表。
     */
    List<ResourceBO> selectByType(TenantId tenantId, String type);

    /**
     * 分页列出启用的学习资源，按主键升序。
     *
     * @param tenantId 学习资源所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param pageNum 页码，从 1 开始。
     * @param pageSize 每页条数。
     * @return 当页学习资源列表与符合条件的总条数。
     */
    PageData<ResourceBO> selectPage(TenantId tenantId, int pageNum, int pageSize);

    /**
     * 列出该租户全部启用的学习资源，无排序约定。
     *
     * @param tenantId 学习资源所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @return 资源列表；无启用资源时返回空列表。
     */
    List<ResourceBO> selectAll(TenantId tenantId);

    /**
     * 新增一条学习资源记录，租户以 tenantId 为准写入。成功后把数据库生成的主键回填到 entity.id；影响 0 行时抛 IllegalStateException。
     *
     * @param tenantId 学习资源所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待新增的学习资源，主键无需预填。
     * @return 影响行数，正常为 1。
     */
    int insert(TenantId tenantId, ResourceBO entity);

    /**
     * 按租户与 entity.id 定位并更新学习资源字段。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 学习资源所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待更新的学习资源，id 必须指向已有记录。
     * @return 影响行数，正常为 1。
     */
    int update(TenantId tenantId, ResourceBO entity);

    /**
     * 删除该租户下 id 对应的学习资源。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 学习资源所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 待删除的学习资源主键。
     * @return 影响行数，正常为 1。
     */
    int deleteById(TenantId tenantId, Long id);

    /**
     * 删除该租户内该资源的全部资源-知识点关联，供删除资源时级联清理；本无关联时静默无操作。
     *
     * @param tenantId 资源所属租户，只删除该租户内的关联。
     * @param id 资源主键。
     */
    void deleteKnowledgeLinksByResourceId(TenantId tenantId, Long id);
}
