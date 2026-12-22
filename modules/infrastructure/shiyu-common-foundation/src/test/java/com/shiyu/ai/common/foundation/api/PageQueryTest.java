package com.shiyu.ai.common.foundation.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * 验证分页请求的起始索引计算与默认值。
 */
class PageQueryTest {

    @Test
    void firstNumDefaultsToFirstPage() {
        assertThat(new PageQuery().getFirstNum()).isEqualTo(0);
    }

    @Test
    void firstNumUsesExplicitPageAndSize() {
        assertThat(new PageQuery(20, 3).getFirstNum()).isEqualTo(40);
        assertThat(new PageQuery(10, 1).getFirstNum()).isEqualTo(0);
        assertThat(new PageQuery(10, 2).getFirstNum()).isEqualTo(10);
    }

    @Test
    void defaultsAreOneAndTen() {
        assertThat(PageQuery.DEFAULT_PAGE_NUM).isEqualTo(1);
        assertThat(PageQuery.DEFAULT_PAGE_SIZE).isEqualTo(10);
        assertThat(PageQuery.MAX_PAGE_SIZE).isEqualTo(100);
    }

    @Test
    void gettersNormalizeNullNonPositiveAndOversized() {
        assertThat(new PageQuery().getPageNum()).isEqualTo(1);
        assertThat(new PageQuery().getPageSize()).isEqualTo(10);
        assertThat(new PageQuery(0, 0).getPageSize()).isEqualTo(10);
        assertThat(new PageQuery(0, 0).getPageNum()).isEqualTo(1);
        assertThat(new PageQuery(-5, -3).getPageSize()).isEqualTo(10);
        assertThat(new PageQuery(-5, -3).getPageNum()).isEqualTo(1);
        assertThat(new PageQuery(10_000, 2).getPageSize()).isEqualTo(100);
        assertThat(new PageQuery(50, 2).getPageSize()).isEqualTo(50);
        PageQuery query = new PageQuery();
        query.setPageSize(Integer.MAX_VALUE);
        query.setPageNum(-1);
        assertThat(query.getPageSize()).isEqualTo(100);
        assertThat(query.getPageNum()).isEqualTo(1);
    }

    @Test
    void staticNormalizersClampExternalInput() {
        assertThat(PageQuery.normalizePageNum(0)).isEqualTo(1);
        assertThat(PageQuery.normalizePageNum(-9)).isEqualTo(1);
        assertThat(PageQuery.normalizePageNum(3)).isEqualTo(3);
        assertThat(PageQuery.normalizePageSize(0)).isEqualTo(10);
        assertThat(PageQuery.normalizePageSize(-9)).isEqualTo(10);
        assertThat(PageQuery.normalizePageSize(101)).isEqualTo(100);
        assertThat(PageQuery.normalizePageSize((Number) null)).isEqualTo(10);
        assertThat(PageQuery.normalizePageNum((Number) null)).isEqualTo(1);
        assertThat(PageQuery.normalizePageSize((Number) 10_000L)).isEqualTo(100);
    }

    @Test
    void orNullNormalizersPreserveInternalNoPagingSemantics() {
        assertThat(PageQuery.normalizePageNumOrNull(null)).isNull();
        assertThat(PageQuery.normalizePageSizeOrNull(null)).isNull();
        assertThat(PageQuery.normalizePageNumOrNull(0)).isEqualTo(1);
        assertThat(PageQuery.normalizePageSizeOrNull(0)).isEqualTo(10);
        assertThat(PageQuery.normalizePageSizeOrNull(10_000)).isEqualTo(100);
        assertThat(PageQuery.normalizePageNumOrNull(Long.MAX_VALUE))
                .isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    void firstNumUsesNormalizedValuesAndCapsOverflow() {
        assertThat(new PageQuery(10_000, 2).getFirstNum()).isEqualTo(100);
        assertThat(new PageQuery(10, -3).getFirstNum()).isEqualTo(0);
        assertThat(new PageQuery(100, Integer.MAX_VALUE).getFirstNum())
                .isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    void clampLimitBoundsTopKStyleInput() {
        assertThat(PageQuery.clampLimit(0, 100)).isEqualTo(1);
        assertThat(PageQuery.clampLimit(-5, 100)).isEqualTo(1);
        assertThat(PageQuery.clampLimit(5, 100)).isEqualTo(5);
        assertThat(PageQuery.clampLimit(10_000, 100)).isEqualTo(100);
    }
}
