package com.shiyu.ai.knowledge.implementation.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * 验证文档生命周期、解析、任务状态与阶段枚举的编码解析和未知值严格处理。
 */
class DocumentStatusEnumTest {

    @Test
    void parsesLifecycleCodesCaseInsensitively() {
        assertEquals(DocumentLifecycleStatus.DRAFT, DocumentLifecycleStatus.fromCode("draft"));
        assertEquals(
                DocumentLifecycleStatus.PUBLISHED, DocumentLifecycleStatus.fromCode(" PUBLISHED "));
        assertEquals("REVIEWING", DocumentLifecycleStatus.REVIEWING.code());
        assertNull(DocumentLifecycleStatus.fromCode(null));
        assertNull(DocumentLifecycleStatus.fromCode(" "));
        assertThrows(
                IllegalArgumentException.class, () -> DocumentLifecycleStatus.fromCode("READY"));
    }

    @Test
    void parsesParseStatusCodes() {
        assertEquals(DocumentParseStatus.PENDING, DocumentParseStatus.fromCode("pending"));
        assertEquals(DocumentParseStatus.READY, DocumentParseStatus.fromCode("READY"));
        assertEquals(DocumentParseStatus.FAILED, DocumentParseStatus.fromCode("FAILED"));
        assertNull(DocumentParseStatus.fromCode(null));
        assertThrows(
                IllegalArgumentException.class, () -> DocumentParseStatus.fromCode("SUCCEEDED"));
    }

    @Test
    void parsesJobStatusCodes() {
        assertEquals(IngestionJobStatus.RUNNING, IngestionJobStatus.fromCode("running"));
        assertEquals(IngestionJobStatus.SUCCEEDED, IngestionJobStatus.fromCode("SUCCEEDED"));
        assertEquals(IngestionJobStatus.CANCELLED, IngestionJobStatus.fromCode("CANCELLED"));
        assertNull(IngestionJobStatus.fromCode(""));
        assertThrows(IllegalArgumentException.class, () -> IngestionJobStatus.fromCode("QUEUED"));
    }

    @Test
    void parsesJobStageCodesIncludingSeedValue() {
        assertEquals(IngestionJobStage.QUEUED, IngestionJobStage.fromCode("queued"));
        assertEquals(
                IngestionJobStage.WAITING_FOR_SPACE_LEASE,
                IngestionJobStage.fromCode("WAITING_FOR_SPACE_LEASE"));
        assertEquals(IngestionJobStage.INDEXED, IngestionJobStage.fromCode("INDEXED"));
        assertNull(IngestionJobStage.fromCode(null));
        assertThrows(IllegalArgumentException.class, () -> IngestionJobStage.fromCode("PENDING"));
    }
}
