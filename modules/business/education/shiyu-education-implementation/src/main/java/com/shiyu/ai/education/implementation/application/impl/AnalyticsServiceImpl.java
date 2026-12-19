package com.shiyu.ai.education.implementation.application.impl;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.application.AnalyticsService;
import com.shiyu.ai.education.implementation.domain.RecordType;
import com.shiyu.ai.education.implementation.domain.model.AbilityBO;
import com.shiyu.ai.education.implementation.domain.model.StudyRecordBO;
import com.shiyu.ai.education.implementation.domain.port.repository.AbilityRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.StudyRecordRepository;
import com.shiyu.ai.education.implementation.web.dto.*;
import com.shiyu.ai.education.implementation.web.request.StudyRecordRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 提供 分析 的查询、创建、更新及调用服务，协调业务变更和领域协作。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AnalyticsServiceImpl implements AnalyticsService {

    /**
     * studyRecordRepository 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final StudyRecordRepository studyRecordRepository;
    /**
     * abilityRepository 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final AbilityRepository abilityRepository;

    /**
     * 查询 分析 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param studentId 用于定位student的标识。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    @Override
    public List<StudyRecordResponse> listRecordsByStudent(ActorContext actor, Long studentId) {
        List<StudyRecordBO> boList =
                studyRecordRepository.selectByStudent(actor.tenantId(), studentId);
        return MapstructUtils.convert(boList, StudyRecordResponse.class);
    }

    /**
     * 查询 分析 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param studentId 用于定位student的标识。
     * @param knowledgeId 用于定位knowledge的标识。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    @Override
    public List<StudyRecordResponse> listRecordsByStudentAndKnowledge(
            ActorContext actor, Long studentId, Long knowledgeId) {
        List<StudyRecordBO> boList =
                studyRecordRepository.selectByStudentAndKnowledge(
                        actor.tenantId(), studentId, knowledgeId);
        return MapstructUtils.convert(boList, StudyRecordResponse.class);
    }

    /**
     * 执行 分析 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public StudyRecordResponse createRecord(ActorContext actor, StudyRecordRequest request) {
        StudyRecordBO bo = new StudyRecordBO();
        bo.setStudentId(request.getStudentId());
        bo.setKnowledgeId(request.getKnowledgeId());
        bo.setRecordType(recordType(request.getRecordType()));
        bo.setQuestionId(request.getQuestionId());
        bo.setScore(request.getScore());
        bo.setAccuracy(request.getAccuracy());
        bo.setDurationSec(request.getDurationSec());
        studyRecordRepository.insert(actor.tenantId(), bo);
        return MapstructUtils.convert(bo, StudyRecordResponse.class);
    }

    /**
     * 查询 分析 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param studentId 用于定位student的标识。
     * @param knowledgeId 用于定位knowledge的标识。
     * @return 返回 分析 相关操作生成的结果数据。
     */
    @Override
    public AbilityRadarResponse getAbilityRadar(
            ActorContext actor, Long studentId, Long knowledgeId) {
        AbilityBO ability =
                abilityRepository.selectByStudentAndKnowledge(
                        actor.tenantId(), studentId, knowledgeId);
        Map<String, Double> dimensions = new LinkedHashMap<>();
        dimensions.put("remember", valueOf(ability == null ? null : ability.getRemember()));
        dimensions.put("understand", valueOf(ability == null ? null : ability.getUnderstand()));
        dimensions.put("apply", valueOf(ability == null ? null : ability.getApply()));
        dimensions.put("analyze", valueOf(ability == null ? null : ability.getAnalyze()));
        dimensions.put("evaluate", valueOf(ability == null ? null : ability.getEvaluate()));
        dimensions.put("create", valueOf(ability == null ? null : ability.getCreateScore()));
        return new AbilityRadarResponse(
                studentId,
                knowledgeId,
                dimensions,
                valueOf(ability == null ? null : ability.getOverallMastery()));
    }

    /**
     * 查询 分析 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param studentId 用于定位student的标识。
     * @return 返回 分析 相关操作生成的结果数据。
     */
    @Override
    public OverviewResponse getOverview(ActorContext actor, Long studentId) {
        List<StudyRecordBO> records =
                studyRecordRepository.selectByStudent(actor.tenantId(), studentId);
        if (records.isEmpty()) {
            return new OverviewResponse(0, 0, 0, 0, 0.0, 0.0, 0);
        }
        Set<Long> knowledgeLearned = new HashSet<>();
        Set<Long> knowledgePracticed = new HashSet<>();
        int totalQuestions = 0;
        double totalAccuracy = 0;
        int accuracyCount = 0;
        long totalDurationSec = 0;
        Set<String> studyDays = new HashSet<>();
        for (StudyRecordBO r : records) {
            if (r.getKnowledgeId() != null) knowledgeLearned.add(r.getKnowledgeId());
            if (r.getRecordType() == RecordType.PRACTICE) {
                if (r.getKnowledgeId() != null) knowledgePracticed.add(r.getKnowledgeId());
                totalQuestions++;
            }
            if (r.getAccuracy() != null) {
                totalAccuracy += r.getAccuracy();
                accuracyCount++;
            }
            if (r.getDurationSec() != null) totalDurationSec += r.getDurationSec();
            if (r.getCreateTime() != null)
                studyDays.add(r.getCreateTime().toLocalDate().toString());
        }
        double avgAccuracy = accuracyCount > 0 ? totalAccuracy / accuracyCount * 100 : 0.0;
        double weeklyHours = totalDurationSec / 3600.0;
        return new OverviewResponse(
                studyDays.size(),
                knowledgeLearned.size(),
                knowledgePracticed.size(),
                totalQuestions,
                Math.round(avgAccuracy * 10.0) / 10.0,
                Math.round(weeklyHours * 10.0) / 10.0,
                studyDays.size());
    }

    /**
     * 查询 分析 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param studentId 用于定位student的标识。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    @Override
    public List<WeakPointResponse> getWeakPoints(ActorContext actor, Long studentId) {
        List<AbilityBO> abilities = abilityRepository.selectByStudent(actor.tenantId(), studentId);
        return abilities.stream()
                .filter(a -> a.getOverallMastery() != null && a.getOverallMastery() < 60)
                .map(a -> new WeakPointResponse(a.getKnowledgeId(), null, a.getOverallMastery()))
                .sorted(Comparator.comparingDouble(WeakPointResponse::mastery))
                .collect(Collectors.toList());
    }

    /**
     * 查询 分析 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param studentId 用于定位student的标识。
     * @return 返回 分析 相关操作生成的结果数据。
     */
    @Override
    public TrendResponse getTrend(ActorContext actor, Long studentId) {
        List<StudyRecordBO> records =
                studyRecordRepository.selectByStudent(actor.tenantId(), studentId);
        List<String> dates = new ArrayList<>();
        List<Double> values = new ArrayList<>();
        LocalDate today = LocalDate.now();
        for (int i = 6; i >= 0; i--) {
            LocalDate day = today.minusDays(i);
            dates.add(day.toString());
            long count =
                    records.stream()
                            .filter(
                                    r ->
                                            r.getCreateTime() != null
                                                    && r.getCreateTime().toLocalDate().equals(day))
                            .count();
            values.add((double) count);
        }
        return new TrendResponse(dates, values);
    }

    private static double valueOf(Double value) {
        return value == null ? 0.0 : value;
    }

    /** 解析入参学习记录类型，未知编码拒绝落库。 */
    private static RecordType recordType(String value) {
        try {
            return RecordType.fromCode(value);
        } catch (IllegalArgumentException unknownType) {
            throw new ServiceException("学习记录类型无效");
        }
    }
}
