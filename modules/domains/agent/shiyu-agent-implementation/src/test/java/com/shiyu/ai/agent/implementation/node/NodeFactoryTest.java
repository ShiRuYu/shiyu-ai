package com.shiyu.ai.agent.implementation.node;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.shiyu.ai.agent.contract.ExecutionHistoryService;
import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.agent.implementation.node.creator.ConditionNodeCreator;
import com.shiyu.ai.agent.implementation.node.creator.DefaultNodeCreator;
import com.shiyu.ai.agent.implementation.node.creator.OutputFormatNodeCreator;
import com.shiyu.ai.agent.implementation.node.creator.RagEnhancementNodeCreator;
import com.shiyu.ai.agent.implementation.node.creator.TransformNodeCreator;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 验证 NodeFactory 单轨 Bean 创建器：自定义类型仅在创建器注册时可创建、批量创建失败不发布半成品、创建器异常如实上抛不静默降级。
 */
class NodeFactoryTest {
    private final NodeFactory factory =
            new NodeFactory(
                    List.of(
                            new DefaultNodeCreator(),
                            new RagEnhancementNodeCreator(),
                            new ConditionNodeCreator(),
                            new TransformNodeCreator(),
                            new OutputFormatNodeCreator()),
                    null);

    @Test
    void customTypeIsCreatableOnlyWhenItsCreatorIsRegistered() {
        NodeType custom = NodeType.custom("ABILITY_QUERY", "能力值查询节点", "测试扩展节点");
        NodeCreator creator = mock(NodeCreator.class);
        ServiceNode supplied = new ServiceNode();
        when(creator.getType()).thenReturn(custom);
        when(creator.create(any(NodeConfig.class))).thenReturn(supplied);
        NodeFactory withCustomCreator = new NodeFactory(List.of(creator), null);

        BaseNode created =
                withCustomCreator.createNode(
                        NodeConfig.builder().nodeId("edu-1").nodeType(custom).build());
        assertSame(supplied, created);
        assertThrows(
                IllegalArgumentException.class,
                () -> factory.createNode(custom, "edu-2", "能力值查询"));
    }

    @Test
    void createsRegistersAndRemovesDefaultNodes() {
        NodeConfig config =
                NodeConfig.builder()
                        .nodeId("start")
                        .nodeName("Start")
                        .nodeType(NodeType.DEFAULT)
                        .build();
        BaseNode node = factory.createNode(config);
        assertNotNull(node);
        assertSame(node, factory.getNode("start"));
        assertNotNull(factory.getNode("start"));
        assertTrue(factory.removeNode("start"));
        assertNull(factory.getNode("start"));
        assertFalse(factory.removeNode("missing"));
    }

    @Test
    void createsBatchesAndRejectsInvalidConfiguration() {
        NodeConfig first = NodeConfig.builder().nodeId("a").nodeType(NodeType.DEFAULT).build();
        NodeConfig second = NodeConfig.builder().nodeId("b").nodeType(NodeType.TRANSFORM).build();
        Map<String, NodeConfig> configs = new LinkedHashMap<>();
        configs.put("a", first);
        configs.put("b", second);
        assertEquals(2, factory.createNodes(configs).size());
        assertThrows(IllegalArgumentException.class, () -> factory.createNode((NodeConfig) null));
        NodeConfig missingType = NodeConfig.builder().nodeId("bad").nodeType(null).build();
        assertThrows(IllegalArgumentException.class, () -> factory.createNode(missingType));
        factory.clearNodes();
        assertTrue(factory.getAllRegisteredNodes().isEmpty());
    }

    @Test
    void nullBatchEntryReportsItsKeyWithoutPublishingEarlierNodes() {
        Map<String, NodeConfig> configs = new LinkedHashMap<>();
        configs.put("ok", NodeConfig.builder().nodeId("ok").nodeType(NodeType.DEFAULT).build());
        configs.put("missing-config", null);

        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> factory.createNodes(configs));

        assertTrue(failure.getMessage().contains("missing-config"));
        assertNull(factory.getNode("ok"));
    }

    @Test
    void createsAllDependencyFreeNodeTypesAndConvertsGenericConfig() {
        NodeType[] dependencyFreeTypes = {
            NodeType.DEFAULT,
            NodeType.RAG_ENHANCEMENT,
            NodeType.CONDITION,
            NodeType.TRANSFORM,
            NodeType.OUTPUT_FORMAT
        };
        for (NodeType type : dependencyFreeTypes) {
            BaseNode node = factory.createNode(type, "node-" + type.getCode(), type.getName());
            assertNotNull(node);
            assertEquals(
                    type == NodeType.DEFAULT ? NodeType.DEFAULT : type,
                    node.getConfig().getNodeType());
        }

        NodeConfig genericCondition =
                NodeConfig.builder()
                        .nodeId("converted")
                        .nodeName("converted")
                        .nodeType(NodeType.CONDITION)
                        .properties(Map.of("conditionExpression", "true"))
                        .build();
        BaseNode converted = factory.createNode(genericCondition);
        assertNotNull(converted);
        assertEquals("converted", converted.getConfig().getNodeId());
        assertSame(converted, factory.getNode("converted"));
    }

    @Test
    void usesBeanCreatorsAndReportsBatchFailures() {
        ExecutionHistoryService history = mock(ExecutionHistoryService.class);
        NodeCreator creator = mock(NodeCreator.class);
        ServiceNode supplied = new ServiceNode();
        when(creator.getType()).thenReturn(NodeType.INTENT);
        when(creator.create(any(NodeConfig.class))).thenReturn(supplied);
        NodeFactory withBeans = new NodeFactory(List.of(creator), history);

        BaseNode created =
                withBeans.createNode(
                        NodeConfig.builder().nodeId("intent-1").nodeType(NodeType.INTENT).build());
        assertSame(supplied, created);
        assertSame(history, created.getExecutionHistoryService());

        Map<String, NodeConfig> configs = new LinkedHashMap<>();
        configs.put("intent-1", NodeConfig.builder()
                .nodeId("intent-1").nodeType(NodeType.DEFAULT).build());
        configs.put("ok", NodeConfig.builder().nodeId("ok").nodeType(NodeType.DEFAULT).build());
        configs.put(
                "education",
                NodeConfig.builder()
                        .nodeId("education")
                        .nodeType(NodeType.custom("ABILITY_QUERY", "能力值查询节点", "测试扩展节点"))
                        .build());
        RuntimeException failure =
                assertThrows(RuntimeException.class, () -> withBeans.createNodes(configs));
        assertTrue(failure.getMessage().contains("education"));
        assertNull(withBeans.getNode("ok"), "失败的批量创建不得留下部分注册节点");
        assertSame(supplied, withBeans.getNode("intent-1"), "既有节点应保持不变");
    }

    @Test
    void beanCreatorFailurePropagatesInsteadOfSilentFallback() {
        NodeCreator failing = mock(NodeCreator.class);
        when(failing.getType()).thenReturn(NodeType.INTENT);
        when(failing.create(any(NodeConfig.class)))
                .thenThrow(new IllegalStateException("creator failed"));
        NodeFactory withFailingBean = new NodeFactory(List.of(failing), null);
        RuntimeException failure =
                assertThrows(
                        RuntimeException.class,
                        () ->
                                withFailingBean.createNode(
                                        NodeType.INTENT, "intent-fallback", "intent"));
        assertTrue(failure.getMessage().contains("intent-fallback"));
    }

    @Test
    void rejectsOptionalBusinessNodesWhenTheirBeanCreatorsAreNotInstalled() {
        for (NodeType type :
                List.of(
                        NodeType.custom("ABILITY_QUERY", "能力值查询节点", "测试扩展节点"),
                        NodeType.custom("EDUCATION_TEACH", "教学讲解节点", "测试扩展节点"),
                        NodeType.custom("EDUCATION_PRACTICE", "教育出题节点", "测试扩展节点"),
                        NodeType.custom("SCORE_ANALYSIS", "评分分析节点", "测试扩展节点"),
                        NodeType.custom("REVIEW_SCHEDULE", "复习安排节点", "测试扩展节点"),
                        NodeType.custom("PREREQ_CHECK", "前置知识检查节点", "测试扩展节点"))) {
            RuntimeException failure =
                    assertThrows(
                            RuntimeException.class,
                            () ->
                                    factory.createNode(
                                            NodeConfig.builder()
                                                    .nodeId(type.getCode())
                                                    .nodeType(type)
                                                    .build()));
            assertNotNull(failure.getMessage());
        }
    }

    /**
     * 无依赖的测试节点，用于验证工厂批量创建与注册移除。
     */
    private static final class ServiceNode extends BaseNode {

        @Override
        protected NodeOutput doExecute(NodeInput input) {
            NodeOutput output = new NodeOutput();
            output.setSuccess(true);
            return output;
        }
    }
}
