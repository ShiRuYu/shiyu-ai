package com.shiyu.ai.knowledge.implementation.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.shiyu.ai.knowledge.contract.model.RetrievalMode;

import org.junit.jupiter.api.Test;

/**
 * 验证关系类型与检索模式枚举的编码解析、别名兼容和未知值处理。
 */
class RelationTypeEnumTest {

    @Test
    void parsesGraphRelationCodesCaseInsensitively() {
        assertEquals(RelationType.PRE, RelationType.fromCode("pre"));
        assertEquals(RelationType.BELONG, RelationType.fromCode(" BELONG "));
        assertNull(RelationType.fromCode("UNKNOWN"));
        assertNull(RelationType.fromCode(null));
        assertNull(RelationType.fromCode(" "));
    }

    @Test
    void parsesDocumentRelationCodes() {
        assertEquals(DocumentRelationType.RELATED_TO, DocumentRelationType.fromCode("related_to"));
        assertEquals(DocumentRelationType.SUPERSEDES, DocumentRelationType.fromCode("SUPERSEDES"));
        assertNull(DocumentRelationType.fromCode("SUPPORTS"));
    }

    @Test
    void parsesAssociationCodes() {
        assertEquals(
                KnowledgeDocRelationType.PRIMARY_SOURCE,
                KnowledgeDocRelationType.fromCode("PRIMARY_SOURCE"));
        assertEquals(KnowledgeDocRelationType.SUPPORTS, KnowledgeDocRelationType.fromCode("supports"));
        assertNull(KnowledgeDocRelationType.fromCode("PRIMARY"));
        assertNull(KnowledgeDocRelationType.fromCode("REFERENCES"));
    }

    @Test
    void parsesRetrievalModeWithSemanticAlias() {
        assertEquals(RetrievalMode.VECTOR, RetrievalMode.fromCode("SEMANTIC"));
        assertEquals(RetrievalMode.KEYWORD, RetrievalMode.fromCode(" keyword "));
        assertNull(RetrievalMode.fromCode("INVALID"));
        assertNull(RetrievalMode.fromCode(null));
    }
}
