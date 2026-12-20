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
     * 按节点类型分发到对应 {@code NodeCreator} 并装配执行策略的实例工厂。
     */
    private final NodeInstanceFactory instanceFactory;
    /**
     * 已创建节点的注册表，按节点 ID 索引，供查询与移除。
     */
    private final RegisteredNodeStore nodeStore;

    /**
     * 创建节点工厂（不注入重试/超时策略，节点使用默认执行行为）。
     *
     * @param beanNodeCreators 容器管理的节点创建器，按其声明的节点类型分发
     * @param executionHistoryService 节点执行历史记录服务，注入每个创建出的节点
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
     * 按配置的节点类型创建节点实例；配置带非空节点 ID 时同时注册进注册表，
     * 可经 {@link #getNode(String)} 取回。
     *
     * @param config 节点配置，其节点类型决定由哪个创建器构建
     * @return 新创建的节点实例
     */
    public BaseNode createNode(NodeConfig config) {
        BaseNode node = instanceFactory.create(config);
        if (config.getNodeId() != null && !config.getNodeId().isEmpty()) {
            nodeStore.put(config.getNodeId(), node);
        }
        return node;
    }

    /**
     * 按 ID 取已注册的节点。
     *
     * @param nodeId 节点 ID
     * @return 已注册的节点；未注册时返回 null
     */
    public BaseNode getNode(String nodeId) {
        return nodeStore.get(nodeId);
    }

    /**
     * 从注册表移除指定节点（不影响已持有该实例的调用方）。
     *
     * @param nodeId 节点 ID
     * @return 原本存在并已移除时为 true，不存在时为 false
     */
    public boolean removeNode(String nodeId) {
        boolean removed = nodeStore.remove(nodeId);
        if (removed) {
            log.debug("节点已移除：nodeIdPresent={}", nodeId != null);
        }
        return removed;
    }

    /**
     * 清空注册表中的全部节点。
     */
    public void clearNodes() {
        nodeStore.clear();
        log.info("已清空所有已注册的节点");
    }

    /**
     * 批量按配置创建节点，全部成功后才统一注册进注册表；任一创建失败时
     * 收集全部失败原因并抛异常，此时不注册任何节点。
     *
     * @param configs 节点配置集合，键为节点 ID（配置为 null 时以键作为 ID）
     * @return 节点 ID 到新创建节点的映射
     * @throws RuntimeException 存在创建失败的节点时，消息汇总各失败节点与原因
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
     * 返回注册表中全部节点的快照，修改返回值不影响注册表本身。
     *
     * @return 节点 ID 到节点的映射快照
     */
    public Map<String, BaseNode> getAllRegisteredNodes() {
        return nodeStore.snapshot();
    }

    /**
     * 按节点类型反射实例化其配置类、填入 ID/名称/类型并经初始化回调补充
     * 类型特有配置后创建节点，节点同时注册进注册表。
     *
     * @param nodeType 节点类型，决定配置类与创建器；无对应创建器时抛异常
     * @param nodeId 节点 ID
     * @param nodeName 节点名称
     * @param initializer 配置初始化回调，可为 null
     * @return 新创建并已注册的节点实例
     * @throws IllegalArgumentException 节点类型无对应创建器时
     * @throws RuntimeException 配置类实例化或节点创建失败时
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
     * 按节点类型以默认配置创建并注册节点，等价于初始化回调为 null 的
     * {@link #createNode(NodeType, String, String, java.util.function.Consumer)}。
     *
     * @param nodeType 节点类型，决定配置类与创建器
     * @param nodeId 节点 ID
     * @param nodeName 节点名称
     * @return 新创建并已注册的节点实例
     */
    public BaseNode createNode(NodeType nodeType, String nodeId, String nodeName) {
        return createNode(nodeType, nodeId, nodeName, null);
    }

    private static int messageLength(Exception exception) {
        return exception.getMessage() == null ? 0 : exception.getMessage().length();
    }
}
