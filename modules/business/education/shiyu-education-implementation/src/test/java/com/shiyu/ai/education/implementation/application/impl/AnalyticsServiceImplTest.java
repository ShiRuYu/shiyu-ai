package com.shiyu.ai.education.implementation.application.impl;

import com.shiyu.ai.education.implementation.domain.RecordType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.AbilityBO;
import com.shiyu.ai.education.implementation.domain.model.StudyRecordBO;
import com.shiyu.ai.education.implementation.domain.port.repository.AbilityRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.StudyRecordRepository;
import com.shiyu.ai.education.implementation.web.dto.AbilityRadarResponse;
import com.shiyu.ai.education.implementation.web.dto.OverviewResponse;
import com.shiyu.ai.education.implementation.web.dto.StudyRecordResponse;
import com.shiyu.ai.education.implementation.web.request.StudyRecordRequest;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 验证 AnalyticsServiceImpl 按租户列举/创建记录、能力雷达缺失维度补零、聚合总览/薄弱点/趋势。
 */
@SuppressWarnings("unchecked")
class AnalyticsServiceImplTest {

    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(9), new UserId(7), false);
    private final StudyRecordRepository records = mock(StudyRecordRepository.class);
    private final AbilityRepository abilities = mock(AbilityRepository.class);
    private final AnalyticsServiceImpl service = new AnalyticsServiceImpl(records, abilities);

    @Test
    void listsAndCreatesRecordsWithinTheActorTenant() {
        StudyRecordBO stored = new StudyRecordBO();
        stored.setStudentId(10L);
        when(records.selectByStudent(ACTOR.tenantId(), 10L)).thenReturn(List.of(stored));
        when(records.selectByStudentAndKnowledge(ACTOR.tenantId(), 10L, 20L))
                .thenReturn(List.of(stored));
        StudyRecordRequest request = new StudyRecordRequest();
        request.setStudentId(10L);
        request.setKnowledgeId(20L);
        request.setRecordType("PRACTICE");
        request.setAccuracy(0.8);
        request.setDurationSec(30);

        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            StudyRecordResponse response = mock(StudyRecordResponse.class);
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(List.class), eq(StudyRecordResponse.class)))
                    .thenReturn(List.of(response));
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(StudyRecordBO.class),
                                            eq(StudyRecordResponse.class)))
                    .thenReturn(response);

            assertEquals(1, service.listRecordsByStudent(ACTOR, 10L).size());
            assertEquals(1, service.listRecordsByStudentAndKnowledge(ACTOR, 10L, 20L).size());
            assertEquals(response, service.createRecord(ACTOR, request));
        }

        verify(records).selectByStudent(ACTOR.tenantId(), 10L);
        verify(records).selectByStudentAndKnowledge(ACTOR.tenantId(), 10L, 20L);
        verify(records).insert(eq(ACTOR.tenantId()), any(StudyRecordBO.class));
    }

    @Test
    void buildsAbilityRadarWithZerosForMissingDimensions() {
        when(abilities.selectByStudentAndKnowledge(ACTOR.tenantId(), 10L, 20L)).thenReturn(null);
        AbilityRadarResponse empty = service.getAbilityRadar(ACTOR, 10L, 20L);
        assertEquals(0.0, empty.overallMastery());
        assertEquals(6, empty.abilities().size());
        assertEquals(0.0, empty.abilities().get("create"));

        AbilityBO ability = new AbilityBO();
        ability.setRemember(10.0);
        ability.setOverallMastery(42.5);
        when(abilities.selectByStudentAndKnowledge(ACTOR.tenantId(), 10L, 20L)).thenReturn(ability);
        assertEquals(42.5, service.getAbilityRadar(ACTOR, 10L, 20L).overallMastery());
        assertEquals(10.0, service.getAbilityRadar(ACTOR, 10L, 20L).abilities().get("remember"));
    }

    @Test
    void aggregatesOverviewWeakPointsAndTrend() {
        when(records.selectByStudent(ACTOR.tenantId(), 10L)).thenReturn(List.of());
        OverviewResponse empty = service.getOverview(ACTOR, 10L);
        assertEquals(0, empty.totalStudyDays());

        StudyRecordBO practice = new StudyRecordBO();
        practice.setKnowledgeId(20L);
        practice.setRecordType(RecordType.PRACTICE);
        practice.setAccuracy(0.8);
        practice.setDurationSec(1800);
        practice.setCreateTime(LocalDateTime.now());
        StudyRecordBO learn = new StudyRecordBO();
        learn.setKnowledgeId(21L);
        learn.setRecordType(RecordType.LEARN);
        learn.setAccuracy(1.0);
        learn.setDurationSec(600);
        learn.setCreateTime(LocalDateTime.now());
        StudyRecordBO sparse = new StudyRecordBO();
        sparse.setRecordType(RecordType.REVIEW);
        when(records.selectByStudent(ACTOR.tenantId(), 10L))
                .thenReturn(List.of(practice, learn, sparse));
        OverviewResponse overview = service.getOverview(ACTOR, 10L);
        assertEquals(2, overview.totalKnowledge());
        // 无能力画像时已掌握为 0，不再以练习过的知识点数填充。
        assertEquals(0, overview.masteredKnowledge());
        assertEquals(1, overview.totalQuestions());
        assertEquals(90.0, overview.accuracy());
        assertEquals(0.7, overview.weeklyHours());
        assertEquals(1, overview.streakDays());

        AbilityBO weak = new AbilityBO();
        weak.setKnowledgeId(30L);
        weak.setOverallMastery(20.0);
        AbilityBO strong = new AbilityBO();
        strong.setKnowledgeId(31L);
        strong.setOverallMastery(80.0);
        AbilityBO unknown = new AbilityBO();
        unknown.setKnowledgeId(32L);
        when(abilities.selectByStudent(ACTOR.tenantId(), 10L))
                .thenReturn(List.of(strong, weak, unknown));
        assertEquals(
                List.of(20.0),
                service.getWeakPoints(ACTOR, 10L).stream()
                        .map(
                                com.shiyu.ai.education.implementation.web.dto.WeakPointResponse
                                        ::mastery)
                        .toList());
        assertEquals(7, service.getTrend(ACTOR, 10L).dates().size());
        assertEquals(7, service.getTrend(ACTOR, 10L).values().size());
        assertNotNull(service.getTrend(ACTOR, 10L));
    }

    @Test
    void overviewWeeklyHoursStreakAndMasteredFollowFieldNames() {
        LocalDate today = LocalDate.now();
        // 近 7 天窗口内：今天与昨天各 1800 秒；8 天前的 3600 秒不计入 weeklyHours，
        // 但仍计入总学习天数。连续三天（今天/昨天/前天）有记录。
        when(records.selectByStudent(ACTOR.tenantId(), 10L))
                .thenReturn(
                        List.of(
                                record(today, 1800),
                                record(today.minusDays(1), 1800),
                                record(today.minusDays(2), null),
                                record(today.minusDays(8), 3600)));
        // 掌握度达到 60（含恰好 60）计已掌握；59.9、空掌握度不计，重复知识点去重。
        when(abilities.selectByStudent(ACTOR.tenantId(), 10L))
                .thenReturn(
                        List.of(
                                ability(20L, 60.0),
                                ability(21L, 90.0),
                                ability(21L, 95.0),
                                ability(22L, 59.9),
                                ability(23L, null)));

        OverviewResponse overview = service.getOverview(ACTOR, 10L);
        assertEquals(4, overview.totalStudyDays());
        assertEquals(2, overview.masteredKnowledge());
        assertEquals(1.0, overview.weeklyHours());
        assertEquals(3, overview.streakDays());

        // 今天未学、昨天与前天学过：连续天数截至昨天，不清零。
        when(records.selectByStudent(ACTOR.tenantId(), 10L))
                .thenReturn(
                        List.of(record(today.minusDays(1), 600), record(today.minusDays(2), 600)));
        assertEquals(2, service.getOverview(ACTOR, 10L).streakDays());

        // 最近记录在 3 天前：连续已断，streakDays 为 0（不再以总学习天数填充）。
        when(records.selectByStudent(ACTOR.tenantId(), 10L))
                .thenReturn(
                        List.of(record(today.minusDays(3), 600), record(today.minusDays(4), 600)));
        OverviewResponse broken = service.getOverview(ACTOR, 10L);
        assertEquals(2, broken.totalStudyDays());
        assertEquals(0, broken.streakDays());
    }

    private static StudyRecordBO record(LocalDate day, Integer durationSec) {
        StudyRecordBO record = new StudyRecordBO();
        record.setRecordType(RecordType.LEARN);
        record.setDurationSec(durationSec);
        record.setCreateTime(day.atTime(10, 0));
        return record;
    }

    private static AbilityBO ability(Long knowledgeId, Double mastery) {
        AbilityBO ability = new AbilityBO();
        ability.setKnowledgeId(knowledgeId);
        ability.setOverallMastery(mastery);
        return ability;
    }
}
