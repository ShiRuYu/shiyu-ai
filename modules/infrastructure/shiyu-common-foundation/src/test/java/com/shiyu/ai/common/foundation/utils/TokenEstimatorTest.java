package com.shiyu.ai.common.foundation.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * 验证 TokenEstimator：中文约 1 token/1.5 字，其他字符约 1 token/4 字符；与 model 模块
 * LangChain4jEmbeddingService 原有的中文感知口径一致。实现已下沉 shared-kernel（contract 不能
 * 依赖 foundation），本类验证 foundation 门面委托后口径不变。
 */
class TokenEstimatorTest {

    @Test
    void nullAndEmptyReturnZero() {
        assertEquals(0, TokenEstimator.estimateTokens(null));
        assertEquals(0, TokenEstimator.estimateTokens(""));
    }

    @Test
    void pureEnglishCountsOneTokenPerFourChars() {
        assertEquals(1, TokenEstimator.estimateTokens("abcd"));
        assertEquals(3, TokenEstimator.estimateTokens("Hello world"));
    }

    @Test
    void pureChineseCountsOneTokenPerOneAndHalfChars() {
        // 4 个汉字：ceil(4 / 1.5) = 3；旧 length()/4 口径只给 1，低估约 2.7 倍。
        assertEquals(3, TokenEstimator.estimateTokens("你好世界"));
        assertEquals(2, TokenEstimator.estimateTokens("你好吗"));
        assertEquals(67, TokenEstimator.estimateTokens("你".repeat(100)));
    }

    @Test
    void mixedChineseAndEnglishAddsBothParts() {
        // 2 个汉字 + 5 个英文字符：ceil(2/1.5 + 5/4) = ceil(2.583) = 3。
        assertEquals(3, TokenEstimator.estimateTokens("你好world"));
        // 4 个汉字 + 11 个其他字符：ceil(4/1.5 + 11/4) = ceil(5.417) = 6。
        assertEquals(6, TokenEstimator.estimateTokens("你好世界Hello world"));
    }

    @Test
    void truncateDelegatesWithSameRate() {
        assertEquals("1234", TokenEstimator.truncateToTokenBudget("1234567890", 1));
        assertEquals("你", TokenEstimator.truncateToTokenBudget("你好世界你好世界", 1));
    }
}
