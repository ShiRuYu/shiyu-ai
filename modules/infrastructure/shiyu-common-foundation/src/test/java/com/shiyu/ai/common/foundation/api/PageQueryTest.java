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
    }
}
