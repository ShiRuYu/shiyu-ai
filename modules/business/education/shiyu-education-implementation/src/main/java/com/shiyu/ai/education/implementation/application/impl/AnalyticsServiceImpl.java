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
 * 学习记录落库与学情聚合：能力雷达、学习总览、薄弱知识点、近七天趋势。
 * <p>聚合在内存中基于学习记录与能力分计算，不写回；薄弱判定为综合掌握度低于 60。所有查询以 actor 的租户标识限定范围，本层不做额外权限校验。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AnalyticsServiceImpl implements AnalyticsService {

    /** 综合掌握度达到该值视为已掌握，与薄弱判定线（低于 60 为薄弱）互补。 */
    private static final double MASTERED_THRESHOLD = 60.0;

    /**
     * 学习记录仓储，按租户与学生（可再限定知识点）查询、插入记录。
     */
    private final StudyRecordRepository studyRecordRepository;
    /**
     * 能力分仓储，供雷达图与薄弱知识点读取六维分数和综合掌握度。
     */
    private final AbilityRepository abilityRepository;

    /**
     * 列出某学生的全部学习记录，顺序由仓储决定。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @return 该学生的学习记录响应列表
     */
    @Override
    public List<StudyRecordResponse> listRecordsByStudent(ActorContext actor, Long studentId) {
        List<StudyRecordBO> boList =
                studyRecordRepository.selectByStudent(actor.tenantId(), studentId);
        return MapstructUtils.convert(boList, StudyRecordResponse.class);
    }

    /**
     * 列出某学生在单个知识点上的学习记录。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @param knowledgeId 知识点主键
     * @return 同时匹配学生与知识点的学习记录响应列表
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
     * 新增一条学习记录并落库，事务内完成。
     * <p>记录类型编码经严格解析，未知编码抛 {@code ServiceException}（学习记录类型无效）且不落库；其余字段原样写入，不补默认值。
     *
     * @param actor 操作主体上下文，取其租户标识作为记录归属租户
     * @param request 学生、知识点、记录类型编码、题目、得分、正确率与耗时秒数
     * @return 落库后的学习记录响应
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
     * 组装某知识点上的六维能力雷达数据。
     * <p>维度键依次为 remember、understand、apply、analyze、evaluate、create；无能力记录或单项分数为空时该项按 0 计，不抛不存在异常。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @param knowledgeId 知识点主键
     * @return 六维分数映射与综合掌握度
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
     * 汇总某学生的学习总览，指标由其学习记录与能力画像现算。
     * <p>学习天数按记录创建时间去重日期计；知识点数按记录中去重知识点计；
     * {@code masteredKnowledge} 为综合掌握度达到 60（非薄弱线）的去重知识点数，
     * 取自能力画像、无画像或掌握度为空不计；题量为练习记录条数（不按题目去重）；
     * 正确率为非空正确率均值换算成百分制并保留一位小数；{@code weeklyHours} 只累计
     * 含今天在内近 7 天记录的耗时秒数、换算成小时并保留一位小数，无创建时间或
     * 超出该窗口的记录不计；{@code streakDays} 为连续学习天数，自今天（今天无记录
     * 则自昨天）起向前数连续有记录的日期，昨天与今天都无记录时为 0。
     * 无记录且无能力画像时各指标为零。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @return 学习天数、知识点数、已掌握知识点数、练习条数、平均正确率、
     *         近 7 天学习小时数与连续学习天数
     */
    @Override
    public OverviewResponse getOverview(ActorContext actor, Long studentId) {
        List<StudyRecordBO> records =
                studyRecordRepository.selectByStudent(actor.tenantId(), studentId);
        LocalDate today = LocalDate.now();
        LocalDate weekStart = today.minusDays(6);
        Set<Long> knowledgeLearned = new HashSet<>();
        int totalQuestions = 0;
        double totalAccuracy = 0;
        int accuracyCount = 0;
        long weeklyDurationSec = 0;
        Set<LocalDate> studyDays = new HashSet<>();
        for (StudyRecordBO r : records) {
            if (r.getKnowledgeId() != null) knowledgeLearned.add(r.getKnowledgeId());
            if (r.getRecordType() == RecordType.PRACTICE) {
                totalQuestions++;
            }
            if (r.getAccuracy() != null) {
                totalAccuracy += r.getAccuracy();
                accuracyCount++;
            }
            if (r.getCreateTime() != null) {
                LocalDate day = r.getCreateTime().toLocalDate();
                studyDays.add(day);
                if (r.getDurationSec() != null
                        && !day.isBefore(weekStart)
                        && !day.isAfter(today)) {
                    weeklyDurationSec += r.getDurationSec();
                }
            }
        }
        long masteredKnowledge =
                abilityRepository.selectByStudent(actor.tenantId(), studentId).stream()
                        .filter(
                                ability ->
                                        ability.getKnowledgeId() != null
                                                && ability.getOverallMastery() != null
                                                && ability.getOverallMastery()
                                                        >= MASTERED_THRESHOLD)
                        .map(AbilityBO::getKnowledgeId)
                        .distinct()
                        .count();
        double avgAccuracy = accuracyCount > 0 ? totalAccuracy / accuracyCount * 100 : 0.0;
        double weeklyHours = weeklyDurationSec / 3600.0;
        return new OverviewResponse(
                studyDays.size(),
                knowledgeLearned.size(),
                (int) masteredKnowledge,
                totalQuestions,
                Math.round(avgAccuracy * 10.0) / 10.0,
                Math.round(weeklyHours * 10.0) / 10.0,
                streakDays(studyDays, today));
    }

    /**
     * 数连续学习天数：自今天起（今天无记录则自昨天起）向前逐日回溯，
     * 遇到无记录的日期即停；昨天与今天都无记录时连续天数已断、返回 0。
     */
    private static int streakDays(Set<LocalDate> studyDays, LocalDate today) {
        LocalDate day = studyDays.contains(today) ? today : today.minusDays(1);
        int streak = 0;
        while (studyDays.contains(day)) {
            streak++;
            day = day.minusDays(1);
        }
        return streak;
    }

    /**
     * 列出综合掌握度低于 60 的薄弱知识点，按掌握度升序排列。
     * <p>知识点名称未回填，恒为 null。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @return 薄弱知识点主键与掌握度列表，最薄弱的在前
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
     * 统计含今天在内近七天每天的学习记录条数。
     * <p>日期由六天前到今天升序排列，无记录的日期条数为 0。
     *
     * @param actor 操作主体上下文，取其租户标识限定查询范围
     * @param studentId 学生主键
     * @return 七个日期字符串与对应的记录条数（双精度）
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
