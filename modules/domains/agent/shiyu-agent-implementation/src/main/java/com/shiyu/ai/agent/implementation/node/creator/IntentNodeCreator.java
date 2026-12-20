package com.shiyu.ai.agent.implementation.node.creator;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.agent.implementation.node.intent.IntentConfig;
import com.shiyu.ai.agent.implementation.node.intent.IntentNode;
import com.shiyu.ai.agent.implementation.service.IntentService;

import org.springframework.stereotype.Component;

/**
 * 意图识别节点创建器：把意图识别服务注入每个新建节点，节点类型为 INTENT。
 */
@Component
public class IntentNodeCreator implements NodeCreator {
    /**
     * 注入每个新建节点的意图识别服务。
     */
    private final IntentService intentService;

    /**
     * 创建意图识别节点创建器。
     *
     * @param intentService 意图识别服务，构造注入后传给每个新建节点
     */
    public IntentNodeCreator(IntentService intentService) {
        this.intentService = intentService;
    }

    /**
     * 返回本创建器负责的节点类型。
     *
     * @return INTENT
     */
    @Override
    public NodeType getType() {
        return NodeType.INTENT;
    }

    /**
     * 按配置创建意图识别节点实例并注入意图识别服务。
     *
     * @param config 节点配置，创建前已由工厂转换为本类型配置类
     * @return 意图识别节点实例
     */
    @Override
    public BaseNode create(NodeConfig config) {
        return IntentNode.builder()
                .config((IntentConfig) config)
                .intentService(intentService)
                .build();
    }
}
