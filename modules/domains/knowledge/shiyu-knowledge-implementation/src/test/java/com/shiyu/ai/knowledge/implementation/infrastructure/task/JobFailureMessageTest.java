package com.shiyu.ai.knowledge.implementation.infrastructure.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.io.IOException;

/** 验证任务失败落库文案带阶段与根因、脱敏路径与 URL 查询串且总长受控。 */
class JobFailureMessageTest {

    @Test
    void includesStageAndRootCause() {
        String message =
                JobFailureMessage.format(
                        "文档处理失败，请稍后重试",
                        "READING",
                        new IllegalStateException("wrap", new IOException("gone")));
        assertEquals("文档处理失败，请稍后重试 [stage=READING, error=IOException: gone]", message);
    }

    @Test
    void redactsPathsAndUrlQueriesAndCapsLength() {
        String message =
                JobFailureMessage.format(
                        "失败",
                        "EMBEDDING",
                        new RuntimeException(
                                "open /data/secret/index/file failed https://x.test/a?token=abc "
                                        + "y".repeat(2000)));
        assertFalse(message.contains("/data/secret"));
        assertFalse(message.contains("token=abc"));
        assertTrue(message.length() <= 1000);
    }

    @Test
    void handlesNullStageAndBlankMessage() {
        assertEquals(
                "失败 [error=RuntimeException]",
                JobFailureMessage.format("失败", null, new RuntimeException()));
    }
}
