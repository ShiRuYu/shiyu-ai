package com.shiyu.ai.agent.implementation.checkpoint;

import com.shiyu.ai.agent.implementation.domain.model.AgentCheckpointBO;
import com.shiyu.ai.agent.contract.node.NodeActorContext;
import com.shiyu.ai.agent.implementation.port.repository.AgentCheckpointRepository;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.TenantId;

import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.List;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import com.shiyu.ai.agent.contract.node.NodeFields;

/**
 * CheckpointStore 的数据库实现：将公开图状态序列化为 JSON 落库；
 * 带下一节点时用 langgraph4j-v2 封装格式记录下一节点与标量类型提示，
 * 恢复时据此还原状态并从下一节点续跑。
 */
@Slf4j
public class DbCheckpointStore implements CheckpointStore {

    /**
     * 检查点表仓储，插入、查询与删除都经它完成。
     */
    private final AgentCheckpointRepository checkpointRepository;

    /**
     * 注入检查点表仓储。
     *
     * @param checkpointRepository 检查点表仓储
     */
    public DbCheckpointStore(AgentCheckpointRepository checkpointRepository) {
        this.checkpointRepository = checkpointRepository;
    }

    /**
     * 校验租户与检查点一致后，把剔除内部字段的公开状态写入检查点表；
     * 带下一节点时封装格式版本、下一节点与类型提示，无下一节点时只存状态 JSON。
     *
     * @param tenantId 检查点所属租户，须与检查点自身租户一致
     * @param checkpoint 待保存的检查点
     */
    @Override
    public void save(TenantId tenantId, Checkpoint checkpoint) {
        if (checkpoint == null || !tenantId.equals(checkpoint.getTenantId())) {
            throw new IllegalArgumentException("checkpoint tenant does not match request");
        }
        AgentCheckpointBO doObj = new AgentCheckpointBO();
        doObj.setCheckpointId(checkpoint.getCheckpointId());
        doObj.setExecutionId(checkpoint.getExecutionId());
        doObj.setNodeId(checkpoint.getNodeId());
        Map<String, Object> publicState = NodeActorContext.publicData(checkpoint.getState());
        if (checkpoint.getNextNodeId() == null) {
            doObj.setStateData(JSONUtils.toJsonString(publicState));
        } else {
            doObj.setStateData(JSONUtils.toJsonString(Map.of(
                    NodeFields.FieldKey.CHECKPOINT_FORMAT.key(), "langgraph4j-v2",
                    NodeFields.FieldKey.CHECKPOINT_NEXT_NODE_ID.key(), checkpoint.getNextNodeId(),
                    NodeFields.FieldKey.CHECKPOINT_STATE.key(), publicState,
                    NodeFields.FieldKey.CHECKPOINT_TYPE_HINTS.key(), CheckpointStateCodec.typeHints(publicState))));
        }
        doObj.setCreateTime(LocalDateTime.now());
        checkpointRepository.insert(tenantId, doObj);
    }

    /**
     * 按标识从检查点表读取并还原状态；旧格式（无下一节点）同样可读，
     * v1 中间状态检查点不提供下一节点，避免以丢失标量类型的状态续跑。
     *
     * @param tenantId 检查点所属租户
     * @param checkpointId 检查点标识
     * @return 还原后的检查点；不存在时为 null
     */
    @Override
    public Checkpoint load(TenantId tenantId, String checkpointId) {
        AgentCheckpointBO doObj = checkpointRepository.selectByCheckpointId(tenantId, checkpointId);
        return doObj != null ? toCheckpoint(doObj) : null;
    }

    /**
     * 读取某执行最新一条检查点并还原状态，供恢复续跑。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     * @return 最新检查点；无记录时为 null
     */
    @Override
    public Checkpoint loadByExecutionId(TenantId tenantId, String executionId) {
        AgentCheckpointBO doObj =
                checkpointRepository.selectLatestByExecutionId(tenantId, executionId);
        return doObj != null ? toCheckpoint(doObj) : null;
    }

    /**
     * 按标识物理删除检查点记录。
     *
     * @param tenantId 检查点所属租户
     * @param checkpointId 检查点标识
     */
    @Override
    public void delete(TenantId tenantId, String checkpointId) {
        checkpointRepository.deleteByCheckpointId(tenantId, checkpointId);
    }

    /**
     * 物理删除某执行的全部检查点记录。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     */
    @Override
    public void deleteByExecutionId(TenantId tenantId, String executionId) {
        checkpointRepository.deleteByExecutionId(tenantId, executionId);
    }

    /**
     * 列出某执行的全部检查点并逐条还原状态。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     * @return 按保存先后排列的检查点；无记录时为空列表
     */
    @Override
    public List<Checkpoint> listByExecutionId(TenantId tenantId, String executionId) {
        return checkpointRepository.listByExecutionId(tenantId, executionId).stream()
                .map(this::toCheckpoint)
                .collect(Collectors.toList());
    }

    private Checkpoint toCheckpoint(AgentCheckpointBO doObj) {
        Map<String, Object> data = JSONUtils.parseMap(doObj.getStateData());
        String nextNodeId = null;
        Object format = data.get(NodeFields.FieldKey.CHECKPOINT_FORMAT.key());
        if ("langgraph4j-v1".equals(format) || "langgraph4j-v2".equals(format)) {
            Object next = data.get(NodeFields.FieldKey.CHECKPOINT_NEXT_NODE_ID.key());
            Object state = data.get(NodeFields.FieldKey.CHECKPOINT_STATE.key());
            if (!(next instanceof String value) || value.isBlank()
                    || !(state instanceof Map<?, ?> storedState)) {
                throw new IllegalStateException("图检查点内容不完整");
            }
            // v1 未记录 Java 标量类型，因此必须拒绝恢复处于中间状态的 v1 检查点。
            nextNodeId = "langgraph4j-v2".equals(format)
                    || "__agent_node_started__".equals(doObj.getNodeId()) ? value : null;
            Map<String, Object> restored = new LinkedHashMap<>();
            storedState.forEach((key, item) -> {
                if (!(key instanceof String name)) {
                    throw new IllegalStateException("图检查点状态键无效");
                }
                restored.put(name, item);
            });
            if ("langgraph4j-v2".equals(format)) {
                if (!(data.get(NodeFields.FieldKey.CHECKPOINT_TYPE_HINTS.key()) instanceof Map<?, ?> storedHints)) {
                    throw new IllegalStateException("图检查点缺少类型信息");
                }
                Map<String, String> hints = new HashMap<>();
                storedHints.forEach((key, item) -> {
                    if (!(key instanceof String path) || !(item instanceof String type)) {
                        throw new IllegalStateException("图检查点类型信息无效");
                    }
                    hints.put(path, type);
                });
                data = CheckpointStateCodec.restore(restored, hints);
            } else {
                data = restored;
            }
        }
        Checkpoint cp =
                new Checkpoint(
                        new TenantId(doObj.getTenantId()),
                        doObj.getExecutionId(),
                        doObj.getCheckpointId(),
                        doObj.getNodeId(),
                        nextNodeId,
                        NodeActorContext.publicData(data));
        return cp;
    }
}
