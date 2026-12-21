package com.shiyu.ai.agent.implementation.node.llm;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeInputParam;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.model.contract.api.ChatEngine;
import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;
import com.shiyu.ai.model.contract.model.ChatType;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

/**
 * LLM 调用节点：按输入与配置组装提示词和消息列表，经 {@link ChatEngine} 同步或
 * 流式调用模型，把完整回复写入输出的 CONTENT 字段。流式调用会等整条流结束才
 * 返回，输出中只放已组装的文本，不放活的生成器对象。平台、模型、调用类型均
 * 以节点输入优先、配置次之；平台两者皆缺时传 default 由引擎解析租户默认平台，
 * 模型两者皆缺时传 null 由平台选默认模型。执行异常收敛为失败输出，不向上抛。
 */
@Setter
@Getter
@Slf4j
public class LlmCallNode extends BaseNode {

    /** 节点配置：平台、模型、提示词模板、默认提示词与是否流式等。 */
    private LlmCallConfig config;

    /** 对话引擎，执行时用它发起同步或流式模型调用。 */
    private final ChatEngine chatEngine;

    private LlmCallNode(LlmCallConfig config, ChatEngine chatEngine) {
        super(config != null ? config : new LlmCallConfig());
        this.config = config != null ? config : new LlmCallConfig();
        this.config.setNodeType(NodeType.LLM_CALL);
        this.chatEngine = chatEngine;
    }

    /**
     * 创建节点构建器。
     *
     * @return 新的 Builder，须设置 chatEngine 后才能 build
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * LlmCallNode 构建器：收集配置与对话引擎，{@link #build()} 时校验引擎非空。
     */
    public static class Builder {
        /** 待注入的节点配置，可为 null（构造节点时补默认配置）。 */
        private LlmCallConfig config;
        /** 待注入的对话引擎，构建时必填。 */
        private ChatEngine chatEngine;

        /**
         * 设置节点配置。
         *
         * @param config 平台、模型、提示词模板等配置；为 null 时节点用默认配置
         * @return 本构建器，便于链式调用
         */
        public Builder config(LlmCallConfig config) {
            this.config = config;
            return this;
        }

        /**
         * 设置对话引擎。
         *
         * @param chatEngine 发起同步/流式模型调用的引擎，必填
         * @return 本构建器，便于链式调用
         */
        public Builder chatEngine(ChatEngine chatEngine) {
            this.chatEngine = chatEngine;
            return this;
        }

        /**
         * 构建节点；chatEngine 未设置时抛 {@link IllegalStateException}。
         *
         * @return 新建的 LlmCallNode
         */
        public LlmCallNode build() {
            if (chatEngine == null) {
                throw new IllegalStateException("创建 LlmCallNode 失败：chatEngine 不能为空");
            }
            return new LlmCallNode(config, chatEngine);
        }
    }

    /**
     * 组装并执行一次模型调用：从输入取租户/用户身份（缺失则失败），提示词按
     * 模板（以输入字段填充占位符）→ query → 配置默认提示词 → 内置兜底的顺序确定，
     * 输入带 messages 列表时优先用它作消息历史。调用类型取输入的 chatType，
     * 缺省按配置的 stream 开关；流式等整条流结束、同步直接取响应，回复写入
     * CONTENT 并附平台与模型。任何异常都收敛为失败输出，不向上抛。
     *
     * @param input 节点输入，含身份、query/messages 及可选的平台、模型、chatType 覆盖
     * @return 成功时含 CONTENT、PLATFORM、MODEL（流式另加 STREAM 与 CHAT_TYPE）的输出
     */
    @Override
    protected NodeOutput doExecute(NodeInput input) throws Exception {
        log.info("执行 LLM 调用节点：{}", config.getNodeName());
        log.debug(
                "LLM 配置：modelName={}, temperature={}, maxTokens={}, stream={}",
                config.getModelName(),
                config.getTemperature(),
                config.getMaxTokens(),
                config.isStream());

        try {
            ActorContext actor = NodeActorContext.require(input.toMap());
            String prompt = buildPrompt(input);
            String platform = getPlatform(input);
            String modelName = getModelName(input, platform);
            ChatType chatType = getChatType(input);

            ChatRequest request =
                    ChatRequest.builder()
                            .platform(platform)
                            .model(modelName)
                            .tenantId(actor.tenantId().value())
                            .userId(actor.userId().value())
                            .messages(buildMessages(input, prompt))
                            .chatType(chatType)
                            .build();

            if (chatType == ChatType.STREAM) {
                return executeStream(request);
            } else {
                return executeSync(request);
            }

        } catch (Exception e) {
            log.error("LLM 调用节点执行失败", e);
            NodeOutput output = new NodeOutput();
            output.setSuccess(false);
            output.setMsg("LLM 调用节点执行失败，请稍后重试");
            return output;
        }
    }

    private NodeOutput executeSync(ChatRequest request) {
        ChatResponse response = chatEngine.chat(request);

        NodeOutput output = new NodeOutput();
        output.setSuccess(response.isSuccess());
        output.setMsg(
                response.isSuccess()
                        ? "LLM 调用成功"
                        : failureMessage("LLM 调用失败，请稍后重试", response.getErrorMessage()));

        if (response.isSuccess()) {
            output.addData(FieldKey.CONTENT, response.getContent());
            output.addData(FieldKey.PLATFORM, response.getPlatform());
            output.addData(FieldKey.MODEL, response.getModel());

            log.info("LLM 调用成功，平台：{}, 模型：{}", response.getPlatform(), response.getModel());
        } else {
            log.error(
                    "LLM 调用失败: platform={}, model={}, errorMessage={}",
                    request.getPlatform(),
                    request.getModel(),
                    response.getErrorMessage());
        }

        log.info("LLM 同步调用节点执行完成");
        return output;
    }

    private NodeOutput executeStream(ChatRequest request) {
        return executeStructuredStream(request);
    }

    /**
     * 流式调用：增量即时经 {@link NodeDeltaSink} 发布给流式执行入口转发客户端，
     * 同时聚合完整文本，等整条流结束才返回节点输出。
     *
     * <p>旧实现只订阅不等完成就返回，还把一个活的 {@code StreamingChatGenerator}
     * 塞进节点输出：图会继续推进、做检查点，而流可能还没跑完——检查点序列化
     * 一个未完成的生成器必然失败，流式答案也可能在图推进后才追加进来，
     * 下游节点读到的是空答案。本方法用 latch 等流结束（成功或失败）再返回，
     * 返回的输出里只有已组装好的完整内容，不再放任何活对象进图状态。
     * 流本身的耗时受 BaseNode 的单节点超时约束，挂住时由超时中断本线程。
     */
    private NodeOutput executeStructuredStream(ChatRequest request) {
        // 先捕获增量接收器：流事件回调跑在模型发射线程上，那里没有线程绑定。
        java.util.function.Consumer<NodeDeltaSink.Delta> deltaSink = NodeDeltaSink.current();
        StringBuilder answer = new StringBuilder();
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        chatEngine.stream(request)
                .subscribe(
                        event -> {
                            if ("DELTA".equals(event.getEventType())
                                    && event.getContent() != null) {
                                answer.append(event.getContent());
                                publishDelta(deltaSink, "DELTA", event.getContent());
                            } else if ("REASONING_DELTA".equals(event.getEventType())) {
                                // 推理增量只做实时预览，不进入节点输出（下游只消费 CONTENT）。
                                publishDelta(deltaSink, "REASONING_DELTA", event.getContent());
                            }
                        },
                        error -> {
                            failure.set(error);
                            done.countDown();
                        },
                        done::countDown);
        try {
            done.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("LLM 流式调用被中断: nodeId={}", config.getNodeId(), e);
            NodeOutput output = new NodeOutput();
            output.setSuccess(false);
            output.setMsg("LLM 流式调用被中断，请稍后重试");
            return output;
        }
        if (failure.get() != null) {
            log.error("LLM 流式调用失败", failure.get());
            NodeOutput output = new NodeOutput();
            output.setSuccess(false);
            output.setMsg(
                    failureMessage("LLM 调用失败，请稍后重试", failure.get().getMessage()));
            return output;
        }
        NodeOutput output = new NodeOutput();
        output.setSuccess(true);
        output.setMsg("LLM 流式调用成功");
        output.addData(FieldKey.CONTENT, answer.toString());
        output.addData(FieldKey.PLATFORM, request.getPlatform());
        output.addData(FieldKey.MODEL, request.getModel());
        output.addData(FieldKey.STREAM, true);
        output.addData(FieldKey.CHAT_TYPE, ChatType.STREAM.name());
        log.info("LLM 流式调用节点执行完成, answerLength={}", answer.length());
        return output;
    }

    /** 把一段增量交给捕获的接收器；未绑定或接收器异常时静默，完整结果仍走节点输出。 */
    private void publishDelta(
            java.util.function.Consumer<NodeDeltaSink.Delta> deltaSink,
            String eventType,
            String content) {
        if (deltaSink == null || content == null || content.isEmpty()) {
            return;
        }
        try {
            deltaSink.accept(new NodeDeltaSink.Delta(config.getNodeId(), eventType, content));
        } catch (RuntimeException ignored) {
            // 客户端断开等场景接收器可能抛错，不影响节点聚合。
        }
    }

    @SuppressWarnings("unchecked")
    private List<com.shiyu.ai.model.contract.model.ChatMessage> buildMessages(
            NodeInput input, String prompt) {
        Object raw = input.toMap().get(FieldKey.MESSAGES.key());
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return List.of(com.shiyu.ai.model.contract.model.ChatMessage.text("user", prompt));
        }
        List<com.shiyu.ai.model.contract.model.ChatMessage> messages = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof com.shiyu.ai.model.contract.model.ChatMessage message) {
                messages.add(message);
            } else if (item instanceof Map<?, ?> map) {
                String role = Objects.toString(map.get("role"), "user");
                Object content = map.get("content");
                messages.add(
                        com.shiyu.ai.model.contract.model.ChatMessage.text(
                                role, Objects.toString(content, "")));
            }
        }
        return messages.isEmpty()
                ? List.of(com.shiyu.ai.model.contract.model.ChatMessage.text("user", prompt))
                : List.copyOf(messages);
    }

    private String buildPrompt(NodeInput input) {
        if (config.getPromptTemplate() != null && !config.getPromptTemplate().isEmpty()) {
            return applyPromptTemplate(config.getPromptTemplate(), input);
        }

        String prompt = input.getParameter(FieldKey.QUERY, null);
        if (prompt != null && !prompt.trim().isEmpty()) {
            return prompt;
        }

        if (config.getDefaultPrompt() != null && !config.getDefaultPrompt().isEmpty()) {
            return config.getDefaultPrompt();
        }

        return "你是一个智能助手，请友好地回答用户的问题。";
    }

    private String applyPromptTemplate(String template, NodeInput input) {
        String result = template;

        for (Map.Entry<String, Object> entry : input.toMap().entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value != null) {
                result = result.replace("{" + key + "}", value.toString());
            }
        }

        return result;
    }

    private ChatType getChatType(NodeInput input) {
        Object chatTypeObj = input.toMap().get(FieldKey.CHAT_TYPE.key());
        if (chatTypeObj != null) {
            if (chatTypeObj instanceof ChatType) {
                return (ChatType) chatTypeObj;
            } else if (chatTypeObj instanceof String) {
                try {
                    return ChatType.valueOf(((String) chatTypeObj).toUpperCase());
                } catch (IllegalArgumentException e) {
                    log.warn("无效的 ChatType: {}, 使用默认值 SYNC", chatTypeObj);
                }
            }
        }

        return config.isStream() ? ChatType.STREAM : ChatType.SYNC;
    }

    private String getPlatform(NodeInput input) {
        String platform = input.getParameter(FieldKey.PLATFORM, null);
        if (platform != null && !platform.trim().isEmpty()) {
            return platform;
        }

        if (config.getPlatform() != null && !config.getPlatform().trim().isEmpty()) {
            return config.getPlatform();
        }

        // 未指定平台时走租户默认平台，而不是写死某个供应商：部署环境只配置了
        // 默认平台凭据时，写死平台会让种子/未配置节点的 Agent 必然执行失败。
        return "default";
    }

    private String getModelName(NodeInput input, String platform) {
        String model = input.getParameter(FieldKey.MODEL, null);
        if (model != null && !model.trim().isEmpty()) {
            return model;
        }

        if (config.getModelName() != null && !config.getModelName().trim().isEmpty()) {
            return config.getModelName();
        }

        return null;
    }

    /**
     * 声明本节点需要的输入：可选的 query，配置项 platform、modelName、temperature，
     * 以及带默认值的 defaultPrompt。
     *
     * @return 输入参数声明列表，供图校验与参数组装使用
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of(
                NodeInputParam.apiOptional("query", "string", "用户提问/输入文本", ""),
                NodeInputParam.config("platform", "string", "AI 平台编码（如 SILICON_FLOW）"),
                NodeInputParam.config("modelName", "string", "模型名称"),
                NodeInputParam.config("temperature", "number", "温度参数"),
                NodeInputParam.defaultVal(
                        "defaultPrompt", "string", "默认 Prompt（无 query 时使用）", "你是一个智能助手"));
    }
}
