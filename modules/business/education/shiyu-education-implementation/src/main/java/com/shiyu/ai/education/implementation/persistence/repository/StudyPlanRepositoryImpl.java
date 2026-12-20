package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.StudyPlanBO;
import com.shiyu.ai.education.implementation.persistence.dataobject.StudyPlanDO;
import com.shiyu.ai.education.implementation.persistence.mapper.StudyPlanMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 学习计划的仓储实现，读写 edu_study_plan 并在 StudyPlanBO/StudyPlanDO 间转换。
 * 查询均限定 tenant_id：按 id 取单条、按学生取全部（按 create_time 倒序）、
 * 取进行中计划（status=0）；更新与删除以 tenant_id + id 为条件。
 * 写入统一经 EducationWriteGuard 校验影响行数，零行即抛 IllegalStateException。
 */
@Component
public class StudyPlanRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository
                .StudyPlanRepository {

    /**
     * edu_study_plan 表的数据访问 Mapper。
     */
    @Resource private StudyPlanMapper studyPlanMapper;

    public StudyPlanBO selectById(TenantId tenantId, Long id) {
        return MapstructUtils.convert(
                studyPlanMapper.selectOneByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("id", id)),
                StudyPlanBO.class);
    }

    public List<StudyPlanBO> selectByStudentId(TenantId tenantId, Long studentId) {
        return MapstructUtils.convert(
                studyPlanMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("student_id", studentId)
                                .orderBy("create_time", false)),
                StudyPlanBO.class);
    }

    public List<StudyPlanBO> selectActiveByStudent(TenantId tenantId, Long studentId) {
        return MapstructUtils.convert(
                studyPlanMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("student_id", studentId)
                                .eq("status", 0)),
                StudyPlanBO.class);
    }

    public int insert(TenantId tenantId, StudyPlanBO entity) {
        StudyPlanDO dataObj = MapstructUtils.convert(entity, StudyPlanDO.class);
        dataObj.setTenantId(tenantId.value());
        int rows =
                EducationWriteGuard.require(studyPlanMapper.insert(dataObj), "insert study plan");
        entity.setId(dataObj.getId());
        return rows;
    }

    public int update(TenantId tenantId, StudyPlanBO entity) {
        StudyPlanDO dataObj = MapstructUtils.convert(entity, StudyPlanDO.class);
        dataObj.setTenantId(tenantId.value());
        return EducationWriteGuard.require(
                studyPlanMapper.updateByQuery(
                        dataObj,
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("id", entity.getId())),
                "update study plan");
    }

    public int deleteById(TenantId tenantId, Long id) {
        return EducationWriteGuard.require(
                studyPlanMapper.deleteByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("id", id)),
                "delete study plan");
    }
}
