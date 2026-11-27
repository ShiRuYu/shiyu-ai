package com.shiyu.ai.agent.implementation.node;

import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.agent.contract.node.NodeType;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FieldKey 归属属性的一致性校验。
 *
 * <p>替代已删除的 {@code *Fields} 枚举的人工维护：归属信息现在长在键自己身上
 * （{@link FieldKey#owners()}），本测试在 CI 中强制四条规则——键名扁平（2026-11-27 定夺：
 * 只保留归属属性方案，不做前缀分层）、键字符串无重复、框架内部键不得有归属、每个节点类型至少归属一个键。
 * 归属为空的共享键（query、content……）不在归属约束内：它们是图内交接语言。
 * 教育键已移出本枚举（见 education-contract 的 EduFieldKey），不在此约束内。
 */
class FieldKeyOwnershipTest {

    @Test
    void keysAreFlat() {
        for (FieldKey fk : FieldKey.values()) {
            assertFalse(fk.key().contains("."),
                    fk + " 的键名含点分前缀，键名应保持扁平（只保留归属属性方案）");
        }
    }

    @Test
    void keyStringsAreUnique() {
        Set<String> seen = new HashSet<>();
        for (FieldKey fk : FieldKey.values()) {
            assertTrue(seen.add(fk.key()),
                    fk + " 的键字符串 \"" + fk.key() + "\" 与另一常量重复（fromKey 无法区分）");
            assertEquals(fk, FieldKey.fromKey(fk.key()),
                    "fromKey(\"" + fk.key() + "\") 应返回 " + fk);
        }
    }

    @Test
    void internalKeysHaveNoOwners() {
        for (FieldKey fk : FieldKey.values()) {
            if (fk.key().startsWith("_")) {
                assertTrue(fk.owners().isEmpty(),
                        fk + "（" + fk.key() + "）是框架内部键，不应有节点归属");
            }
        }
    }

    @Test
    void everyNodeTypeOwnsAtLeastOneKey() {
        NodeType[] types = {
            NodeType.INTENT, NodeType.RAG_RETRIEVAL, NodeType.RAG_ENHANCEMENT,
            NodeType.MEMORY_SHORT_TERM, NodeType.MEMORY_LONG_TERM, NodeType.MEMORY_RETRIEVAL,
            NodeType.LLM_CALL, NodeType.TOOL_CALL, NodeType.CONDITION, NodeType.TRANSFORM,
            NodeType.OUTPUT_FORMAT, NodeType.AGENT_CALL
        };
        for (NodeType type : types) {
            assertFalse(FieldKey.keysOwnedBy(type).isEmpty(),
                    type.getCode() + " 没有归属任何键，新增键时漏了归属或该节点类型已无键");
        }
    }

    @Test
    void keysOwnedByIsConsistentWithOwners() {
        for (FieldKey fk : FieldKey.values()) {
            for (NodeType owner : fk.owners()) {
                assertTrue(FieldKey.keysOwnedBy(owner).contains(fk),
                        fk + " 声明归属 " + owner.getCode() + "，但 keysOwnedBy 未包含它");
            }
        }
    }
}
