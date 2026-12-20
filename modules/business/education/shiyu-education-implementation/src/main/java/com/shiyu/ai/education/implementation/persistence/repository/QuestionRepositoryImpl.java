package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.QuestionType;
import com.shiyu.ai.education.implementation.domain.model.QuestionBO;
import com.shiyu.ai.education.implementation.persistence.dataobject.QuestionDO;
import com.shiyu.ai.education.implementation.persistence.dataobject.QuestionKnowledgeDO;
import com.shiyu.ai.education.implementation.persistence.mapper.ExamQuestionMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.QuestionKnowledgeMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.QuestionMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.ReviewTaskMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.StudyRecordMapper;
import com.shiyu.ai.education.implementation.persistence.mapper.WrongQuestionMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 题库的仓储实现，读写 edu_question 并在 QuestionBO/QuestionDO 间转换，
 * 同时经 QuestionKnowledgeMapper 访问题目-知识点关联（删除题目时级联清理），并统计试卷组成、错题、学习记录、复习任务对题目的引用供删除校验。
 * 按知识点找题与取主知识点时，关联须 status=1 且 del_flag=0，主知识点按 weight 降序取首个；
 * 按 id/ids 查询要求题目 del_flag=0，按学科+年级/难度/题型/编码的查询只限定 tenant_id。
 * incrementUsedCount 先查后把 used_count 加一（空按 0 计），目标不存在直接抛异常。
 * 写入统一经 EducationWriteGuard 校验影响行数，零行即抛 IllegalStateException。
 */
@Component
public class QuestionRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository.QuestionRepository {

    /**
     * edu_question 表的数据访问 Mapper。
     */
    @Resource private QuestionMapper questionMapper;
    @Resource private QuestionKnowledgeMapper questionKnowledgeMapper;
    /** 引用题目的数据表 Mapper，仅供删除前引用校验。 */
    @Resource private ExamQuestionMapper examQuestionMapper;
    /** 引用题目的数据表 Mapper，仅供删除前引用校验。 */
    @Resource private WrongQuestionMapper wrongQuestionMapper;
    /** 引用题目的数据表 Mapper，仅供删除前引用校验。 */
    @Resource private StudyRecordMapper studyRecordMapper;
    /** 引用题目的数据表 Mapper，仅供删除前引用校验。 */
    @Resource private ReviewTaskMapper reviewTaskMapper;

    public Long primaryKnowledgeId(TenantId tenantId, Long questionId) {
        return questionKnowledgeMapper.selectListByQuery(QueryWrapper.create()
                .eq("tenant_id", tenantId.value()).eq("question_id", questionId)
                .eq("status", 1).eq("del_flag", 0)
                .orderBy("weight", false).orderBy("knowledge_id", true)).stream()
                .map(QuestionKnowledgeDO::getKnowledgeId).findFirst().orElse(null);
    }

    @Override
    public List<QuestionBO> selectByKnowledgeId(TenantId tenantId, Long knowledgeId) {
        if (knowledgeId == null) return List.of();
        List<Long> questionIds =
                questionKnowledgeMapper
                        .selectListByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("knowledge_id", knowledgeId)
                                        .eq("status", 1)
                                        .eq("del_flag", 0))
                        .stream()
                        .map(QuestionKnowledgeDO::getQuestionId)
                        .filter(id -> id != null)
                        .distinct()
                        .toList();
        if (questionIds.isEmpty()) return List.of();
        return MapstructUtils.convert(
                questionMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .in("id", questionIds)
                                .eq("del_flag", 0)),
                QuestionBO.class);
    }

    public QuestionBO selectById(TenantId tenantId, Long id) {
        return MapstructUtils.convert(
                questionMapper.selectOneByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("id", id)
                                .eq("del_flag", 0)),
                QuestionBO.class);
    }

    @Override
    public List<QuestionBO> selectByIds(TenantId tenantId, List<Long> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        return MapstructUtils.convert(
                questionMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .in("id", ids)
                                .eq("del_flag", 0)),
                QuestionBO.class);
    }

    public PageData<QuestionBO> selectPage(TenantId tenantId, int pageNum, int pageSize) {
        com.mybatisflex.core.paginate.Page<QuestionDO> page =
                questionMapper.paginate(
                        pageNum,
                        pageSize,
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .orderBy("id", false));
        return new PageData<>(
                MapstructUtils.convert(page.getRecords(), QuestionBO.class), page.getTotalRow());
    }

    public List<QuestionBO> selectBySubjectAndGrade(
            TenantId tenantId, String subjectCode, Integer grade) {
        QueryWrapper wrapper =
                QueryWrapper.create()
                        .eq("tenant_id", tenantId.value())
                        .eq("subject_code", subjectCode);
        if (grade != null) {
            wrapper.eq("grade", grade);
        }
        return MapstructUtils.convert(
                questionMapper.selectListByQuery(wrapper), QuestionBO.class);
    }

    public List<QuestionBO> selectByDifficulty(TenantId tenantId, Integer difficulty) {
        return MapstructUtils.convert(
                questionMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("difficulty", difficulty)),
                QuestionBO.class);
    }

    public List<QuestionBO> selectByType(TenantId tenantId, QuestionType type) {
        return MapstructUtils.convert(
                questionMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("type", type.getCode())),
                QuestionBO.class);
    }

    public QuestionBO selectByCode(TenantId tenantId, String code) {
        return MapstructUtils.convert(
                questionMapper.selectOneByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("code", code)),
                QuestionBO.class);
    }

    public void incrementUsedCount(TenantId tenantId, Long id) {
        QuestionDO dataObj =
                questionMapper.selectOneByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("id", id));
        if (dataObj == null) {
            throw new IllegalStateException("increment question usage target not found");
        }
        Long usedCount = dataObj.getUsedCount();
        dataObj.setUsedCount(usedCount != null ? usedCount + 1 : 1L);
        EducationWriteGuard.require(
                questionMapper.updateByQuery(
                        dataObj,
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("id", id)),
                "increment question usage");
    }

    public List<QuestionBO> selectAll(TenantId tenantId) {
        return MapstructUtils.convert(
                questionMapper.selectListByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value())),
                QuestionBO.class);
    }

    public int insert(TenantId tenantId, QuestionBO entity) {
        QuestionDO dataObj = MapstructUtils.convert(entity, QuestionDO.class);
        dataObj.setTenantId(tenantId.value());
        dataObj.setDelFlag(0);
        int rows = EducationWriteGuard.require(questionMapper.insert(dataObj), "insert question");
        entity.setId(dataObj.getId());
        return rows;
    }

    public int update(TenantId tenantId, QuestionBO entity) {
        QuestionDO dataObj = MapstructUtils.convert(entity, QuestionDO.class);
        dataObj.setTenantId(tenantId.value());
        return EducationWriteGuard.require(
                questionMapper.updateByQuery(
                        dataObj,
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("id", entity.getId())),
                "update question");
    }

    public int deleteById(TenantId tenantId, Long id) {
        return EducationWriteGuard.require(
                questionMapper.deleteByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("id", id)),
                "delete question");
    }

    public boolean existsReferences(TenantId tenantId, Long id) {
        return examQuestionMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("question_id", id))
                        > 0
                || wrongQuestionMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("question_id", id))
                        > 0
                || studyRecordMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("question_id", id))
                        > 0
                || reviewTaskMapper.selectCountByQuery(
                                QueryWrapper.create()
                                        .eq("tenant_id", tenantId.value())
                                        .eq("question_id", id))
                        > 0;
    }

    public void deleteKnowledgeLinksByQuestionId(TenantId tenantId, Long id) {
        questionKnowledgeMapper.deleteByQuery(
                QueryWrapper.create()
                        .eq("tenant_id", tenantId.value())
                        .eq("question_id", id));
    }
}
