package com.shiyu.ai.conversation.implementation.application;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.shiyu.ai.model.contract.model.ChatErrorCode;

import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeoutException;

/** 验证失败分类码稳定：HTTP 状态、超时、取消、配置缺失可判定，类名与自由文本不落码列。 */
class ChatErrorCodeTest {
    @Test
    void classifiesHttpStatusFromMessage() {
        assertEquals(
                ChatErrorCode.UPSTREAM_AUTH,
                ChatErrorCode.classify(new RuntimeException("DeepSeek HTTP 401")));
        assertEquals(
                ChatErrorCode.UPSTREAM_RATE_LIMIT,
                ChatErrorCode.classify(new RuntimeException("DeepSeek HTTP 429 retry-after=5")));
        assertEquals(
                ChatErrorCode.UPSTREAM_SERVER_ERROR,
                ChatErrorCode.classify(new RuntimeException("status code: 503")));
    }

    @Test
    void classifiesTimeoutCancelAndConfig() {
        assertEquals(
                ChatErrorCode.UPSTREAM_TIMEOUT,
                ChatErrorCode.classify(new IllegalStateException("attempt timed out", new TimeoutException())));
        assertEquals(
                ChatErrorCode.CANCELLED,
                ChatErrorCode.classify(new RuntimeException("request interrupted")));
        assertEquals(
                ChatErrorCode.CONFIG_MISSING,
                ChatErrorCode.classify(new IllegalStateException("model is unavailable")));
    }

    @Test
    void normalizePreservesStableCodesAndReclassifiesFreeText() {
        assertEquals("QUOTA_RESERVATION_EXPIRED", ChatErrorCode.normalize("QUOTA_RESERVATION_EXPIRED", null));
        assertEquals("SERVICE_RESTART", ChatErrorCode.normalize("SERVICE_RESTART", null));
        assertEquals("PROVIDER_FAILED", ChatErrorCode.normalize("model call failed", "model call failed"));
        assertEquals("CONFLICT", ChatErrorCode.normalize("conversation_modified", null));
        assertEquals("INTERNAL_ERROR", ChatErrorCode.classify(new IllegalStateException("boom")).code());
    }
}
