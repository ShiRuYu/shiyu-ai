package com.shiyu.ai.agent.implementation.node;

import com.shiyu.ai.agent.contract.ExecutionHistoryService;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeExecutionPolicy;
import com.shiyu.ai.agent.contract.node.NodeType;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 节点工厂：经契约 {@code NodeCreator} Bean 创建节点实例（唯一创建机制），
 * 并维护已创建节点的注册表供按 ID 查询与移除。节点依赖由创建器构造注入，
 * 不再提供创建后反射注入服务的入口。
 */
@Slf4j
@Component
@SuppressWarnings("this-escape")
public class NodeFactory {
    /**
     * instanceFactory 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final NodeInstanceFactory instanceFactory;
    /**
     * nodeStore 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final RegisteredNodeStore nodeStore;

    /**
     * 执行 Node 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param beanNodeCreators 用于完成本次业务处理的 beanNodeCreators 参数。
     * @param executionHistoryService 用于完成本次业务处理的 executionHistoryService 参数。
     */
    public NodeFactory(
            List<com.shiyu.ai.agent.contract.node.creator.NodeCreator> beanNodeCreators,
            ExecutionHistoryService executionHistoryService) {
        this(beanNodeCreators, executionHistoryService, null);
    }

    /**
     * 创建节点工厂并注入节点重试/超时策略，创建出的每个节点共用同一策略组件。
     *
     * @param beanNodeCreators 容器管理的节点创建器
     * @param executionHistoryService 节点执行历史记录服务
     * @param executionPolicy 节点重试/超时策略，与图执行共用同一 Bean
     */
    @Autowired
    public NodeFactory(
            List<com.shiyu.ai.agent.contract.node.creator.NodeCreator> beanNodeCreators,
            ExecutionHistoryService executionHistoryService,
            NodeExecutionPolicy executionPolicy) {
        this.instanceFactory =
                new NodeInstanceFactory(beanNodeCreators, executionHistoryService, executionPolicy);
        this.nodeStore = new RegisteredNodeStore();
    }

    /**
     * 创建或保存 Node 相关业务数据，并返回处理结果。
     *
     * @param config 用于完成本次业务处理的 config 参数。
     * @return 返回 Node 相关操作生成的结果数据。
     */
    public BaseNode createNode(NodeConfig config) {
        BaseNode node = instanceFactory.create(config);
        if (config.getNodeId() != null && !config.getNodeId().isEmpty()) {
            nodeStore.put(config.getNodeId(), node);
        }
        return node;
    }

    /**
     * 查询 Node 相关业务数据，并返回处理结果。
     *
     * @param nodeId 用于定位node的标识。
     * @return 返回 Node 相关操作生成的结果数据。
     */
    public BaseNode getNode(String nodeId) {
        return nodeStore.get(nodeId);
    }

    /**
     * 删除或移除 Node 相关业务数据，并返回处理结果。
     *
     * @param nodeId 用于定位node的标识。
     * @return 返回本次条件判断是否成立。
     */
    public boolean removeNode(String nodeId) {
        boolean removed = nodeStore.remove(nodeId);
        if (removed) {
            log.debug("节点已移除：nodeIdPresent={}", nodeId != null);
        }
        return removed;
    }

    /**
     * 删除或移除 Node 相关业务操作，并维护必要的状态和协作关系。
     */
    public void clearNodes() {
        nodeStore.clear();
        log.info("已清空所有已注册的节点");
    }

    /**
     * 创建或保存 Node 相关业务数据，并返回处理结果。
     *
     * @param configs 用于完成本次业务处理的 configs 参数。
     * @return 返回 Node 相关操作生成的结果数据。
     */
    public Map<String, BaseNode> createNodes(Map<String, NodeConfig> configs) {
        Map<String, BaseNode> nodes = new HashMap<>();
        List<String> errors = new ArrayList<>();
        for (Map.Entry<String, NodeConfig> entry : configs.entrySet()) {
            NodeConfig config = entry.getValue();
            String nodeId = config == null ? entry.getKey() : config.getNodeId();
            try {
                nodes.put(nodeId, instanceFactory.create(config));
            } catch (Exception exception) {
                log.error(
                        "创建节点失败：nodeIdPresent={}, errorType={}, errorMessageLength={}",
                        nodeId != null,
                        exception.getClass().getSimpleName(),
                        messageLength(exception));
                errors.add(nodeId + ": " + exception.getMessage());
            }
        }
        if (!errors.isEmpty()) {
            throw new RuntimeException("部分节点创建失败：" + String.join("; ", errors));
        }
        nodes.forEach((nodeId, node) -> {
            if (nodeId != null && !nodeId.isEmpty()) {
                nodeStore.put(nodeId, node);
            }
        });
        return nodes;
    }

    /**
     * 查询 Node 相关业务数据，并返回处理结果。
     *
     * @return 返回 Node 相关操作生成的结果数据。
     */
    public Map<String, BaseNode> getAllRegisteredNodes() {
        return nodeStore.snapshot();
    }

    /**
     * 创建或保存 Node 相关业务数据，并返回处理结果。
     *
     * @param nodeType 用于完成本次业务处理的 nodeType 参数。
     * @param nodeId 用于定位node的标识。
     * @param nodeName 用于完成本次业务处理的 nodeName 参数。
     * @param initializer 用于完成本次业务处理的 initializer 参数。
     * @return 返回 Node 相关操作生成的结果数据。
     */
    public BaseNode createNode(
            NodeType nodeType,
            String nodeId,
            String nodeName,
            java.util.function.Consumer<NodeConfig> initializer) {
        if (!instanceFactory.supports(nodeType)) {
            throw new IllegalArgumentException("不支持的节点类型：" + nodeType.getName());
        }
        try {
            NodeConfig config =
                    NodeTypeRegistry.configClass(nodeType).getDeclaredConstructor().newInstance();
            config.setNodeId(nodeId);
            config.setNodeName(nodeName);
            config.setNodeType(nodeType);
            if (initializer != null) {
                initializer.accept(config);
            }
            return createNode(config);
        } catch (Exception exception) {
            log.error(
                    "创建节点失败：nodeIdPresent={}, nodeTypePresent={}, errorType={},"
                            + " errorMessageLength={}",
                    nodeId != null,
                    nodeType != null && nodeType.getName() != null,
                    exception.getClass().getSimpleName(),
                    messageLength(exception));
            throw new RuntimeException("创建节点失败：" + nodeId, exception);
        }
    }

    /**
     * 创建或保存 Node 相关业务数据，并返回处理结果。
     *
     * @param nodeType 用于完成本次业务处理的 nodeType 参数。
     * @param nodeId 用于定位node的标识。
     * @param nodeName 用于完成本次业务处理的 nodeName 参数。
     * @return 返回 Node 相关操作生成的结果数据。
     */
    public BaseNode createNode(NodeType nodeType, String nodeId, String nodeName) {
        return createNode(nodeType, nodeId, nodeName, null);
    }

    private static int messageLength(Exception exception) {
        return exception.getMessage() == null ? 0 : exception.getMessage().length();
    }
}
