package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.SubjectBO;
import com.shiyu.ai.education.implementation.persistence.dataobject.SubjectDO;
import com.shiyu.ai.education.implementation.persistence.mapper.CourseMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.ExamMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.QuestionMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.ResourceMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.SubjectMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.TextbookMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 学科字典的仓储实现，读写 edu_subject 并在 SubjectBO/SubjectDO 间转换。
 * 查询均限定 tenant_id：按 id 或学科编码 code 取单条、按学段 grade_level 取列表、
 * 按 id 倒序分页或取全量；更新与删除以 tenant_id + id 为条件。
 * 写入统一经 EducationWriteGuard 校验影响行数，零行即抛 IllegalStateException。
 */
@Component
public class SubjectRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository.SubjectRepository {

    /**
     * edu_subject 表的数据访问 Mapper。
     */
    @Resource private SubjectMapper subjectMapper;

    /** 引用学科编码的课程表 Mapper，仅供删除前引用校验。 */
    @Resource private CourseMapper courseMapper;
    /** 引用学科编码的教材表 Mapper，仅供删除前引用校验。 */
    @Resource private TextbookMapper textbookMapper;
    /** 引用学科编码的题目表 Mapper，仅供删除前引用校验。 */
    @Resource private QuestionMapper questionMapper;
    /** 引用学科编码的资源表 Mapper，仅供删除前引用校验。 */
    @Resource private ResourceMapper resourceMapper;
    /** 引用学科编码的考试表 Mapper，仅供删除前引用校验。 */
    @Resource private ExamMapper examMapper;

    public SubjectBO selectById(TenantId tenantId, Long id) {
        return MapstructUtils.convert(
                subjectMapper.selectOneByQuery(
                        QueryWrapper.create()
                                .eq(SubjectDO::getTenantId, tenantId.value())
                                .eq(SubjectDO::getId, id)),
                SubjectBO.class);
    }

    public SubjectBO selectByCode(TenantId tenantId, String code) {
        return MapstructUtils.convert(
                subjectMapper.selectOneByQuery(
                        QueryWrapper.create()
                                .eq(SubjectDO::getTenantId, tenantId.value())
                                .eq(SubjectDO::getCode, code)),
                SubjectBO.class);
    }

    public PageData<SubjectBO> selectPage(TenantId tenantId, int pageNum, int pageSize) {
        com.mybatisflex.core.paginate.Page<SubjectDO> page =
                subjectMapper.paginate(
                        pageNum,
                        pageSize,
                        QueryWrapper.create()
                                .eq(SubjectDO::getTenantId, tenantId.value())
                                .orderBy("id", false));
        return new PageData<>(
                MapstructUtils.convert(page.getRecords(), SubjectBO.class), page.getTotalRow());
    }

    public List<SubjectBO> selectByGradeLevel(TenantId tenantId, String gradeLevel) {
        return MapstructUtils.convert(
                subjectMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq(SubjectDO::getTenantId, tenantId.value())
                                .eq("grade_level", gradeLevel)),
                SubjectBO.class);
    }

    public List<SubjectBO> selectAll(TenantId tenantId) {
        return MapstructUtils.convert(
                subjectMapper.selectListByQuery(
                        QueryWrapper.create().eq(SubjectDO::getTenantId, tenantId.value())),
                SubjectBO.class);
    }

    public int insert(TenantId tenantId, SubjectBO entity) {
        SubjectDO dataObj = MapstructUtils.convert(entity, SubjectDO.class);
        dataObj.setTenantId(tenantId.value());
        int rows = EducationWriteGuard.require(subjectMapper.insert(dataObj), "insert subject");
        entity.setId(dataObj.getId());
        return rows;
    }

    public int update(TenantId tenantId, SubjectBO entity) {
        SubjectDO dataObj = MapstructUtils.convert(entity, SubjectDO.class);
        dataObj.setTenantId(tenantId.value());
        return EducationWriteGuard.require(
                subjectMapper.updateByQuery(
                        dataObj,
                        QueryWrapper.create()
                                .eq(SubjectDO::getTenantId, tenantId.value())
                                .eq(SubjectDO::getId, entity.getId())),
                "update subject");
    }

    public int deleteById(TenantId tenantId, Long id) {
        return EducationWriteGuard.require(
                subjectMapper.deleteByQuery(
                        QueryWrapper.create()
                                .eq(SubjectDO::getTenantId, tenantId.value())
                                .eq(SubjectDO::getId, id)),
                "delete subject");
    }

    public boolean existsReferencesByCode(TenantId tenantId, String code) {
        return courseMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("subject_code", code))
                        > 0
                || textbookMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("subject_code", code))
                        > 0
                || questionMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("subject_code", code))
                        > 0
                || resourceMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("subject_code", code))
                        > 0
                || examMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("subject_code", code))
                        > 0;
    }
}
