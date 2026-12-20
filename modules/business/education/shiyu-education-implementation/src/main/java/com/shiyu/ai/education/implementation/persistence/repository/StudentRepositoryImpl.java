package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.StudentBO;
import com.shiyu.ai.education.implementation.persistence.dataobject.StudentDO;
import com.shiyu.ai.education.implementation.persistence.mapper.AbilityMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.AchievementMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.ExamAttemptMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.ReviewTaskMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.StudentMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.StudyPlanMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.StudyRecordMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.WrongQuestionMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 学生档案的仓储实现，读写 edu_student 并在 StudentBO/StudentDO 间转换。
 * 查询均限定 tenant_id，可按 id、按登录账号 user_id 取单条，或按 id 倒序分页；
 * lockForStudentWrite 经 StudentMapper 的 FOR UPDATE 锁定学生行，返回是否锁到记录；
 * 更新按主键整行更新（租户 id 由入参覆盖），删除以 tenant_id + id 为条件。
 * 写入统一经 EducationWriteGuard 校验影响行数，零行即抛 IllegalStateException。
 */
@Component
public class StudentRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository.StudentRepository {

    /**
     * edu_student 表的数据访问 Mapper。
     */
    @Resource private StudentMapper studentMapper;

    /** 学生学习数据表 Mapper，仅供删除前引用校验。 */
    @Resource private AbilityMapper abilityMapper;
    /** 学生学习数据表 Mapper，仅供删除前引用校验。 */
    @Resource private AchievementMapper achievementMapper;
    /** 学生学习数据表 Mapper，仅供删除前引用校验。 */
    @Resource private StudyRecordMapper studyRecordMapper;
    /** 学生学习数据表 Mapper，仅供删除前引用校验。 */
    @Resource private ReviewTaskMapper reviewTaskMapper;
    /** 学生学习数据表 Mapper，仅供删除前引用校验。 */
    @Resource private StudyPlanMapper studyPlanMapper;
    /** 学生学习数据表 Mapper，仅供删除前引用校验。 */
    @Resource private WrongQuestionMapper wrongQuestionMapper;
    /** 学生学习数据表 Mapper，仅供删除前引用校验。 */
    @Resource private ExamAttemptMapper examAttemptMapper;

    @Override
    public boolean lockForStudentWrite(TenantId tenantId, Long studentId) {
        return studentMapper.lockForStudentWrite(tenantId.value(), studentId) != null;
    }

    @Override
    public StudentBO selectById(TenantId tenantId, Long id) {
        return MapstructUtils.convert(
                studentMapper.selectOneByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("id", id)),
                StudentBO.class);
    }

    @Override
    public StudentBO selectByUserId(TenantId tenantId, Long userId) {
        return MapstructUtils.convert(
                studentMapper.selectOneByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("user_id", userId)),
                StudentBO.class);
    }

    @Override
    public PageData<StudentBO> selectPage(TenantId tenantId, int pageNum, int pageSize) {
        com.mybatisflex.core.paginate.Page<StudentDO> page =
                studentMapper.paginate(
                        pageNum,
                        pageSize,
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .orderBy("id", false));
        return new PageData<>(
                MapstructUtils.convert(page.getRecords(), StudentBO.class), page.getTotalRow());
    }

    @Override
    public List<StudentBO> selectAll(TenantId tenantId) {
        return MapstructUtils.convert(
                studentMapper.selectListByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value())),
                StudentBO.class);
    }

    @Override
    public int insert(TenantId tenantId, StudentBO entity) {
        StudentDO dataObj = MapstructUtils.convert(entity, StudentDO.class);
        dataObj.setTenantId(tenantId.value());
        int rows = EducationWriteGuard.require(studentMapper.insert(dataObj), "insert student");
        entity.setId(dataObj.getId());
        return rows;
    }

    @Override
    public int update(TenantId tenantId, StudentBO entity) {
        StudentDO dataObj = MapstructUtils.convert(entity, StudentDO.class);
        dataObj.setTenantId(tenantId.value());
        return EducationWriteGuard.require(studentMapper.update(dataObj), "update student");
    }

    @Override
    public int deleteById(TenantId tenantId, Long id) {
        return EducationWriteGuard.require(
                studentMapper.deleteByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("id", id)),
                "delete student");
    }

    public boolean existsReferences(TenantId tenantId, Long id) {
        return abilityMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("student_id", id))
                        > 0
                || achievementMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("student_id", id))
                        > 0
                || studyRecordMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("student_id", id))
                        > 0
                || reviewTaskMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("student_id", id))
                        > 0
                || studyPlanMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("student_id", id))
                        > 0
                || wrongQuestionMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("student_id", id))
                        > 0
                || examAttemptMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("student_id", id))
                        > 0;
    }
}
