package com.shiyu.ai.education.implementation.application.impl;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.application.QuestionService;
import com.shiyu.ai.education.implementation.domain.QuestionPurpose;
import com.shiyu.ai.education.implementation.domain.QuestionType;
import com.shiyu.ai.education.implementation.domain.model.QuestionBO;
import com.shiyu.ai.education.implementation.domain.port.repository.QuestionRepository;
import com.shiyu.ai.education.implementation.web.dto.QuestionResponse;
import com.shiyu.ai.education.implementation.web.request.QuestionRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 题库题目的查询、分页、新增、更新、使用计数与删除。
 * <p>题型与用途编码写入时严格解析，未知编码拒绝落库；用途缺省为公开练习（PRACTICE），创建后不可修改，以防考试保密题答案外泄。按题型查询时未知编码返回空列表而非抛错。所有读写以
 * actor 的租户标识限定范围。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QuestionServiceImpl implements QuestionService {

    /**
     * 题目仓储，按租户与主键、编码、学科年级、难度、知识点、题型读写题目并分页。
     */
    private final QuestionRepository questionRepository;

    /**
     * 按主键取单个题目。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param id 题目主键
     * @return 题目响应；不存在时为 null
     */
    @Override
    public QuestionResponse getById(ActorContext actor, Long id) {
        QuestionBO bo = questionRepository.selectById(actor.tenantId(), id);
        return MapstructUtils.convert(bo, QuestionResponse.class);
    }

    /**
     * 按题目编码取单个题目。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param code 题目编码，精确匹配
     * @return 题目响应；不存在时为 null
     */
    @Override
    public QuestionResponse getByCode(ActorContext actor, String code) {
        QuestionBO bo = questionRepository.selectByCode(actor.tenantId(), code);
        return MapstructUtils.convert(bo, QuestionResponse.class);
    }

    /**
     * 列出同时匹配学科编码与年级的题目。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param subjectCode 学科编码，精确匹配
     * @param grade 年级值，精确匹配
     * @return 匹配的题目响应列表
     */
    @Override
    public List<QuestionResponse> listBySubjectAndGrade(
            ActorContext actor, String subjectCode, Integer grade) {
        List<QuestionBO> boList =
                questionRepository.selectBySubjectAndGrade(actor.tenantId(), subjectCode, grade);
        return MapstructUtils.convert(boList, QuestionResponse.class);
    }

    /**
     * 列出某难度等级的题目。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param difficulty 难度等级值，精确匹配
     * @return 该难度的题目响应列表
     */
    @Override
    public List<QuestionResponse> listByDifficulty(ActorContext actor, Integer difficulty) {
        List<QuestionBO> boList =
                questionRepository.selectByDifficulty(actor.tenantId(), difficulty);
        return MapstructUtils.convert(boList, QuestionResponse.class);
    }

    /**
     * 按知识点查询题目，只返回关联了该知识点的题目。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param knowledgeId 知识点主键
     * @return 关联该知识点的题目响应列表
     */
    @Override
    public List<QuestionResponse> listByKnowledgeId(ActorContext actor, Long knowledgeId) {
        List<QuestionBO> boList =
                questionRepository.selectByKnowledgeId(actor.tenantId(), knowledgeId);
        return MapstructUtils.convert(boList, QuestionResponse.class);
    }

    /**
     * 列出某题型的题目。
     * <p>题型编码忽略首尾空白与大小写；编码未知时返回空列表，不抛异常，与写入时的严格校验不同。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param type 题型编码，如 CHOICE、FILL、SOLVE、JUDGE、ESSAY、EXPERIMENT
     * @return 该题型的题目响应列表；编码未知时为空列表
     */
    @Override
    public List<QuestionResponse> listByType(ActorContext actor, String type) {
        QuestionType questionType;
        try {
            questionType = QuestionType.fromCode(type);
        } catch (IllegalArgumentException unknownType) {
            return List.of();
        }
        List<QuestionBO> boList = questionRepository.selectByType(actor.tenantId(), questionType);
        return MapstructUtils.convert(boList, QuestionResponse.class);
    }

    /**
     * 分页列出本租户题目。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param pageNum 页码，原样传给仓储
     * @param pageSize 每页条数，原样传给仓储
     * @return 本页题目响应与总条数
     */
    @Override
    public PageData<QuestionResponse> page(ActorContext actor, int pageNum, int pageSize) {
        PageData<QuestionBO> boPage =
                questionRepository.selectPage(actor.tenantId(), PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize));
        List<QuestionResponse> items =
                MapstructUtils.convert(boPage.getItems(), QuestionResponse.class);
        return new PageData<>(items, boPage.getTotal());
    }

    /**
     * 新建题目并落库，事务内完成。
     * <p>题型编码未知时抛 {@code ServiceException}（题目类型无效）；用途为空时按公开练习（PRACTICE）写入，用途编码未知时抛 {@code
     * ServiceException}（题目用途无效）；状态为空时按 1 写入。
     *
     * @param actor 操作主体上下文，取其租户标识作为题目归属租户
     * @param request 题目编码、题型编码、用途编码、学科编码、年级、难度、能力维度、题干、选项、答案、解析、标签与状态
     * @return 落库后的题目响应
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public QuestionResponse create(ActorContext actor, QuestionRequest request) {
        QuestionBO bo = new QuestionBO();
        bo.setCode(request.getCode());
        bo.setType(type(request.getType()));
        bo.setPurpose(purpose(request.getPurpose()));
        bo.setSubjectCode(request.getSubjectCode());
        bo.setGrade(request.getGrade());
        bo.setDifficulty(request.getDifficulty());
        bo.setAbilityDimension(request.getAbilityDimension());
        bo.setTitle(request.getTitle());
        bo.setOptions(request.getOptions());
        bo.setAnswer(request.getAnswer());
        bo.setAnalysis(request.getAnalysis());
        bo.setTags(request.getTags());
        bo.setStatus(request.getStatus() == null ? 1 : request.getStatus());
        questionRepository.insert(actor.tenantId(), bo);
        return MapstructUtils.convert(bo, QuestionResponse.class);
    }

    /**
     * 覆盖更新题目，事务内完成，用途保持原值不写入。
     * <p>以入参主键定位，题目不存在时抛 {@code ServiceException}（题目不存在）；入参用途非空且与原用途不同时抛 {@code ServiceException}（题目用途创建后不可修改，请新建题目）；
     * 题型编码仍严格解析，未知时抛错；状态为空时保留原值，其余字段为空会覆盖清空。
     *
     * @param actor 操作主体上下文，取其租户标识限定读写范围
     * @param request 题目主键及更新后的编码、题型编码、用途编码、学科编码、年级、难度、能力维度、题干、选项、答案、解析、标签与状态
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(ActorContext actor, QuestionRequest request) {
        QuestionBO bo = questionRepository.selectById(actor.tenantId(), request.getId());
        if (bo == null) {
            throw new ServiceException("题目不存在: " + request.getId());
        }
        if (request.getPurpose() != null
                && bo.getPurpose() != purpose(request.getPurpose())) {
            throw new ServiceException("题目用途创建后不可修改，请新建题目");
        }
        bo.setCode(request.getCode());
        bo.setType(type(request.getType()));
        bo.setSubjectCode(request.getSubjectCode());
        bo.setGrade(request.getGrade());
        bo.setDifficulty(request.getDifficulty());
        bo.setAbilityDimension(request.getAbilityDimension());
        bo.setTitle(request.getTitle());
        bo.setOptions(request.getOptions());
        bo.setAnswer(request.getAnswer());
        bo.setAnalysis(request.getAnalysis());
        bo.setTags(request.getTags());
        if (request.getStatus() != null) bo.setStatus(request.getStatus());
        questionRepository.update(actor.tenantId(), bo);
    }

    /**
     * 把题目的使用次数加一，由仓储直接自增，不先查题目是否存在。
     *
     * @param actor 操作主体上下文，取其租户标识限定更新范围
     * @param id 题目主键
     */
    @Override
    public void incrementUsedCount(ActorContext actor, Long id) {
        questionRepository.incrementUsedCount(actor.tenantId(), id);
    }

    /**
     * 按主键删除题目并级联清理其知识点关联，事务内完成。
     * <p>题目不存在时抛 {@code ServiceException}（题目不存在）；已被试卷组成、错题、学习记录或复习任务引用时拒绝删除，
     * 避免破坏试卷与学习历史，应改用停用状态。
     *
     * @param actor 操作主体上下文，取其租户标识限定删除范围
     * @param id 待删除题目主键
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(ActorContext actor, Long id) {
        if (questionRepository.selectById(actor.tenantId(), id) == null) {
            throw new ServiceException("题目不存在: " + id);
        }
        if (questionRepository.existsReferences(actor.tenantId(), id)) {
            throw new ServiceException("题目已被试卷或学习记录引用，不能删除");
        }
        questionRepository.deleteKnowledgeLinksByQuestionId(actor.tenantId(), id);
        questionRepository.deleteById(actor.tenantId(), id);
    }

    private static QuestionType type(String value) {
        try {
            return QuestionType.fromCode(value);
        } catch (IllegalArgumentException unknownType) {
            throw new ServiceException("题目类型无效");
        }
    }

    private static QuestionPurpose purpose(String value) {
        if (value == null) return QuestionPurpose.PRACTICE;
        try {
            return QuestionPurpose.fromCode(value);
        } catch (IllegalArgumentException unknownPurpose) {
            throw new ServiceException("题目用途无效");
        }
    }
}
