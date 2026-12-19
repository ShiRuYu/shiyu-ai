package com.shiyu.ai.agent.implementation.node;

import cn.hutool.core.bean.BeanUtil;

import com.shiyu.ai.agent.contract.ExecutionHistoryService;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeExecutionPolicy;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;

import lombok.extern.slf4j.Slf4j;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 节点实例创建的唯一路径：按类型查契约 {@link NodeCreator}（容器 Bean，含无依赖
 * 类型的创建器与业务域自定义类型），把通用配置转换为该类型的 Config 类后创建，
 * 再统一注入执行历史服务与重试/超时策略。没有创建器的类型直接拒绝，
 * 创建器抛错如实上抛，不再静默降级为无依赖实例。
 */
@Slf4j
final class NodeInstanceFactory {

    /** 按节点类型索引的创建器；同类型多个时保留先注册者，与原线性查找一致。 */
    private final Map<NodeType, NodeCreator> creatorsByType;

    /** 节点执行历史记录服务，创建节点时注入；为空时节点不记录历史。 */
    private final ExecutionHistoryService executionHistoryService;

    /** 节点重试/超时策略，创建节点时注入；为空时节点保留共享单例兜底。 */
    private final NodeExecutionPolicy executionPolicy;

    NodeInstanceFactory(
            List<NodeCreator> nodeCreators,
            ExecutionHistoryService executionHistoryService,
            NodeExecutionPolicy executionPolicy) {
        Map<NodeType, NodeCreator> indexed = new LinkedHashMap<>();
        if (nodeCreators != null) {
            for (NodeCreator creator : nodeCreators) {
                indexed.putIfAbsent(creator.getType(), creator);
            }
        }
        this.creatorsByType = Map.copyOf(indexed);
        this.executionHistoryService = executionHistoryService;
        this.executionPolicy = executionPolicy;
    }

    /** 该类型是否有已注册的创建器。 */
    boolean supports(NodeType nodeType) {
        return nodeType != null && creatorsByType.containsKey(nodeType);
    }

    BaseNode create(NodeConfig sourceConfig) {
        if (sourceConfig == null) {
            throw new IllegalArgumentException("节点配置不能为空");
        }
        NodeType nodeType = sourceConfig.getNodeType();
        if (nodeType == null) {
            throw new IllegalArgumentException("节点类型不能为空");
        }
        NodeCreator creator = creatorsByType.get(nodeType);
        if (creator == null) {
            throw new IllegalArgumentException("不支持的节点类型：" + nodeType.getName());
        }
        try {
            NodeConfig config = sourceConfig;
            Class<? extends NodeConfig> configClass = NodeTypeRegistry.configClass(nodeType);
            if (!configClass.isInstance(config)) {
                config = convertConfig(config, configClass);
            }
            BaseNode node = creator.create(config);
            if (node.getConfig() == null) {
                node.setConfig(config);
            }
            if (executionHistoryService != null) {
                node.setExecutionHistoryService(executionHistoryService);
            }
            if (executionPolicy != null) {
                node.setExecutionPolicy(executionPolicy);
            }
            log.info(
                    "成功创建节点：classPresent={}, nodeTypePresent={}, nodeIdPresent={}",
                    node.getClass().getSimpleName() != null,
                    nodeType.getName() != null,
                    config.getNodeId() != null);
            return node;
        } catch (Exception e) {
            log.error(
                    "创建节点失败：nodeIdPresent={}, nodeTypePresent={}, errorType={},"
                            + " errorMessageLength={}",
                    sourceConfig.getNodeId() != null,
                    nodeType.getName() != null,
                    e.getClass().getSimpleName(),
                    messageLength(e));
            throw new RuntimeException("创建节点失败：" + sourceConfig.getNodeId(), e);
        }
    }

    private <T extends NodeConfig> T convertConfig(NodeConfig sourceConfig, Class<T> targetClass) {
        try {
            T targetConfig = targetClass.getDeclaredConstructor().newInstance();
            BeanUtil.copyProperties(
                    sourceConfig,
                    targetConfig,
                    cn.hutool.core.bean.copier.CopyOptions.create()
                            .ignoreNullValue()
                            .ignoreError());
            return targetConfig;
        } catch (Exception e) {
            throw new RuntimeException("配置转换失败", e);
        }
    }

    private static int messageLength(Exception exception) {
        return exception.getMessage() == null ? 0 : exception.getMessage().length();
    }
}
