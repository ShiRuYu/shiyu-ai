package com.shiyu.ai.memory.implementation.domain.magma.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.shiyu.ai.memory.contract.model.*;

import org.junit.jupiter.api.Test;

/**
 * 验证记忆查询意图推断：因果问题、时间问题识别，其余默认语义意图。
 */
class MemoryQueryIntentTest {
    @Test
    void infersCausalQuestions() {
        assertEquals(MemoryQueryIntent.CAUSAL, MemoryQueryIntent.infer("why did this happen?"));
    }

    @Test
    void infersTemporalQuestions() {
        assertEquals(
                MemoryQueryIntent.TEMPORAL,
                MemoryQueryIntent.infer("what happened before the review?"));
    }

    @Test
    void defaultsToSemantic() {
        assertEquals(
                MemoryQueryIntent.SEMANTIC, MemoryQueryIntent.infer("similar study experience"));
    }
}
