package com.shiyu.ai.education.implementation.application.impl;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.application.WrongQuestionService;
import com.shiyu.ai.education.implementation.domain.model.WrongQuestionBO;
import com.shiyu.ai.education.implementation.domain.port.repository.WrongQuestionRepository;
import com.shiyu.ai.education.implementation.web.dto.WrongQuestionResponse;
import com.shiyu.ai.education.implementation.web.request.WrongQuestionRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 学生错题记录的查询、新增、更新与删除，每条记录挂学生、题目与知识点并保存学生作答。
 * <p>新增不做同学生同题目的去重，每次都插入新记录；更新或删除不存在的记录时抛异常。错题记录本身是学习历史，
 * 无其它表引用它，删除不级联也不拒绝。所有读写以 actor 的租户标识限定范围。
 * <p>correctTimes 统一为连续答对次数口径（上限 2、非累计，答题流程中答错清零）：本服务新增/更新时把入参次数钳制到 0-2（空按 0），状态由次数推导（达到 2 为 0 已攻克，否则 1 待攻克），不采纳请求传入的状态，避免经 CRUD 写入口径外的值。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WrongQuestionServiceImpl implements WrongQuestionService {

    /**
     * 错题记录仓储，按租户与主键、学生、学生加题目读写记录。
     */
    private final WrongQuestionRepository wrongQuestionRepository;

    /**
     * 按主键取单条错题记录。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param id 错题记录主键
     * @return 错题记录响应；不存在时为 null
     */
    @Override
    public WrongQuestionResponse getById(ActorContext actor, Long id) {
        WrongQuestionBO bo = wrongQuestionRepository.selectById(actor.tenantId(), id);
        return MapstructUtils.convert(bo, WrongQuestionResponse.class);
    }

    /**
     * 列出某学生的全部错题记录，顺序由仓储决定。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @return 该学生的错题记录响应列表
     */
    @Override
    public List<WrongQuestionResponse> listByStudentId(ActorContext actor, Long studentId) {
        List<WrongQuestionBO> boList =
                wrongQuestionRepository.selectByStudentId(actor.tenantId(), studentId);
        return MapstructUtils.convert(boList, WrongQuestionResponse.class);
    }

    /**
     * 取某学生在某道题上的错题记录。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @param questionId 题目主键
     * @return 匹配的错题记录响应；无记录时为 null
     */
    @Override
    public WrongQuestionResponse getByStudentAndQuestion(
            ActorContext actor, Long studentId, Long questionId) {
        WrongQuestionBO bo =
                wrongQuestionRepository.selectByStudentAndQuestion(
                        actor.tenantId(), studentId, questionId);
        return MapstructUtils.convert(bo, WrongQuestionResponse.class);
    }

    /**
     * 新增错题记录并落库，事务内完成。
     * <p>连续答对次数为空时按 0、并钳制到 0-2，状态由次数推导（2 为已攻克 0，否则待攻克 1；新登记默认待攻克），请求状态不采纳；不查重，同学生同题目可有多条记录。
     *
     * @param actor 操作主体上下文，取其租户标识作为记录归属租户
     * @param request 学生主键、题目主键、知识点主键、学生作答与连续答对次数
     * @return 落库后的错题记录响应
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public WrongQuestionResponse create(ActorContext actor, WrongQuestionRequest request) {
        WrongQuestionBO bo = new WrongQuestionBO();
        bo.setStudentId(request.getStudentId());
        bo.setQuestionId(request.getQuestionId());
        bo.setKnowledgeId(request.getKnowledgeId());
        bo.setStudentAnswer(request.getStudentAnswer());
        applyConsecutiveCorrectTimes(bo, request.getCorrectTimes());
        wrongQuestionRepository.insert(actor.tenantId(), bo);
        return MapstructUtils.convert(bo, WrongQuestionResponse.class);
    }

    /**
     * 覆盖更新错题记录，事务内完成。
     * <p>以入参主键定位，记录不存在时抛 {@code ServiceException}（错题记录不存在）；学生、题目、知识点、作答为空时会覆盖清空原值；连续答对次数为空时按 0、并钳制到 0-2，状态由次数推导（2 为已攻克 0，否则待攻克 1），请求状态不采纳。
     *
     * @param actor 操作主体上下文，取其租户标识限定读写范围
     * @param request 错题记录主键及更新后的学生主键、题目主键、知识点主键、学生作答与连续答对次数
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(ActorContext actor, WrongQuestionRequest request) {
        WrongQuestionBO bo = wrongQuestionRepository.selectById(actor.tenantId(), request.getId());
        if (bo == null) {
            throw new ServiceException("错题记录不存在: " + request.getId());
        }
        bo.setStudentId(request.getStudentId());
        bo.setQuestionId(request.getQuestionId());
        bo.setKnowledgeId(request.getKnowledgeId());
        bo.setStudentAnswer(request.getStudentAnswer());
        applyConsecutiveCorrectTimes(bo, request.getCorrectTimes());
        wrongQuestionRepository.update(actor.tenantId(), bo);
    }

    /**
     * 按连续答对口径归一化次数与状态：次数为空按 0、钳制到 0-{@link WrongQuestionBO#MASTERED_CORRECT_TIMES}，
     * 达到上限状态置已攻克（0），否则待攻克（1），与答题流程的掌握判定一致。
     *
     * @param bo 待写入的错题记录，次数与状态被就地归一化
     * @param correctTimes 入参连续答对次数，可为 null 或超出 0-2
     */
    private static void applyConsecutiveCorrectTimes(WrongQuestionBO bo, Integer correctTimes) {
        int normalized =
                Math.clamp(
                        correctTimes == null ? 0 : correctTimes,
                        0,
                        WrongQuestionBO.MASTERED_CORRECT_TIMES);
        bo.setCorrectTimes(normalized);
        bo.setStatus(
                normalized >= WrongQuestionBO.MASTERED_CORRECT_TIMES
                        ? WrongQuestionBO.STATUS_MASTERED
                        : WrongQuestionBO.STATUS_PENDING);
    }

    /**
     * 按主键删除错题记录，事务内完成；记录不存在时抛 {@code ServiceException}（错题记录不存在）。
     * 无其它表引用错题记录，删除不级联。
     *
     * @param actor 操作主体上下文，取其租户标识限定删除范围
     * @param id 待删除错题记录主键
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(ActorContext actor, Long id) {
        if (wrongQuestionRepository.selectById(actor.tenantId(), id) == null) {
            throw new ServiceException("错题记录不存在: " + id);
        }
        wrongQuestionRepository.deleteById(actor.tenantId(), id);
    }
}
