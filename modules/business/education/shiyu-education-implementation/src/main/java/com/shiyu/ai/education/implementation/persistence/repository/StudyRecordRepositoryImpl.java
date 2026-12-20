package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.StudyRecordBO;
import com.shiyu.ai.education.implementation.persistence.dataobject.StudyRecordDO;
import com.shiyu.ai.education.implementation.persistence.mapper.StudyRecordMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 学习记录的仓储实现，读写 edu_study_record 并在 StudyRecordBO/StudyRecordDO 间转换，只增不删。
 * 查询均限定 tenant_id，列表按 create_time 倒序；selectBySubmissionKey 以
 * 学生 + record_type=PRACTICE + submission_key 定位练习提交，做幂等判重；
 * claimAnalysis 以 analysis_applied=false 为条件原子地把标记置 true，
 * 返回影响行数供调用方判断是否抢到能力分析资格；existsBySubmissionKey 按租户 + 幂等键
 * 核查历史引用（如课程开课标记）。插入经 EducationWriteGuard 校验行数。
 */
@Component
public class StudyRecordRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository
                .StudyRecordRepository {

    /**
     * edu_study_record 表的数据访问 Mapper。
     */
    @Resource private StudyRecordMapper studyRecordMapper;

    public StudyRecordBO selectById(TenantId tenantId, Long id) {
        return MapstructUtils.convert(studyRecordMapper.selectOneByQuery(
                QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("id", id)),
                StudyRecordBO.class);
    }

    public int claimAnalysis(TenantId tenantId, Long studentId, Long id) {
        StudyRecordDO update = new StudyRecordDO();
        update.setAnalysisApplied(true);
        return studyRecordMapper.updateByQuery(update, QueryWrapper.create()
                .eq("tenant_id", tenantId.value()).eq("student_id", studentId)
                .eq("id", id).eq("record_type", "PRACTICE")
                .eq("analysis_applied", false));
    }

    public StudyRecordBO selectBySubmissionKey(TenantId tenantId, Long studentId, String key) {
        return MapstructUtils.convert(studyRecordMapper.selectOneByQuery(
                QueryWrapper.create().eq("tenant_id", tenantId.value())
                        .eq("student_id", studentId).eq("record_type", "PRACTICE")
                        .eq("submission_key", key)), StudyRecordBO.class);
    }

    public List<StudyRecordBO> selectByStudent(TenantId tenantId, Long studentId) {
        return MapstructUtils.convert(
                studyRecordMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("student_id", studentId)
                                .orderBy("create_time", false)),
                StudyRecordBO.class);
    }

    public List<StudyRecordBO> selectByStudentAndKnowledge(
            TenantId tenantId, Long studentId, Long knowledgeId) {
        return MapstructUtils.convert(
                studyRecordMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("student_id", studentId)
                                .eq("knowledge_id", knowledgeId)
                                .orderBy("create_time", false)),
                StudyRecordBO.class);
    }

    public int insert(TenantId tenantId, StudyRecordBO record) {
        StudyRecordDO dataObj = MapstructUtils.convert(record, StudyRecordDO.class);
        dataObj.setTenantId(tenantId.value());
        int rows =
                EducationWriteGuard.require(
                        studyRecordMapper.insert(dataObj), "insert study record");
        record.setId(dataObj.getId());
        return rows;
    }

    public boolean existsBySubmissionKey(TenantId tenantId, String key) {
        return studyRecordMapper.selectCountByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("submission_key", key))
                > 0;
    }
}
