package com.shiyu.ai.agent.implementation.checkpoint;

import com.shiyu.ai.common.foundation.utils.Ids;

import com.shiyu.ai.kernel.context.TenantId;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * 节点执行后保存的图状态快照：暂停或进程重启后据此重载状态，
 * 从下一待执行节点续跑；nextNodeId 为空表示旧格式检查点。
 */
public class Checkpoint {

    /**
     * 检查点唯一标识；新建时生成无连字符 UUID，落库后保持稳定。
     */
    private final String checkpointId;
    /**
     * 检查点所属租户，加载与删除时据此隔离。
     */
    private final TenantId tenantId;
    /**
     * 所属执行的标识。
     */
    private final String executionId;
    /**
     * 保存时已完成的节点标识；节点开始标记检查点中为内部标记值。
     */
    private final String nodeId;
    /** 下一待执行节点；旧检查点没有此字段。 */
    private final String nextNodeId;
    /**
     * 已完成节点后的公开图状态，恢复时作为续跑的初始状态。
     */
    private final Map<String, Object> state;
    /**
     * 本对象构造时间；从库恢复时为重建时间，而非原始落库时间。
     */
    private final LocalDateTime createdAt;

    /**
     * 新建检查点并生成随机标识；不记录下一节点，按旧格式（仅状态）保存。
     *
     * @param tenantId 检查点所属租户，不能为 null
     * @param executionId 所属执行标识
     * @param nodeId 已完成节点标识
     * @param state 已完成节点后的图状态
     */
    public Checkpoint(
            TenantId tenantId, String executionId, String nodeId, Map<String, Object> state) {
        this(tenantId, executionId, Ids.compact(),
                nodeId, null, state);
    }

    /**
     * 恢复或保存包含下一节点的持久化检查点。
     *
     * @param tenantId 检查点所属租户
     * @param executionId 检查点所属执行
     * @param checkpointId 稳定的持久化检查点标识
     * @param nodeId 已完成节点
     * @param nextNodeId 下一待执行节点；旧格式可为 null
     * @param state 已完成节点后的状态
     */
    public Checkpoint(TenantId tenantId, String executionId, String checkpointId,
            String nodeId, String nextNodeId, Map<String, Object> state) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId must not be null");
        this.checkpointId = checkpointId;
        this.tenantId = tenantId;
        this.executionId = executionId;
        this.nodeId = nodeId;
        this.nextNodeId = nextNodeId;
        this.state = state;
        this.createdAt = LocalDateTime.now();
    }

    /**
     * 读取检查点保存时确定的下一待执行节点。
     *
     * @return 下一待执行节点；旧格式检查点返回 null
     */
    public String getNextNodeId() {
        return nextNodeId;
    }

    /**
     * 读取检查点标识。
     *
     * @return 检查点唯一标识
     */
    public String getCheckpointId() {
        return checkpointId;
    }

    /**
     * 读取所属租户。
     *
     * @return 检查点所属租户
     */
    public TenantId getTenantId() {
        return tenantId;
    }

    /**
     * 读取所属执行。
     *
     * @return 所属执行标识
     */
    public String getExecutionId() {
        return executionId;
    }

    /**
     * 读取已完成节点。
     *
     * @return 保存时已完成的节点标识
     */
    public String getNodeId() {
        return nodeId;
    }

    /**
     * 读取保存的图状态，恢复续跑时以此为初始状态。
     *
     * @return 已完成节点后的公开图状态
     */
    public Map<String, Object> getState() {
        return state;
    }

    /**
     * 读取本对象构造时间。
     *
     * @return 构造时间；从库恢复时为重建时间
     */
    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
