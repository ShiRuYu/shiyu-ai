package com.shiyu.ai.agent.implementation.node.agent;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeInputParam;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.implementation.runtime.port.AgentRuntime;
import com.shiyu.ai.agent.implementation.execution.ExecutionStatus;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 子 Agent 调用节点：经 {@link AgentRuntime} 同步执行目标 Agent 并把其输出
 * 写入本节点结果。嵌套调用带环路与深度防护（见 {@link #MAX_NESTING_DEPTH}），
 * 目标未成功完成或防护触发时返回失败结果而不抛异常。
 *
 * @author shiyu-ai
 */
@Setter
@Getter
@Slf4j
public class AgentCallNode extends BaseNode {

    /**
     * 嵌套调用链在图输入中的键：调用链随子 Agent 的输入逐层传递，子 Agent 的
     * AgentCallNode 从图输入里读到它，从而跨线程、跨图识别环路与深度。
     */

    /**
     * 嵌套 Agent 最大深度：调用链上最多同时存在 5 个 Agent（含当前 Agent）。
     * 超过时拒绝调用而不是继续递归，避免 A→B→A 自调用把栈打爆。
     */
    public static final int MAX_NESTING_DEPTH = 5;

    /**
     * 节点配置：目标 Agent ID/版本、输入映射与输出键。
     */
    private AgentCallConfig config;

    /** Agent 运行时（必须依赖） */
    private final AgentRuntime agentRuntime;

    /** 私有构造函数，强制使用 Builder 模式 */
    private AgentCallNode(AgentCallConfig config, AgentRuntime agentRuntime) {
        super(config != null ? config : new AgentCallConfig());
        this.config = config != null ? config : new AgentCallConfig();
        this.config.setNodeType(NodeType.AGENT_CALL);
        this.agentRuntime = agentRuntime;
    }

    /** 获取 Builder 实例 */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * {@link AgentCallNode} 的构建器，{@code agentRuntime} 为必填依赖。
     */
    public static class Builder {
        /**
         * 待传入节点的配置，可为 null（构建时以空配置代替）。
         */
        private AgentCallConfig config;
        /**
         * 子 Agent 执行运行时，必填。
         */
        private AgentRuntime agentRuntime;

        /**
         * 设置节点配置。
         *
         * @param config 目标 Agent、输入映射与输出键等配置
         * @return 本构建器
         */
        public Builder config(AgentCallConfig config) {
            this.config = config;
            return this;
        }

        /**
         * 设置子 Agent 执行运行时。
         *
         * @param agentRuntime 执行目标 Agent 的运行时，不能为 null
         * @return 本构建器
         */
        public Builder agentRuntime(AgentRuntime agentRuntime) {
            this.agentRuntime = agentRuntime;
            return this;
        }

        /**
         * 构建节点实例。
         *
         * @return 新的 Agent 调用节点
         * @throws IllegalStateException 未设置 agentRuntime 时
         */
        public AgentCallNode build() {
            if (agentRuntime == null) {
                throw new IllegalStateException("创建 AgentCallNode 失败：agentRuntime 不能为空");
            }
            return new AgentCallNode(config, agentRuntime);
        }
    }

    /**
     * 同步调用目标 Agent：目标 ID/版本优先取配置、缺省时取输入参数；调用前
     * 按输入中的嵌套调用链做环路与深度（上限 {@link #MAX_NESTING_DEPTH}）检查，
     * 并把追加后的调用链显式带入子 Agent 输入。子 Agent 输入按配置的输入映射
     * 透传，未配置映射时透传全部输入（除目标 ID/版本）。成功时把子 Agent 输出
     * （剔除调用链）写入配置的输出键（缺省 {@code agentResult}），并附目标
     * ID/版本；目标为空、环路、超深、未成功完成或异常时均返回失败结果。
     *
     * @param input 上游输入，含当前 Agent ID、嵌套调用链与待透传参数
     * @return 调用结果，成功时含子 Agent 输出，失败时 msg 说明原因
     */
    @Override
    protected NodeOutput doExecute(NodeInput input) throws Exception {
        log.info("执行 Agent 调用节点：nodeNamePresent={}", config.getNodeName() != null);
        log.debug(
                "Agent 调用配置：targetAgentIdPresent={}, targetVersionPresent={}, outputKeyPresent={}",
                config.getTargetAgentId() != null,
                config.getTargetVersion() != null,
                config.getOutputKey() != null);

        try {
            // 1. 获取目标 Agent ID
            String targetAgentId = getTargetAgentId(input);
            if (targetAgentId == null || targetAgentId.trim().isEmpty()) {
                NodeOutput output = new NodeOutput();
                output.setSuccess(false);
                output.setMsg("目标 Agent ID 不能为空");
                return output;
            }

            // 2. 嵌套防护：环路与深度超限直接返回明确失败，不调用目标 Agent。
            List<String> callChain = currentCallChain(input);
            if (callChain.contains(targetAgentId)) {
                NodeOutput cycle = new NodeOutput();
                cycle.setSuccess(false);
                cycle.setMsg("检测到 Agent 嵌套环路：目标 Agent 已在调用链中");
                return cycle;
            }
            if (callChain.size() >= MAX_NESTING_DEPTH) {
                NodeOutput tooDeep = new NodeOutput();
                tooDeep.setSuccess(false);
                tooDeep.setMsg(
                        "Agent 嵌套深度超限：最大允许 " + MAX_NESTING_DEPTH + " 层");
                return tooDeep;
            }
            List<String> nestedChain = new ArrayList<>(callChain);
            nestedChain.add(targetAgentId);

            // 3. 准备输入参数
            Map<String, Object> agentInput = prepareAgentInput(input);
            // 调用链必须显式带上：inputMapping 只透传映射字段时链会丢，子 Agent 将无从识别环路。
            agentInput.put(FieldKey.AGENT_CALL_CHAIN.key(), List.copyOf(nestedChain));

            // 4. 获取目标版本
            String targetVersion = getTargetVersion(input);

            // 5. 调用目标 Agent（统一走 AgentRuntime，获得 Execution 生命周期支持）
            log.info(
                    "开始调用目标 Agent：agentIdPresent={}, versionPresent={}",
                    targetAgentId != null,
                    targetVersion != null);
            ActorContext actor = actor(input);
            var execution =
                    (targetVersion != null && !targetVersion.trim().isEmpty())
                            ? agentRuntime.execute(actor, targetAgentId, targetVersion, agentInput)
                            : agentRuntime.execute(actor, targetAgentId, agentInput);

            if (execution == null || execution.getStatus() != ExecutionStatus.COMPLETED) {
                String childStatus =
                        execution == null ? "NO_EXECUTION" : execution.getStatus().name();
                String childExecutionId =
                        execution == null ? null : execution.getExecutionId();
                String childError = execution == null ? null : execution.getErrorMessage();
                log.error(
                        "目标 Agent 未成功完成: targetAgentId={}, childExecutionId={},"
                                + " childStatus={}, childErrorMessage={}",
                        targetAgentId,
                        childExecutionId,
                        childStatus,
                        childError);
                NodeOutput failed = new NodeOutput();
                failed.setSuccess(false);
                failed.setMsg(
                        "目标 Agent 未成功完成: targetAgentId="
                                + targetAgentId
                                + ", childExecutionId="
                                + childExecutionId
                                + ", status="
                                + childStatus);
                failed.addData(FieldKey.TARGET_AGENT_ID.key(), targetAgentId);
                failed.addData("childExecutionId", childExecutionId);
                failed.addData(FieldKey.STATUS.key(), childStatus);
                return failed;
            }

            Map<String, Object> result = execution.getOutput();

            // 6. 构建输出结果（调用链只用于防护，不随结果回流到上层图状态）
            NodeOutput output = new NodeOutput();
            output.setSuccess(true);
            output.setMsg("Agent 调用成功");

            String outputKey =
                    config.getOutputKey() != null ? config.getOutputKey() : "agentResult";
            output.addData(outputKey, visibleResult(result));
            output.addData(FieldKey.TARGET_AGENT_ID.key(), targetAgentId);
            output.addData(FieldKey.TARGET_VERSION.key(), targetVersion);

            log.info(
                    "Agent 调用成功：targetAgentIdPresent={}, resultSize={}",
                    targetAgentId != null,
                    result != null ? result.size() : 0);
            return output;

        } catch (Exception e) {
            log.error("Agent 调用节点执行失败", e);
            NodeOutput output = new NodeOutput();
            output.setSuccess(false);
            output.setMsg("Agent 调用节点执行失败，请稍后重试");
            return output;
        }
    }

    /**
     * 当前嵌套调用链（从外到内）：图输入里已有的调用链；没有时以当前 Agent 自己为
     * 链头；链与当前 Agent 都未知时返回空链。调用链末尾恒为当前 Agent。
     */
    private List<String> currentCallChain(NodeInput input) {
        List<String> chain = new ArrayList<>();
        Object stored = input.toMap().get(FieldKey.AGENT_CALL_CHAIN.key());
        if (stored instanceof List<?> list) {
            for (Object item : list) {
                if (item != null) {
                    chain.add(String.valueOf(item));
                }
            }
        }
        String currentAgentId = input.getParameter(FieldKey.AGENT_ID.key());
        if (currentAgentId != null
                && !currentAgentId.trim().isEmpty()
                && (chain.isEmpty() || !currentAgentId.equals(chain.get(chain.size() - 1)))) {
            chain.add(currentAgentId);
        }
        return chain;
    }

    /** 去掉子 Agent 结果里的调用链，避免防护用的内部数据回流到上层图状态。 */
    private static Map<String, Object> visibleResult(Map<String, Object> result) {
        if (result == null) {
            return null;
        }
        Map<String, Object> visible = new HashMap<>(result);
        visible.remove(FieldKey.AGENT_CALL_CHAIN.key());
        return visible;
    }

    /** 获取目标 Agent ID */
    private String getTargetAgentId(NodeInput input) {
        String configuredAgentId = config.getTargetAgentId();
        if (configuredAgentId != null && !configuredAgentId.trim().isEmpty()) {
            return configuredAgentId;
        }
        String targetAgentId = input.getParameter(FieldKey.TARGET_AGENT_ID.key());
        if (targetAgentId != null && !targetAgentId.trim().isEmpty()) {
            return targetAgentId;
        }
        return configuredAgentId;
    }

    /** 获取目标版本 */
    private String getTargetVersion(NodeInput input) {
        String configuredVersion = config.getTargetVersion();
        if (configuredVersion != null && !configuredVersion.trim().isEmpty()) {
            return configuredVersion;
        }
        String targetVersion = input.getParameter(FieldKey.TARGET_VERSION.key());
        if (targetVersion != null && !targetVersion.trim().isEmpty()) {
            return targetVersion;
        }
        return configuredVersion;
    }

    /** 准备目标 Agent 的输入参数 */
    private Map<String, Object> prepareAgentInput(NodeInput input) {
        Map<String, Object> agentInput = new HashMap<>();
        Map<String, String> inputMapping = config.getInputMapping();

        if (inputMapping != null && !inputMapping.isEmpty()) {
            for (Map.Entry<String, String> entry : inputMapping.entrySet()) {
                String sourceKey = entry.getKey();
                String targetKey = entry.getValue();
                Object value = input.getParameter(sourceKey);
                if (value != null) {
                    agentInput.put(targetKey, value);
                }
            }
        } else {
            for (Map.Entry<String, Object> entry : input.toMap().entrySet()) {
                String key = entry.getKey();
                if (!FieldKey.TARGET_AGENT_ID.key().equals(key)
                        && !FieldKey.TARGET_VERSION.key().equals(key)) {
                    agentInput.put(key, entry.getValue());
                }
            }
        }

        return agentInput;
    }

    private ActorContext actor(NodeInput input) {
        return NodeActorContext.require(input.toMap());
    }

    /**
     * 声明配置项（目标 Agent ID、目标版本）与上游输入（用户 query）。
     *
     * @return 必需输入声明列表
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of(
                NodeInputParam.config("targetAgentId", "string", "目标 Agent ID"),
                NodeInputParam.config("targetVersion", "string", "目标版本号"),
                NodeInputParam.previous("query", "string", "用户输入（传递给子 Agent）"));
    }
}
