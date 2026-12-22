package com.shiyu.ai.agent.implementation.node;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.implementation.node.llm.LlmCallConfig;
import com.shiyu.ai.agent.implementation.node.rag.RagRetrievalConfig;
import com.shiyu.ai.agent.implementation.vo.NodeTypeMetaVO;

import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 验证 NodeTypeRegistry 作为节点类型元数据唯一数据源：内置类型 Config 类、颜色与字段元数据
 * 与原 AgentLoader / AgentAdminServiceImpl 映射一致，未注册类型回退默认值，字段元数据返回副本。
 */
class NodeTypeRegistryTest {

    @Test
    void everyBuiltInTypeHasConfigClassAndColor() {
        for (NodeType type : NodeType.values()) {
            assertNotNull(NodeTypeRegistry.configClass(type), type.getCode());
            assertTrue(NodeTypeRegistry.color(type).startsWith("#"), type.getCode());
        }
        assertEquals(13, NodeType.values().length);
    }

    @Test
    void configClassMatchesFormerLoaderMapping() {
        assertEquals(NodeConfig.class, NodeTypeRegistry.configClass(NodeType.DEFAULT));
        assertEquals(LlmCallConfig.class, NodeTypeRegistry.configClass(NodeType.LLM_CALL));
        assertEquals(
                RagRetrievalConfig.class, NodeTypeRegistry.configClass(NodeType.RAG_RETRIEVAL));
        // 未注册的自定义类型回退基础 NodeConfig，与原 switch default 一致
        assertEquals(
                NodeConfig.class,
                NodeTypeRegistry.configClass(NodeType.custom("CUSTOM_X", "自定义", "")));
    }

    @Test
    void colorMatchesFormerAdminMapping() {
        assertEquals("#FF9800", NodeTypeRegistry.color(NodeType.INTENT));
        assertEquals("#4CAF50", NodeTypeRegistry.color(NodeType.LLM_CALL));
        assertEquals("#2196F3", NodeTypeRegistry.color(NodeType.RAG_RETRIEVAL));
        assertEquals("#2196F3", NodeTypeRegistry.color(NodeType.RAG_ENHANCEMENT));
        assertEquals("#795548", NodeTypeRegistry.color(NodeType.MEMORY_LONG_TERM));
        assertEquals("#795548", NodeTypeRegistry.color(NodeType.MEMORY_RETRIEVAL));
        assertEquals("#E91E63", NodeTypeRegistry.color(NodeType.AGENT_CALL));
        assertEquals("#757575", NodeTypeRegistry.color(NodeType.DEFAULT));
        assertEquals(
                "#757575", NodeTypeRegistry.color(NodeType.custom("CUSTOM_X", "自定义", "")));
    }

    @Test
    void fieldMetasMatchFormerAdminDefinitions() {
        assertEquals(
                List.of(
                        "spaceIds",
                        "sourceTypes",
                        "retrievalMode",
                        "candidateTopK",
                        "topK",
                        "scoreThreshold",
                        "enableRerank",
                        "rerankTopK"),
                keys(NodeTypeRegistry.fieldMetas(NodeType.RAG_RETRIEVAL)));
        // 工具结果不缓存，注册表不再提供 enableCache 字段。
        assertEquals(
                List.of("toolName", "toolType", "requireApproval", "toolTimeout"),
                keys(NodeTypeRegistry.fieldMetas(NodeType.TOOL_CALL)));
        assertEquals(9, NodeTypeRegistry.fieldMetas(NodeType.LLM_CALL).size());
        assertEquals(4, NodeTypeRegistry.fieldMetas(NodeType.INTENT).size());
        // 原 buildFieldMetas default 分支：无字段元数据
        assertTrue(NodeTypeRegistry.fieldMetas(NodeType.DEFAULT).isEmpty());
        assertTrue(NodeTypeRegistry.fieldMetas(NodeType.MEMORY_LONG_TERM).isEmpty());
        assertTrue(NodeTypeRegistry.fieldMetas(NodeType.MEMORY_RETRIEVAL).isEmpty());
        assertTrue(
                NodeTypeRegistry.fieldMetas(NodeType.custom("CUSTOM_X", "自定义", "")).isEmpty());

        NodeTypeMetaVO.FieldMeta spaceIds =
                NodeTypeRegistry.fieldMetas(NodeType.RAG_RETRIEVAL).get(0);
        assertEquals("/api/knowledge/spaces/options", spaceIds.getSource().getUrl());
        NodeTypeMetaVO.FieldMeta platform =
                NodeTypeRegistry.fieldMetas(NodeType.LLM_CALL).get(0);
        assertEquals("/api/model/platforms/enabled", platform.getSource().getUrl());
        NodeTypeMetaVO.FieldMeta model =
                NodeTypeRegistry.fieldMetas(NodeType.LLM_CALL).get(1);
        assertEquals(
                "/api/model/model-configurations/platform/by-code?platformCode={platform}",
                model.getSource().getUrl());
    }

    @Test
    void fieldMetasReturnsIndependentCopies() {
        List<NodeTypeMetaVO.FieldMeta> first = NodeTypeRegistry.fieldMetas(NodeType.LLM_CALL);
        first.get(0).setLabel("被篡改");
        first.get(0).getSource().setUrl("/tampered");

        List<NodeTypeMetaVO.FieldMeta> second = NodeTypeRegistry.fieldMetas(NodeType.LLM_CALL);
        assertEquals("AI平台", second.get(0).getLabel());
        assertEquals("/api/model/platforms/enabled", second.get(0).getSource().getUrl());
    }

    private static List<String> keys(List<NodeTypeMetaVO.FieldMeta> fields) {
        return fields.stream().map(NodeTypeMetaVO.FieldMeta::getKey).toList();
    }
}
