package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.WrongQuestionBO;
import com.shiyu.ai.education.implementation.persistence.dataobject.WrongQuestionDO;
import com.shiyu.ai.education.implementation.persistence.mapper.WrongQuestionMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 错题本的仓储实现，读写 edu_wrong_question 并在 WrongQuestionBO/WrongQuestionDO 间转换。
 * 查询均限定 tenant_id：按 id 取单条、按学生取全部、按学生+题目取单条（判重与更新连续答对次数用，连续答对上限 2、答错清零）；
 * 更新与删除以 tenant_id + id 为条件。
 * 写入统一经 EducationWriteGuard 校验影响行数，零行即抛 IllegalStateException。
 */
@Component
public class WrongQuestionRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository
                .WrongQuestionRepository {

    /**
     * edu_wrong_question 表的数据访问 Mapper。
     */
    @Resource private WrongQuestionMapper wrongQuestionMapper;

    public WrongQuestionBO selectById(TenantId tenantId, Long id) {
        return MapstructUtils.convert(
                wrongQuestionMapper.selectOneByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("id", id)),
                WrongQuestionBO.class);
    }

    public List<WrongQuestionBO> selectByStudentId(TenantId tenantId, Long studentId) {
        return MapstructUtils.convert(
                wrongQuestionMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("student_id", studentId)),
                WrongQuestionBO.class);
    }

    public WrongQuestionBO selectByStudentAndQuestion(
            TenantId tenantId, Long studentId, Long questionId) {
        return MapstructUtils.convert(
                wrongQuestionMapper.selectOneByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("student_id", studentId)
                                .eq("question_id", questionId)),
                WrongQuestionBO.class);
    }

    public int insert(TenantId tenantId, WrongQuestionBO entity) {
        WrongQuestionDO dataObj = MapstructUtils.convert(entity, WrongQuestionDO.class);
        dataObj.setTenantId(tenantId.value());
        int rows =
                EducationWriteGuard.require(
                        wrongQuestionMapper.insert(dataObj), "insert wrong question");
        entity.setId(dataObj.getId());
        return rows;
    }

    public int update(TenantId tenantId, WrongQuestionBO entity) {
        WrongQuestionDO dataObj = MapstructUtils.convert(entity, WrongQuestionDO.class);
        dataObj.setTenantId(tenantId.value());
        return EducationWriteGuard.require(
                wrongQuestionMapper.updateByQuery(
                        dataObj,
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("id", entity.getId())),
                "update wrong question");
    }

    public int deleteById(TenantId tenantId, Long id) {
        return EducationWriteGuard.require(
                wrongQuestionMapper.deleteByQuery(
                        QueryWrapper.create().eq("tenant_id", tenantId.value()).eq("id", id)),
                "delete wrong question");
    }
}
