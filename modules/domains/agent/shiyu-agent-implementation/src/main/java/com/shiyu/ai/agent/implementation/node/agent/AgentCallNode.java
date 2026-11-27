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
 * 执行 智能体 Call 相关流程节点的输入处理和状态转移。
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
    static final String CALL_CHAIN_KEY = "__agentCallChain";

    /**
     * 嵌套 Agent 最大深度：调用链上最多同时存在 5 个 Agent（含当前 Agent）。
     * 超过时拒绝调用而不是继续递归，避免 A→B→A 自调用把栈打爆。
     */
    public static final int MAX_NESTING_DEPTH = 5;

    /**
     * 配置，表示当前对象中的对应属性。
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
     * 构建 Builder 相关的对象、流程或运行时配置。
     */
    public static class Builder {
        /**
         * 配置，表示当前对象中的对应属性。
         */
        private AgentCallConfig config;
        /**
         * agentRuntime 属性，保存当前对象中的业务数据或协作依赖。
         */
        private AgentRuntime agentRuntime;

        /**
         * 执行 Builder 相关业务数据，并返回处理结果。
         *
         * @param config 用于完成本次业务处理的 config 参数。
         * @return 返回 Builder 相关操作生成的结果数据。
         */
        public Builder config(AgentCallConfig config) {
            this.config = config;
            return this;
        }

        /**
         * 执行 Builder 相关业务数据，并返回处理结果。
         *
         * @param agentRuntime 用于完成本次业务处理的 agentRuntime 参数。
         * @return 返回 Builder 相关操作生成的结果数据。
         */
        public Builder agentRuntime(AgentRuntime agentRuntime) {
            this.agentRuntime = agentRuntime;
            return this;
        }

        /**
         * 构建或转换 Builder 相关业务数据，并返回处理结果。
         *
         * @return 返回 Builder 相关操作生成的结果数据。
         */
        public AgentCallNode build() {
            if (agentRuntime == null) {
                throw new IllegalStateException("创建 AgentCallNode 失败：agentRuntime 不能为空");
            }
            return new AgentCallNode(config, agentRuntime);
        }
    }

    /**
     * 执行 智能体 Call 相关业务数据，并返回处理结果。
     *
     * @param input 用于完成本次业务处理的 input 参数。
     * @return 返回 智能体 Call 相关操作生成的结果数据。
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
            agentInput.put(CALL_CHAIN_KEY, List.copyOf(nestedChain));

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
                NodeOutput failed = new NodeOutput();
                failed.setSuccess(false);
                failed.setMsg("目标 Agent 未成功完成");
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
            log.error(
                    "Agent 调用节点执行失败：errorType={}, errorMessageLength={}",
                    e.getClass().getSimpleName(),
                    e.getMessage() == null ? 0 : e.getMessage().length());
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
        Object stored = input.toMap().get(CALL_CHAIN_KEY);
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
        visible.remove(CALL_CHAIN_KEY);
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
     * 查询 智能体 Call 相关业务数据，并返回处理结果。
     *
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of(
                NodeInputParam.config("targetAgentId", "string", "目标 Agent ID"),
                NodeInputParam.config("targetVersion", "string", "目标版本号"),
                NodeInputParam.previous("query", "string", "用户输入（传递给子 Agent）"));
    }
}
