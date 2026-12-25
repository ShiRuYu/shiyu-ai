package com.shiyu.ai.kernel.text;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * 验证 TokenEstimator：中文约 1 token/1.5 字，其他字符约 1 token/4 字符；按预算截断与估算同口径。
 * foundation 门面与此共用同一实现，其测试保留相同断言防门面漂移。
 */
class TokenEstimatorTest {

    @Test
    void nullAndEmptyEstimateToZero() {
        assertEquals(0, TokenEstimator.estimateTokens(null));
        assertEquals(0, TokenEstimator.estimateTokens(""));
    }

    @Test
    void asciiEstimatesOneTokenPerFourChars() {
        assertEquals(1, TokenEstimator.estimateTokens("abcd"));
        assertEquals(3, TokenEstimator.estimateTokens("Hello world"));
    }

    @Test
    void chineseEstimatesOneTokenPerOneAndHalfChars() {
        // 4 个汉字：ceil(4 / 1.5) = 3；旧 length()/4 口径只给 1，低估约 2.7 倍。
        assertEquals(3, TokenEstimator.estimateTokens("你好世界"));
        assertEquals(2, TokenEstimator.estimateTokens("你好吗"));
        assertEquals(67, TokenEstimator.estimateTokens("你".repeat(100)));
    }

    @Test
    void mixedTextCombinesBothRates() {
        // 2 个汉字 + 5 个英文字符：ceil(2/1.5 + 5/4) = ceil(2.583) = 3。
        assertEquals(3, TokenEstimator.estimateTokens("你好world"));
        // 4 个汉字 + 11 个其他字符：ceil(4/1.5 + 11/4) = ceil(5.417) = 6。
        assertEquals(6, TokenEstimator.estimateTokens("你好世界Hello world"));
    }

    @Test
    void truncateKeepsLongestPrefixWithinBudget() {
        assertEquals("", TokenEstimator.truncateToTokenBudget(null, 10));
        assertEquals("", TokenEstimator.truncateToTokenBudget("你好世界", 0));
        assertEquals("你好世界", TokenEstimator.truncateToTokenBudget("你好世界", 3));
        // 预算 1：ASCII 可留 4 字符，中文只能留 1 字（2 字已估 2 token），不再按 budget*4 放行。
        assertEquals("1234", TokenEstimator.truncateToTokenBudget("1234567890", 1));
        assertEquals("你", TokenEstimator.truncateToTokenBudget("你好世界你好世界", 1));
        assertEquals("你好世", TokenEstimator.truncateToTokenBudget("你好世界你好世界", 2));
    }
}
