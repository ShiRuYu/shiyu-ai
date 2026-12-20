package com.shiyu.ai.education.implementation.application.impl;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.application.ReviewService;
import com.shiyu.ai.education.implementation.domain.enums.ReviewTaskStatus;
import com.shiyu.ai.education.implementation.domain.model.ReviewTaskBO;
import com.shiyu.ai.education.implementation.domain.port.repository.ReviewTaskRepository;
import com.shiyu.ai.education.implementation.web.dto.ReviewTaskResponse;
import com.shiyu.ai.education.implementation.web.request.ReviewRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 复习任务的排期查询、新增、部分更新、完成与删除。
 * <p>状态码见复习任务状态枚举：0 待复习、1 复习中、2 已完成、3 未通过、4 已过期。新增时缺省为今天、第 1 轮、待复习，并经仓储按同租户同学生同知识点同复习日期幂等去重，重复新建返回已存任务不新增行；更新只改非空字段；任务不存在时更新与删除抛 {@code ServiceException}，完成仍静默无操作。复习任务是叶子记录，无下级组成且无其他表以其标识引用，删除时不级联、不拒绝，直接删除。
 * 所有读写以 actor 的租户标识限定范围。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReviewServiceImpl implements ReviewService {

    /**
     * 复习任务仓储，按租户与主键、学生、状态、知识点读写任务，并查今日任务。
     */
    private final ReviewTaskRepository reviewTaskRepository;

    /**
     * 按主键取单个复习任务。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param id 复习任务主键
     * @return 复习任务响应；不存在时为 null
     */
    @Override
    public ReviewTaskResponse getById(ActorContext actor, Long id) {
        ReviewTaskBO bo = reviewTaskRepository.selectById(actor.tenantId(), id);
        return MapstructUtils.convert(bo, ReviewTaskResponse.class);
    }

    /**
     * 列出某学生今日到期的复习任务，今日范围由仓储判定。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @return 今日复习任务响应列表
     */
    @Override
    public List<ReviewTaskResponse> listTodayTasks(ActorContext actor, Long studentId) {
        List<ReviewTaskBO> boList =
                reviewTaskRepository.selectTodayTasks(actor.tenantId(), studentId);
        return MapstructUtils.convert(boList, ReviewTaskResponse.class);
    }

    /**
     * 列出某学生某状态的复习任务。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @param status 状态码，0 待复习、1 复习中、2 已完成、3 未通过、4 已过期
     * @return 匹配状态的复习任务响应列表
     */
    @Override
    public List<ReviewTaskResponse> listByStudentAndStatus(
            ActorContext actor, Long studentId, Integer status) {
        List<ReviewTaskBO> boList =
                reviewTaskRepository.selectByStudentAndStatus(actor.tenantId(), studentId, status);
        return MapstructUtils.convert(boList, ReviewTaskResponse.class);
    }

    /**
     * 列出某学生在单个知识点上的复习任务。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @param knowledgeId 知识点主键
     * @return 同时匹配学生与知识点的复习任务响应列表
     */
    @Override
    public List<ReviewTaskResponse> listByStudentAndKnowledge(
            ActorContext actor, Long studentId, Long knowledgeId) {
        List<ReviewTaskBO> boList =
                reviewTaskRepository.selectByStudentAndKnowledge(
                        actor.tenantId(), studentId, knowledgeId);
        return MapstructUtils.convert(boList, ReviewTaskResponse.class);
    }

    /**
     * 新建复习任务并落库，事务内完成，幂等去重由仓储按同租户同学生同知识点同复习日期判定。
     * <p>复习日期为空时按今天写入，轮次为空时按第 1 轮写入，状态为空时按待复习（0）写入；结果分数与完成时间原样写入。去重命中时不新增行，入参对象被仓储回填为已存任务，返回的即已存任务。
     *
     * @param actor 操作主体上下文，取其租户标识作为任务归属租户
     * @param request 学生主键、知识点主键、复习日期、轮次、状态码、结果分数与完成时间
     * @return 落库后的复习任务响应；去重命中时为已存任务
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public ReviewTaskResponse create(ActorContext actor, ReviewRequest request) {
        ReviewTaskBO bo = new ReviewTaskBO();
        bo.setStudentId(request.getStudentId());
        bo.setKnowledgeId(request.getKnowledgeId());
        bo.setReviewDate(
                request.getReviewDate() != null
                        ? request.getReviewDate()
                        : java.time.LocalDate.now());
        bo.setReviewRound(request.getReviewRound() != null ? request.getReviewRound() : 1);
        bo.setStatus(
                request.getStatus() != null
                        ? request.getStatus()
                        : ReviewTaskStatus.PENDING.getCode());
        bo.setResultScore(request.getResultScore());
        bo.setCompletedAt(request.getCompletedAt());
        reviewTaskRepository.insert(actor.tenantId(), bo);
        return MapstructUtils.convert(bo, ReviewTaskResponse.class);
    }

    /**
     * 部分更新复习任务，事务内完成，只改入参非空的字段。
     * <p>以入参主键定位，任务不存在时抛 {@code ServiceException}（复习任务不存在）；可改字段为学生、知识点、状态、轮次、复习日期、结果分数与完成时间。
     *
     * @param actor 操作主体上下文，取其租户标识限定读写范围
     * @param request 复习任务主键及待改的学生主键、知识点主键、状态码、轮次、复习日期、结果分数与完成时间，空字段不改
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(ActorContext actor, ReviewRequest request) {
        ReviewTaskBO bo = reviewTaskRepository.selectById(actor.tenantId(), request.getId());
        if (bo == null) {
            throw new ServiceException("复习任务不存在: " + request.getId());
        }
        if (request.getStudentId() != null) bo.setStudentId(request.getStudentId());
        if (request.getKnowledgeId() != null) bo.setKnowledgeId(request.getKnowledgeId());
        if (request.getStatus() != null) bo.setStatus(request.getStatus());
        if (request.getReviewRound() != null) bo.setReviewRound(request.getReviewRound());
        if (request.getReviewDate() != null) bo.setReviewDate(request.getReviewDate());
        if (request.getResultScore() != null) bo.setResultScore(request.getResultScore());
        if (request.getCompletedAt() != null) bo.setCompletedAt(request.getCompletedAt());
        reviewTaskRepository.update(actor.tenantId(), bo);
    }

    /**
     * 把复习任务标记为已完成，事务内完成。
     * <p>任务不存在时静默返回；状态置为已完成（2），写入结果分数（可为空，会覆盖原分数）并记录完成时间为当前时刻。不校验原状态，已完成的任务可再次完成并刷新分数与完成时间。
     *
     * @param actor 操作主体上下文，取其租户标识限定读写范围
     * @param id 复习任务主键
     * @param resultScore 本次复习结果分数，可为 null
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void complete(ActorContext actor, Long id, Double resultScore) {
        ReviewTaskBO task = reviewTaskRepository.selectById(actor.tenantId(), id);
        if (task == null) {
            return;
        }
        task.setStatus(ReviewTaskStatus.COMPLETED.getCode());
        task.setResultScore(resultScore);
        task.setCompletedAt(java.time.LocalDateTime.now());
        reviewTaskRepository.update(actor.tenantId(), task);
    }

    /**
     * 按主键删除复习任务，事务内完成。
     * <p>任务不存在时抛 {@code ServiceException}（复习任务不存在）。复习任务是叶子记录：
     * 无下级组成需要级联清理，也无其他表以其标识引用（它只向外引用学生与知识点），
     * 故不设历史引用拒绝，存在即直接删除；已完成任务的历史随本次显式删除一并移除。
     *
     * @param actor 操作主体上下文，取其租户标识限定删除范围
     * @param id 待删除复习任务主键
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(ActorContext actor, Long id) {
        if (reviewTaskRepository.selectById(actor.tenantId(), id) == null) {
            throw new ServiceException("复习任务不存在: " + id);
        }
        reviewTaskRepository.deleteById(actor.tenantId(), id);
    }
}
