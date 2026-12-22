package com.shiyu.ai.education.implementation.application.impl;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.application.ExamService;
import com.shiyu.ai.education.implementation.domain.model.ExamBO;
import com.shiyu.ai.education.implementation.domain.port.repository.ExamRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.ExamTakingRepository;
import com.shiyu.ai.education.implementation.web.dto.ExamResponse;
import com.shiyu.ai.education.implementation.web.request.ExamRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 考试档案的查询、分页、新增、更新与删除。
 * <p>新建考试状态固定为 0（草稿）；只有草稿可编辑与删除，更新或删除不存在的考试时抛异常。删除草稿时级联清理试卷组成，已有学生作答时拒绝删除。所有读写以 actor 的租户标识限定范围。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExamServiceImpl implements ExamService {

    /**
     * 考试仓储，按租户与主键、学科编码、教师读写考试并分页。
     */
    private final ExamRepository examRepository;

    /**
     * 试卷组成与作答仓储，删除草稿考试时清理组成并校验作答引用。
     */
    private final ExamTakingRepository examTakingRepository;

    /**
     * 按主键取单个考试。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param id 考试主键
     * @return 考试响应；不存在时为 null
     */
    @Override
    public ExamResponse getById(ActorContext actor, Long id) {
        ExamBO bo = examRepository.selectById(actor.tenantId(), id);
        return MapstructUtils.convert(bo, ExamResponse.class);
    }

    /**
     * 列出某学科编码下的全部考试。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param subjectCode 学科编码，精确匹配
     * @return 该学科的考试响应列表
     */
    @Override
    public List<ExamResponse> listBySubjectCode(ActorContext actor, String subjectCode) {
        List<ExamBO> boList = examRepository.selectBySubjectCode(actor.tenantId(), subjectCode);
        return MapstructUtils.convert(boList, ExamResponse.class);
    }

    /**
     * 列出某教师名下的全部考试。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param teacherId 教师主键
     * @return 该教师的考试响应列表
     */
    @Override
    public List<ExamResponse> listByTeacherId(ActorContext actor, Long teacherId) {
        List<ExamBO> boList = examRepository.selectByTeacherId(actor.tenantId(), teacherId);
        return MapstructUtils.convert(boList, ExamResponse.class);
    }

    /**
     * 分页列出本租户考试。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param pageNum 页码，原样传给仓储
     * @param pageSize 每页条数，原样传给仓储
     * @return 本页考试响应与总条数
     */
    @Override
    public PageData<ExamResponse> page(ActorContext actor, int pageNum, int pageSize) {
        PageData<ExamBO> boPage = examRepository.selectPage(actor.tenantId(), PageQuery.normalizePageNum(pageNum),
                PageQuery.normalizePageSize(pageSize));
        List<ExamResponse> items = MapstructUtils.convert(boPage.getItems(), ExamResponse.class);
        return new PageData<>(items, boPage.getTotal());
    }

    /**
     * 新建考试并落库，事务内完成；状态固定写入 0（草稿），不取入参状态。
     *
     * @param actor 操作主体上下文，取其租户标识作为考试归属租户
     * @param request 考试名、类型、学科编码、年级、教师主键、时长分钟数、总分、开始与结束时间
     * @return 落库后的考试响应
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public ExamResponse create(ActorContext actor, ExamRequest request) {
        ExamBO bo = new ExamBO();
        bo.setName(request.getName());
        bo.setType(request.getType());
        bo.setSubjectCode(request.getSubjectCode());
        bo.setGrade(request.getGrade());
        bo.setTeacherId(request.getTeacherId());
        bo.setDurationMin(request.getDurationMin());
        bo.setTotalScore(request.getTotalScore());
        bo.setStatus(0);
        bo.setStartTime(request.getStartTime());
        bo.setEndTime(request.getEndTime());
        examRepository.insert(actor.tenantId(), bo);
        return MapstructUtils.convert(bo, ExamResponse.class);
    }

    /**
     * 覆盖更新考试档案，事务内完成，不改动状态。
     * <p>以入参主键定位，考试不存在时抛 {@code ServiceException}（考试不存在）；存在但状态不为 0（非草稿）时抛 {@code ServiceException}（只能编辑草稿考试）。
     *
     * @param actor 操作主体上下文，取其租户标识限定读写范围
     * @param request 考试主键及更新后的名称、类型、学科编码、年级、教师主键、时长分钟数、总分、开始与结束时间
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(ActorContext actor, ExamRequest request) {
        ExamBO bo = examRepository.selectById(actor.tenantId(), request.getId());
        if (bo == null) {
            throw new ServiceException("考试不存在: " + request.getId());
        }
        if (!Integer.valueOf(0).equals(bo.getStatus())) {
            throw new ServiceException("只能编辑草稿考试");
        }
        bo.setName(request.getName());
        bo.setType(request.getType());
        bo.setSubjectCode(request.getSubjectCode());
        bo.setGrade(request.getGrade());
        bo.setTeacherId(request.getTeacherId());
        bo.setDurationMin(request.getDurationMin());
        bo.setTotalScore(request.getTotalScore());
        bo.setStartTime(request.getStartTime());
        bo.setEndTime(request.getEndTime());
        examRepository.update(actor.tenantId(), bo);
    }

    /**
     * 删除草稿考试并级联清理其试卷组成（章节与题目关联），事务内完成。
     * <p>考试不存在时抛 {@code ServiceException}（考试不存在）；状态不为 0 时抛 {@code ServiceException}（只能删除草稿考试）；
     * 已有学生作答记录时拒绝删除，作答历史不随考试一并清除。
     *
     * @param actor 操作主体上下文，取其租户标识限定删除范围
     * @param id 待删除考试主键
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(ActorContext actor, Long id) {
        ExamBO exam = examRepository.selectById(actor.tenantId(), id);
        if (exam == null) {
            throw new ServiceException("考试不存在: " + id);
        }
        if (!Integer.valueOf(0).equals(exam.getStatus())) {
            throw new ServiceException("只能删除草稿考试");
        }
        if (examTakingRepository.existsAttemptByExamId(actor.tenantId(), id)) {
            throw new ServiceException("考试已有学生作答记录，不能删除");
        }
        examTakingRepository.deleteComposition(actor.tenantId(), id);
        examRepository.deleteById(actor.tenantId(), id);
    }
}
