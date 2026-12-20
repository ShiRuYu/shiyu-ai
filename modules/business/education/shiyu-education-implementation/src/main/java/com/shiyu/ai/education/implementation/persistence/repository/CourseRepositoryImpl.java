package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.CourseBO;
import com.shiyu.ai.education.implementation.persistence.dataobject.CourseDO;
import com.shiyu.ai.education.implementation.persistence.mapper.CourseMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 课程的仓储实现，读写 edu_course 并在 CourseBO/CourseDO 间转换。
 * 按 id 查询额外要求 del_flag=0；目录分页 selectCatalogPage 只返回 status=1 且未删除的课程，
 * subjectCode/grade 非空时才追加过滤，按 id 倒序分页；普通分页与按学科/年级/全量查询
 * 只限定 tenant_id。更新与删除以 tenant_id + id 为条件。
 * 写入统一经 EducationWriteGuard 校验影响行数，零行即抛 IllegalStateException。
 */
@Component
public class CourseRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository.CourseRepository {

    /**
     * edu_course 表的数据访问 Mapper。
     */
    @Resource private CourseMapper courseMapper;

    public CourseBO selectById(TenantId tenantId, Long id) {
        return MapstructUtils.convert(
                courseMapper.selectOneByQuery(
                        QueryWrapper.create()
                                .eq(CourseDO::getTenantId, tenantId.value())
                                .eq(CourseDO::getId, id)
                                .eq("del_flag", 0)),
                CourseBO.class);
    }

    public PageData<CourseBO> selectPage(TenantId tenantId, int pageNum, int pageSize) {
        com.mybatisflex.core.paginate.Page<CourseDO> page =
                courseMapper.paginate(
                        pageNum,
                        pageSize,
                        QueryWrapper.create()
                                .eq(CourseDO::getTenantId, tenantId.value())
                                .orderBy("id", false));
        return new PageData<>(
                MapstructUtils.convert(page.getRecords(), CourseBO.class), page.getTotalRow());
    }

    @Override
    public PageData<CourseBO> selectCatalogPage(TenantId tenantId, String subjectCode,
            Integer grade, int pageNum, int pageSize) {
        QueryWrapper query = QueryWrapper.create()
                .eq("tenant_id", tenantId.value())
                .eq("status", 1)
                .eq("del_flag", 0)
                .orderBy("id", false);
        if (subjectCode != null && !subjectCode.isBlank()) {
            query.eq("subject_code", subjectCode);
        }
        if (grade != null) query.eq("grade", grade);
        var page = courseMapper.paginate(pageNum, pageSize, query);
        return new PageData<>(MapstructUtils.convert(page.getRecords(), CourseBO.class),
                page.getTotalRow());
    }

    public List<CourseBO> selectBySubjectCode(TenantId tenantId, String subjectCode) {
        return MapstructUtils.convert(
                courseMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq(CourseDO::getTenantId, tenantId.value())
                                .eq("subject_code", subjectCode)),
                CourseBO.class);
    }

    public List<CourseBO> selectByGrade(TenantId tenantId, Integer grade) {
        return MapstructUtils.convert(
                courseMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq(CourseDO::getTenantId, tenantId.value())
                                .eq("grade", grade)),
                CourseBO.class);
    }

    public List<CourseBO> selectAll(TenantId tenantId) {
        return MapstructUtils.convert(
                courseMapper.selectListByQuery(
                        QueryWrapper.create().eq(CourseDO::getTenantId, tenantId.value())),
                CourseBO.class);
    }

    public int insert(TenantId tenantId, CourseBO entity) {
        CourseDO dataObj = MapstructUtils.convert(entity, CourseDO.class);
        dataObj.setTenantId(tenantId.value());
        dataObj.setDelFlag(0);
        int rows = EducationWriteGuard.require(courseMapper.insert(dataObj), "insert course");
        entity.setId(dataObj.getId());
        return rows;
    }

    public int update(TenantId tenantId, CourseBO entity) {
        CourseDO dataObj = MapstructUtils.convert(entity, CourseDO.class);
        dataObj.setTenantId(tenantId.value());
        return EducationWriteGuard.require(
                courseMapper.updateByQuery(
                        dataObj,
                        QueryWrapper.create()
                                .eq(CourseDO::getTenantId, tenantId.value())
                                .eq(CourseDO::getId, entity.getId())),
                "update course");
    }

    public int deleteById(TenantId tenantId, Long id) {
        return EducationWriteGuard.require(
                courseMapper.deleteByQuery(
                        QueryWrapper.create()
                                .eq(CourseDO::getTenantId, tenantId.value())
                                .eq(CourseDO::getId, id)),
                "delete course");
    }
}
