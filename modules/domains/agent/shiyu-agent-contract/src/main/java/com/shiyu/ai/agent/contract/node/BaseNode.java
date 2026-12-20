package com.shiyu.ai.agent.contract.node;

import com.shiyu.ai.agent.contract.ExecutionHistoryService;
import com.shiyu.ai.agent.contract.FailureSummary;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 所有流程节点的模板方法骨架：子类只实现 {@link #doExecute}，本类统一编排
 * 参数处理、单次超时、失败重试、审批上抛、errorStrategy 兜底与执行历史记录。
 *
 * <p>留在契约层的原因：教育等业务域节点只依赖 agent-contract 并直接继承本类，
 * 骨架本身（配置类型、重试/超时策略端口、历史记录端口）即契约本质；
 * 具体机制已下沉到 {@link NodeExecutionPolicy} 实现，本类只做编排。
 */
@Setter
@Getter
@Slf4j
public abstract class BaseNode {

    /** 节点配置，含重试次数、超时与异常策略，创建时由工厂绑定。 */
    protected NodeConfig config;

    /** 执行历史记录端口，为空时不记录；创建时由工厂注入。 */
    protected ExecutionHistoryService executionHistoryService;

    /**
     * 节点重试/超时横切策略，默认共享单例；装配层经 NodeInstanceFactory 注入容器 Bean 替换，
     * 两条路径机制一致（见 {@link NodeExecutionPolicy}）。
     */
    protected NodeExecutionPolicy executionPolicy = DefaultNodeExecutionPolicy.shared();

    /** 以空配置创建节点，配置随后由工厂或子类构造器绑定。 */
    public BaseNode() {
        this.config = NodeConfig.builder().build();
    }

    /**
     * 以指定配置创建节点。
     *
     * @param config 节点配置
     */
    public BaseNode(NodeConfig config) {
        this.config = config;
    }

    /**
     * 执行节点：参数处理后按配置做超时+重试地调用 {@link #doExecute}，
     * 成功返回输出 Map；审批异常与重试中断直接上抛（暂停语义），其余失败
     * 按 errorStrategy 兜底（IGNORE/DEFAULT）或抛出（THROW）。
     *
     * @param stateData 图共享状态，为空按空 Map 处理
     * @return 节点输出，写回图状态
     * @throws Exception 审批待处理、重试被中断或 errorStrategy 为 THROW 时抛出
     */
    public Map<String, Object> apply(Map<String, Object> stateData) throws Exception {
        stateData = stateData == null ? Map.of() : stateData;
        long startTime = System.currentTimeMillis();
        String executionId = null;
        ActorContext actor = null;

        try {
            beforeExecute(stateData);

            NodeInput input = processParameters(stateData);

            int retries = Optional.ofNullable(config.getRetryCount()).orElse(0);
            long timeoutMs = Optional.ofNullable(config.getTimeout()).orElse(30000L);
            long retryIntervalMs = Optional.ofNullable(config.getRetryInterval()).orElse(1000L);

            if (executionHistoryService != null) {
                actor = actor(stateData);
                executionId =
                        executionHistoryService.startExecution(
                                actor,
                                getStr(stateData, NodeFields.FieldKey.AGENT_ID),
                                getStr(stateData, NodeFields.FieldKey.VERSION),
                                getStr(stateData, NodeFields.FieldKey.SESSION_ID),
                                config.getNodeId(),
                                config.getNodeType() != null
                                        ? config.getNodeType().getCode()
                                        : null,
                                String.valueOf(input.toMap()));
            }

            ActorContext historyActor = actor;
            String historyExecutionId = executionId;
            Map<String, Object> state = stateData;
            try {
                return executionPolicy.executeWithRetry(
                        () -> {
                            NodeOutput output =
                                    executionPolicy.executeWithTimeout(
                                            () -> doExecute(input),
                                            timeoutMs,
                                            () ->
                                                    new Exception(
                                                            "节点执行超时 ("
                                                                    + timeoutMs
                                                                    + "ms): "
                                                                    + config.getNodeName()));
                            if (output == null) {
                                throw new IllegalStateException(
                                        "节点返回空结果: nodeId="
                                                + config.getNodeId()
                                                + ", nodeName="
                                                + config.getNodeName());
                            }
                            if (!output.isSuccess()) {
                                throw new IllegalStateException(
                                        "节点执行失败: nodeId="
                                                + config.getNodeId()
                                                + ", nodeName="
                                                + config.getNodeName()
                                                + ", 原因: "
                                                + (output.getMsg() == null
                                                                || output.getMsg().isBlank()
                                                        ? "节点未提供失败原因"
                                                        : output.getMsg()));
                            }
                            afterExecute(state, output);
                            if (executionHistoryService != null && historyExecutionId != null) {
                                executionHistoryService.completeExecution(
                                        historyActor,
                                        historyExecutionId,
                                        String.valueOf(output.toMap()),
                                        1,
                                        null);
                            }
                            return output.toMap();
                        },
                        NodeExecutionPolicy.RetrySettings.fixedInterval(retries, retryIntervalMs),
                        error -> !(error instanceof NodeApprovalRequiredException),
                        retryListener(historyExecutionId));
            } catch (NodeApprovalRequiredException | NodeExecutionPolicy.RetryInterruptedException e) {
                throw e;
            } catch (Exception lastError) {
                Map<String, Object> fallback = handleException(stateData, lastError, executionId);
                if (executionHistoryService != null && executionId != null) {
                    executionHistoryService.completeExecution(
                            actor,
                            executionId,
                            String.valueOf(fallback),
                            2,
                            FailureSummary.summarize(lastError));
                }
                return fallback;
            }

        } catch (Exception e) {
            if (e instanceof NodeApprovalRequiredException) throw e;
            log.error(
                    "节点执行失败: nodeId={}, nodeName={}, executionId={}",
                    config.getNodeId(),
                    config.getNodeName(),
                    executionId,
                    e);
            if (executionHistoryService != null && executionId != null) {
                executionHistoryService.completeExecution(
                        actor, executionId, null, 2, FailureSummary.summarize(e));
            }
            throw e;
        } finally {
            long duration = System.currentTimeMillis() - startTime;
            if (duration > 1000) {
                log.info(
                        "节点执行耗时: nodeNamePresent={}, durationMs={}",
                        config.getNodeName() != null,
                        duration);
            }
        }
    }

    /**
     * 重试过程的日志监听：记录每次失败与重试，不影响重试判定。
     *
     * @param executionId 执行历史 ID，无历史记录时为 null，仅用于日志关联
     * @return 重试监听器
     */
    private NodeExecutionPolicy.AttemptListener retryListener(String executionId) {
        return new NodeExecutionPolicy.AttemptListener() {
            @Override
            public void onFailure(int attempt, int maxRetries, Exception error) {
                log.warn(
                        "节点执行失败: nodeId={}, nodeName={}, executionId={}, attempt={}/{},"
                                + " errorType={}, errorMessage={}",
                        config.getNodeId(),
                        config.getNodeName(),
                        executionId,
                        attempt,
                        maxRetries,
                        error.getClass().getSimpleName(),
                        error.getMessage());
            }

            @Override
            public void onRetry(int attempt, int maxRetries, long delayMs) {
                log.warn(
                        "节点重试: nodeId={}, nodeName={}, executionId={}, attempt={}/{}",
                        config.getNodeId(),
                        config.getNodeName(),
                        executionId,
                        attempt,
                        maxRetries);
            }
        };
    }

    /**
     * 执行前钩子：默认只记录日志，子类可覆盖做前置校验。
     *
     * @param stateData 图共享状态
     */
    protected void beforeExecute(Map<String, Object> stateData) {
        log.info("开始执行节点: nodeNamePresent={}", config.getNodeName() != null);
        if ("DEBUG".equalsIgnoreCase(config.getLogLevel())) {
            log.debug(
                    "节点配置: nodeIdPresent={}, nodeTypePresent={}, timeoutMs={}, retryCount={},"
                            + " errorStrategyPresent={}",
                    config.getNodeId() != null,
                    config.getNodeType() != null,
                    config.getTimeout(),
                    config.getRetryCount(),
                    config.getErrorStrategy() != null);
        }
    }

    /**
     * 把图共享状态转换为节点输入，子类可覆盖做参数裁剪或校验。
     *
     * @param stateData 图共享状态
     * @return 节点输入
     */
    protected NodeInput processParameters(Map<String, Object> stateData) {
        log.debug("处理节点参数: nodeNamePresent={}", config.getNodeName() != null);
        return NodeInput.fromMap(stateData);
    }

    /**
     * 节点核心逻辑，由子类实现；失败抛异常交给骨架重试/兜底，
     * 需要人工审批时抛 {@link NodeApprovalRequiredException} 触发暂停。
     *
     * @param input 节点输入
     * @return 节点输出，success 为 false 时按失败处理
     * @throws Exception 执行失败或需要审批时抛出
     */
    protected abstract NodeOutput doExecute(NodeInput input) throws Exception;

    /**
     * 执行成功后钩子：默认只记录日志，子类可覆盖做后置处理。
     *
     * @param stateData 图共享状态
     * @param output 节点输出
     */
    protected void afterExecute(Map<String, Object> stateData, NodeOutput output) {
        log.info("节点执行完成: nodeNamePresent={}", config.getNodeName() != null);
    }

    /**
     * 重试耗尽后的兜底：按配置 errorStrategy 返回空结果（IGNORE）、
     * 默认结果（DEFAULT）或抛出（THROW 及未知策略）。
     *
     * @param stateData 图共享状态
     * @param e 最后一次失败异常
     * @return 兜底输出
     */
    protected Map<String, Object> handleException(Map<String, Object> stateData, Exception e) {
        return handleException(stateData, e, null);
    }

    private Map<String, Object> handleException(
            Map<String, Object> stateData, Exception e, String executionId) {
        String errorStrategy = config.getErrorStrategy();

        switch (errorStrategy) {
            case "IGNORE":
                log.warn(
                        "忽略节点异常，继续执行: nodeId={}, nodeName={}, executionId={}",
                        config.getNodeId(),
                        config.getNodeName(),
                        executionId,
                        e);
                return Collections.emptyMap();

            case "DEFAULT":
                log.warn(
                        "使用默认值处理节点异常: nodeId={}, nodeName={}, executionId={}",
                        config.getNodeId(),
                        config.getNodeName(),
                        executionId,
                        e);
                return createDefaultResult();

            case "THROW":
            default:
                log.error(
                        "抛出节点异常: nodeId={}, nodeName={}, executionId={}",
                        config.getNodeId(),
                        config.getNodeName(),
                        executionId,
                        e);
                throw new RuntimeException(
                        "节点执行失败: nodeId="
                                + config.getNodeId()
                                + ", nodeName="
                                + config.getNodeName(),
                        e);
        }
    }

    /**
     * 拼节点失败说明：保留面向调用方的前缀文案，服务层给了具体原因时附在后面，
     * 使失败结果经骨架上抛与落库后仍能看出根因。原因应为服务层错误信息，
     * 调用方不得传入密钥、提示词等敏感内容。
     *
     * @param prefix 失败文案前缀，如「意图识别失败，请稍后重试」
     * @param detail 服务层返回的具体失败原因，可为 null 或空白
     * @return 无具体原因时为前缀本身，否则为「前缀（原因：detail）」
     */
    protected static String failureMessage(String prefix, String detail) {
        if (detail == null || detail.isBlank()) {
            return prefix;
        }
        return prefix + "（原因：" + detail.strip() + "）";
    }

    /**
     * errorStrategy 为 DEFAULT 时的兜底输出，子类可覆盖提供类型相关的默认值。
     *
     * @return 带 error 与 status 标记的默认结果
     */
    protected Map<String, Object> createDefaultResult() {
        return Map.of(NodeFields.FieldKey.ERROR.key(), "使用默认值处理",
                NodeFields.FieldKey.STATUS.key(), "DEFAULT_APPLIED");
    }

    /**
     * 该节点所需的输入参数定义列表，子类覆盖返回其从图状态读取的入参元信息；
     * AgentLoader 聚合后存入版本 ext_fields，用于接口文档推导和运行时参数校验。
     *
     * @return 输入参数定义列表，子类覆盖时不能返回 null（返回空列表即可）
     */
    public List<NodeInputParam> getRequiredInputs() {
        return Collections.emptyList();
    }

    private static String getStr(Map<String, Object> data, NodeFields.FieldKey key) {
        Object v = data.get(key.key());
        return v != null ? v.toString() : null;
    }

    private static ActorContext actor(Map<String, Object> data) {
        return NodeActorContext.require(data);
    }
}
