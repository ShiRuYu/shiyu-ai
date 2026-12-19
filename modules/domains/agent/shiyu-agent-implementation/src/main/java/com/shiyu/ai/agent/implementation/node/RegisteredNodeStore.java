package com.shiyu.ai.agent.implementation.node;

import com.shiyu.ai.agent.contract.node.BaseNode;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 已创建节点的注册表：按节点 ID 保存实例供查询与移除，线程安全。
 * 节点依赖在创建时由创建器构造注入，本表不再承担反射注入职责。
 */
final class RegisteredNodeStore {
    private final Map<String, BaseNode> nodes = new ConcurrentHashMap<>();

    void put(String nodeId, BaseNode node) {
        if (nodeId != null && !nodeId.isEmpty()) {
            nodes.put(nodeId, node);
        }
    }

    BaseNode get(String nodeId) {
        return nodes.get(nodeId);
    }

    boolean remove(String nodeId) {
        return nodes.remove(nodeId) != null;
    }

    void clear() {
        nodes.clear();
    }

    Map<String, BaseNode> snapshot() {
        return new HashMap<>(nodes);
    }
}
