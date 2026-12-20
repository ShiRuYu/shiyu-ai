package com.shiyu.ai.agent.implementation.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.agent.contract.FailureSummary;

import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutionException;

/** 验证失败摘要的根因提取、包装保留与截断。 */
class FailureSummaryTest {

    @Test
    void summarizesRootCauseWithWrapperContext() {
        RuntimeException failure =
                new RuntimeException(
                        "节点执行失败: nodeId=intent-1, nodeName=意图识别",
                        new IllegalStateException("模型平台返回 429"));

        assertEquals(
                "[IllegalStateException] 模型平台返回 429"
                        + "（经 RuntimeException: 节点执行失败: nodeId=intent-1, nodeName=意图识别）",
                FailureSummary.summarize(failure));
    }

    @Test
    void skipsAsyncWrapperAndHandlesNullAndLongMessage() {
        assertNull(FailureSummary.summarize(null));
        assertEquals(
                "[IllegalArgumentException] bad input",
                FailureSummary.summarize(
                        new ExecutionException(new IllegalArgumentException("bad input"))));
        String longMessage = "x".repeat(5000);
        String summary = FailureSummary.summarize(new IllegalStateException(longMessage));
        assertEquals(FailureSummary.MAX_LENGTH, summary.length());
        assertTrue(summary.endsWith("…"));
    }
}
