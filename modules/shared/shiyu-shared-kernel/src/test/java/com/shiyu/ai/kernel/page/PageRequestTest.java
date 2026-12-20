package com.shiyu.ai.kernel.page;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * 验证分页请求：页码从 1 起、页大小有界、数据库偏移计算无歧义。
 */
class PageRequestTest {

    @Test
    void pageNumberStartsAtOneAndPageSizeIsBounded() {
        assertThrows(IllegalArgumentException.class, () -> new PageRequest(0, 20));
        assertThrows(IllegalArgumentException.class, () -> new PageRequest(1, 0));
        assertThrows(IllegalArgumentException.class, () -> new PageRequest(1, 201));
    }

    @Test
    void calculatesDatabaseOffsetWithoutAmbiguity() {
        assertEquals(40L, new PageRequest(3, 20).offset());
    }
}
