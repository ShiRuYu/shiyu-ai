package com.shiyu.ai.agent.implementation.node.memory;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeInputParam;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.implementation.runtime.model.AgentExecutionContext;
import com.shiyu.ai.kernel.context.TenantId;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

/**
 * 短期记忆节点：将本轮用户提问与助手回复按租户、Agent、会话追加到执行上下文，
 * 再回读消息拼成会话历史供下游使用；同一会话被不同 Agent 复用时历史互不串扰。
 *
 * <p>滑动窗口语义：enableSlidingWindow 为 true（默认）时只回读最近 maxMessages 条消息
 * （用户提问与助手回复各计一条，不是轮数；maxMessages 未设时为 20、小于 1 时按 1 条计），
 * 为 false 时不截断、回读该会话保留的全部消息。截断只影响回读，存储中的消息不删除。
 *
 * <p>过期语义：messageExpiryTime（毫秒，默认 3600000）为消息最大存活时长，回读时
 * 追加时刻距今超过此时长的消息被过滤并从存储清理；未设时按默认 3600000 计，
 * 小于等于 0 时不启用过期过滤。先过滤过期、再按滑动窗口截取最近条数。
 *
 * <p>sessionId 为空或 tenantId、userId 非法时不写入，直接返回失败输出。
 */
@Setter
@Getter
@Slf4j
public class ShortTermMemoryNode extends BaseNode {

    /** 节点配置，提供回读消息条数上限等参数；为空时构造器补默认值。 */
    private ShortTermMemoryConfig config;

    /** 执行上下文，负责按租户与会话追加、回读短期消息；构建时必填。 */
    private final AgentExecutionContext memoryService;

    private ShortTermMemoryNode(ShortTermMemoryConfig config, AgentExecutionContext memoryService) {
        super(config != null ? config : new ShortTermMemoryConfig());
        this.config = config != null ? config : new ShortTermMemoryConfig();
        this.config.setNodeType(NodeType.MEMORY_SHORT_TERM);
        this.memoryService = memoryService;
    }

    /**
     * 创建构建器，用于注入节点配置与执行上下文。
     *
     * @return 新的构建器实例
     */
    public static Builder builder() {
        return new Builder();
    }

    /** ShortTermMemoryNode 的构建器：memoryService 必填，config 可缺省。 */
    public static class Builder {
        /** 待注入的节点配置，可为 null，节点构造时补默认值。 */
        private ShortTermMemoryConfig config;
        /** 待注入的执行上下文，build() 时校验非空。 */
        private AgentExecutionContext memoryService;

        /**
         * 设置节点配置；传 null 时节点构造时使用默认配置。
         *
         * @param config 短期记忆节点配置，可为 null
         * @return 当前构建器，便于链式调用
         */
        public Builder config(ShortTermMemoryConfig config) {
            this.config = config;
            return this;
        }

        /**
         * 设置保存与回读短期消息的执行上下文。
         *
         * @param memoryService 执行上下文，必填，build() 时校验
         * @return 当前构建器，便于链式调用
         */
        public Builder memoryService(AgentExecutionContext memoryService) {
            this.memoryService = memoryService;
            return this;
        }

        /**
         * 校验执行上下文后创建节点。
         *
         * @return 短期记忆节点实例
         * @throws IllegalStateException 未设置 memoryService 时
         */
        public ShortTermMemoryNode build() {
            if (memoryService == null) {
                throw new IllegalStateException("创建 ShortTermMemoryNode 失败: memoryService 不能为空");
            }
            return new ShortTermMemoryNode(config, memoryService);
        }
    }

    /**
     * 将非空的用户提问、助手回复依次追加到该租户、Agent、会话的短期记忆，随后回读拼成会话历史：
     * 先按 messageExpiryTime 过滤并清理过期消息（未设时为 3600000 毫秒，小于等于 0 不过滤），
     * 再按滑动窗口取最近 maxMessages 条（配置未设时为 20），窗口关闭时取全部未过期消息。
     *
     * <p>sessionId 为空或 tenantId、userId 非法时不写入并返回失败输出；
     * 执行异常同样收敛为失败输出，不向外抛出。
     *
     * @param input 含 sessionId、agentId、tenantId、userId、query 及 content（缺省时取 response）
     * @return 成功时 data 含 CONVERSATION_HISTORY 与 MESSAGES（同一历史文本）；校验失败或异常时为失败输出
     */
    @Override
    protected NodeOutput doExecute(NodeInput input) throws Exception {
        log.info("执行短期记忆节点: {}", config.getNodeName());

        try {
            String sessionId = input.getParameter(FieldKey.SESSION_ID, "");
            Long tenantId = input.getParameter(FieldKey.TENANT_ID, null);
            Long userId = input.getParameter(FieldKey.USER_ID, null);
            String agentId = input.getParameter(FieldKey.AGENT_ID, "");
            String userMessage = input.getParameter(FieldKey.QUERY, "");
            String assistantResponse =
                    input.getParameter(FieldKey.CONTENT, input.getParameter(FieldKey.RESPONSE, ""));
            int maxMessages = config.getMaxMessages() != null ? config.getMaxMessages() : 20;
            // 未配置时与配置默认值一致，按启用滑动窗口处理。
            boolean slidingWindow =
                    config.getEnableSlidingWindow() == null || config.getEnableSlidingWindow();

            if (sessionId.isEmpty()) {
                log.warn("sessionId 为空，跳过短期记忆存储");
                NodeOutput output = new NodeOutput();
                output.setSuccess(false);
                output.setMsg("短期记忆节点执行跳过: sessionId 为空");
                return output;
            }

            if (userId == null || userId <= 0) {
                log.warn("userId 为空或非法，拒绝写入短期记忆");
                NodeOutput output = new NodeOutput();
                output.setSuccess(false);
                output.setMsg("短期记忆节点执行跳过: userId 为空或非法");
                return output;
            }

            if (tenantId == null || tenantId <= 0) {
                log.warn("tenantId 为空或非法，拒绝写入短期记忆");
                NodeOutput output = new NodeOutput();
                output.setSuccess(false);
                output.setMsg("短期记忆节点执行跳过: tenantId 为空或非法");
                return output;
            }
            TenantId tenant = new TenantId(tenantId);
            String memoryKey = memoryKey(sessionId, agentId);

            if (!userMessage.isEmpty()) {
                memoryService.append(tenant, memoryKey, "user", userMessage);
            }
            if (!assistantResponse.isEmpty()) {
                memoryService.append(tenant, memoryKey, "assistant", assistantResponse);
            }

            // 先按 messageExpiryTime 过滤并清理过期消息，再按滑动窗口截取最近
            // maxMessages 条；窗口关闭时传无上限，回读全部未过期消息。
            long expiryMillis =
                    config.getMessageExpiryTime() != null ? config.getMessageExpiryTime() : 3600000L;
            int limit = slidingWindow ? Math.max(1, maxMessages) : Integer.MAX_VALUE;
            String conversationHistory =
                    String.join(
                            "\n", memoryService.messages(tenant, memoryKey, limit, expiryMillis));

            NodeOutput output = new NodeOutput();
            output.setSuccess(true);
            output.setMsg("短期记忆节点执行成功");
            output.addData(FieldKey.CONVERSATION_HISTORY, conversationHistory);
            output.addData(FieldKey.MESSAGES, conversationHistory);

            log.info("短期记忆节点执行完成, 会话历史长度: {} 字符", conversationHistory.length());
            return output;

        } catch (Exception e) {
            log.error("短期记忆节点执行失败", e);
            NodeOutput output = new NodeOutput();
            output.setSuccess(false);
            output.setMsg("短期记忆节点执行失败，请稍后重试");
            return output;
        }
    }

    /**
     * 拼短期记忆的隔离键：agentId 与 sessionId 共同定位，避免同一会话被不同 Agent
     * 复用时串扰历史；agentId 长度前缀保证拼接无歧义，agentId 为空时自成一区。
     */
    private static String memoryKey(String sessionId, String agentId) {
        String agent = agentId == null ? "" : agentId;
        return agent.length() + ":" + agent + ":" + sessionId;
    }

    /**
     * 声明本节点需要的前序输入：会话、Agent、租户、用户标识以及用户提问与 AI 回复。
     *
     * @return 输入参数声明列表
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of(
                NodeInputParam.previous("sessionId", "string", "会话 ID"),
                NodeInputParam.previous("agentId", "string", "Agent ID"),
                NodeInputParam.previous("tenantId", "number", "租户 ID"),
                NodeInputParam.previous("userId", "number", "用户 ID"),
                NodeInputParam.previous("query", "string", "用户输入"),
                NodeInputParam.previous("content", "string", "AI 回复内容"));
    }
}
