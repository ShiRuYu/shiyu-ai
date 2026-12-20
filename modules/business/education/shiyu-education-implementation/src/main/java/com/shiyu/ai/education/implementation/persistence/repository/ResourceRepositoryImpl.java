package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.ResourceBO;
import com.shiyu.ai.education.implementation.persistence.dataobject.ResourceDO;
import com.shiyu.ai.education.implementation.persistence.mapper.ResourceKnowledgeMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.ResourceMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 学习资源的仓储实现，读写 edu_resource 并在 ResourceBO/ResourceDO 间转换。
 * 按学科、按类型、分页与全量查询只返回 status=1 的资源（分页按 id 升序），
 * 按 id 查询不查 status；更新与删除以 tenant_id + id 为条件，删除资源时另经资源-知识点关联 Mapper 级联清理关联。
 * 写入统一经 EducationWriteGuard 校验影响行数，零行即抛 IllegalStateException。
 */
@Component
public class ResourceRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository.ResourceRepository {

    /**
     * edu_resource 表的数据访问 Mapper。
     */
    @Resource private ResourceMapper resourceMapper;

    /** edu_resource_knowledge 表的数据访问 Mapper，供删除资源时级联清理关联。 */
    @Resource private ResourceKnowledgeMapper resourceKnowledgeMapper;

    public ResourceBO selectById(TenantId tenantId, Long id) {
        return MapstructUtils.convert(
                resourceMapper.selectOneByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("id", id)),
                ResourceBO.class);
    }

    public List<ResourceBO> selectBySubjectCode(TenantId tenantId, String subjectCode) {
        return MapstructUtils.convert(
                resourceMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("subject_code", subjectCode)
                                .eq("status", 1)),
                ResourceBO.class);
    }

    public List<ResourceBO> selectByType(TenantId tenantId, String type) {
        return MapstructUtils.convert(
                resourceMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("type", type)
                                .eq("status", 1)),
                ResourceBO.class);
    }

    public PageData<ResourceBO> selectPage(TenantId tenantId, int pageNum, int pageSize) {
        com.mybatisflex.core.paginate.Page<ResourceDO> page =
                resourceMapper.paginate(
                        pageNum,
                        pageSize,
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("status", 1)
                                .orderBy("id"));
        return new PageData<>(
                MapstructUtils.convert(page.getRecords(), ResourceBO.class), page.getTotalRow());
    }

    public List<ResourceBO> selectAll(TenantId tenantId) {
        return MapstructUtils.convert(
                resourceMapper.selectListByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("status", 1)),
                ResourceBO.class);
    }

    public int insert(TenantId tenantId, ResourceBO entity) {
        ResourceDO dataObj = MapstructUtils.convert(entity, ResourceDO.class);
        dataObj.setTenantId(tenantId.value());
        int rows = EducationWriteGuard.require(resourceMapper.insert(dataObj), "insert resource");
        entity.setId(dataObj.getId());
        return rows;
    }

    public int update(TenantId tenantId, ResourceBO entity) {
        ResourceDO dataObj = MapstructUtils.convert(entity, ResourceDO.class);
        dataObj.setTenantId(tenantId.value());
        return EducationWriteGuard.require(
                resourceMapper.updateByQuery(
                        dataObj,
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("id", entity.getId())),
                "update resource");
    }

    public int deleteById(TenantId tenantId, Long id) {
        return EducationWriteGuard.require(
                resourceMapper.deleteByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("id", id)),
                "delete resource");
    }

    public void deleteKnowledgeLinksByResourceId(TenantId tenantId, Long id) {
        resourceKnowledgeMapper.deleteByQuery(
                QueryWrapper.create()
                        .eq("tenant_id", tenantId.value())
                        .eq("resource_id", id));
    }
}
