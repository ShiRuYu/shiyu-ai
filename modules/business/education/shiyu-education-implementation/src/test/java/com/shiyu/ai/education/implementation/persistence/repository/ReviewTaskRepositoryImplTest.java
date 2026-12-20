package com.shiyu.ai.education.implementation.persistence.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.ReviewTaskBO;
import com.shiyu.ai.education.implementation.persistence.dataobject.ReviewTaskDO;
import com.shiyu.ai.education.implementation.persistence.mapper.ReviewTaskMapper;
import com.shiyu.ai.kernel.context.TenantId;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 验证复习任务新增的幂等去重：同租户同学生同知识点同复习日期已有任务时不新增并回填已存任务，
 * 无同日任务时正常插入，去重键字段缺失时不判重。
 */
class ReviewTaskRepositoryImplTest {

    private static final TenantId TENANT = new TenantId(9L);
    private static final LocalDate REVIEW_DATE = LocalDate.of(2026, 9, 10);

    private final ReviewTaskMapper mapper = mock(ReviewTaskMapper.class);
    private final ReviewTaskRepositoryImpl repository = new ReviewTaskRepositoryImpl();

    ReviewTaskRepositoryImplTest() throws Exception {
        var mapperField = ReviewTaskRepositoryImpl.class.getDeclaredField("reviewTaskMapper");
        mapperField.setAccessible(true);
        mapperField.set(repository, mapper);
    }

    private static ReviewTaskBO newTask() {
        ReviewTaskBO task = new ReviewTaskBO();
        task.setStudentId(10L);
        task.setKnowledgeId(20L);
        task.setReviewDate(REVIEW_DATE);
        task.setReviewRound(1);
        task.setStatus(0);
        return task;
    }

    @Test
    void insertReturnsExistingTaskWithoutInsertingWhenSameDayTaskExists() {
        ReviewTaskDO existing = new ReviewTaskDO();
        existing.setId(99L);
        existing.setStudentId(10L);
        existing.setKnowledgeId(20L);
        existing.setReviewDate(REVIEW_DATE);
        existing.setReviewRound(3);
        existing.setStatus(2);
        existing.setResultScore(88.0);
        existing.setCompletedAt(LocalDateTime.of(2026, 9, 10, 20, 0));
        // 存量已有重复行时取 id 最小的一条，不报错、不再新增。
        ReviewTaskDO legacyDuplicate = new ReviewTaskDO();
        legacyDuplicate.setId(100L);
        when(mapper.selectListByQuery(any(QueryWrapper.class)))
                .thenReturn(List.of(existing, legacyDuplicate));

        ReviewTaskBO task = newTask();
        int rows = repository.insert(TENANT, task);

        assertEquals(0, rows);
        assertEquals(99L, task.getId());
        assertEquals(3, task.getReviewRound());
        assertEquals(2, task.getStatus());
        assertEquals(88.0, task.getResultScore());
        assertEquals(existing.getCompletedAt(), task.getCompletedAt());
        verify(mapper, never()).insert(any());
        ArgumentCaptor<QueryWrapper> queries = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper).selectListByQuery(queries.capture());
        String sql = queries.getValue().toSQL().toLowerCase();
        assertTrue(sql.contains("tenant_id"));
        assertTrue(sql.contains("student_id"));
        assertTrue(sql.contains("knowledge_id"));
        assertTrue(sql.contains("review_date"));
    }

    @Test
    void insertInsertsWhenNoSameDayTaskExists() {
        when(mapper.selectListByQuery(any(QueryWrapper.class))).thenReturn(List.of());
        ReviewTaskDO dataObj = new ReviewTaskDO();
        when(mapper.insert(dataObj))
                .thenAnswer(
                        invocation -> {
                            dataObj.setId(100L);
                            return 1;
                        });
        ReviewTaskBO task = newTask();
        try (MockedStatic<MapstructUtils> conversions = mockStatic(MapstructUtils.class)) {
            conversions
                    .when(
                            () ->
                                    MapstructUtils.convert(
                                            any(ReviewTaskBO.class), eq(ReviewTaskDO.class)))
                    .thenReturn(dataObj);
            assertEquals(1, repository.insert(TENANT, task));
        }
        assertEquals(100L, task.getId());
        assertEquals(Long.valueOf(TENANT.value()), dataObj.getTenantId());
        verify(mapper).insert(dataObj);
    }

    @Test
    void insertSkipsDedupWhenKeyFieldMissing() {
        ReviewTaskDO dataObj = new ReviewTaskDO();
        when(mapper.insert(dataObj)).thenReturn(1);
        ReviewTaskBO task = newTask();
        task.setReviewDate(null);
        try (MockedStatic<MapstructUtils> conversions = mockStatic(MapstructUtils.class)) {
            conversions
                    .when(
                            () ->
                                    MapstructUtils.convert(
                                            any(ReviewTaskBO.class), eq(ReviewTaskDO.class)))
                    .thenReturn(dataObj);
            assertEquals(1, repository.insert(TENANT, task));
        }
        verify(mapper, never()).selectListByQuery(any(QueryWrapper.class));
        verify(mapper).insert(dataObj);
    }
}
