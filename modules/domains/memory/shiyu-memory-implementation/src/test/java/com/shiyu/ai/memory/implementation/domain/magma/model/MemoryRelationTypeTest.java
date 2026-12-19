package com.shiyu.ai.memory.implementation.domain.magma.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.shiyu.ai.memory.contract.model.MemoryRelationType;

import org.junit.jupiter.api.Test;

/**
 * 验证记忆关系类型枚举的小写编码保持与持久化/API 存量值一致，未知值严格抛错。
 */
class MemoryRelationTypeTest {

    @Test
    void codeKeepsLowercasePersistedValues() {
        assertEquals("after", MemoryRelationType.after.code());
        assertEquals("before", MemoryRelationType.before.code());
        assertEquals("about", MemoryRelationType.about.code());
        assertEquals("similar", MemoryRelationType.similar.code());
        assertEquals("causes", MemoryRelationType.causes.code());
        assertEquals("about", MemoryRelationType.about.name());
    }

    @Test
    void parsesCodesCaseInsensitivelyAndRejectsUnknown() {
        assertEquals(MemoryRelationType.about, MemoryRelationType.fromCode("about"));
        assertEquals(MemoryRelationType.causes, MemoryRelationType.fromCode(" CAUSES "));
        assertThrows(IllegalArgumentException.class, () -> MemoryRelationType.fromCode("links"));
        assertThrows(IllegalArgumentException.class, () -> MemoryRelationType.fromCode(null));
        assertThrows(IllegalArgumentException.class, () -> MemoryRelationType.fromCode(" "));
    }
}
