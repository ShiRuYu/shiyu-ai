package com.shiyu.ai.agent.contract.node;

import com.shiyu.ai.agent.contract.ExecutionHistoryService;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;

/**
 * 执行 Base 相关流程节点的输入处理和状态转移。
 */
@Setter
@Getter
@Slf4j
public abstract class BaseNode {

    /**
     * 配置，表示当前对象中的对应属性。
     */
    protected NodeConfig config;

    /**
     * executionHistoryService 属性，保存当前对象中的业务数据或协作依赖。
     */
    protected ExecutionHistoryService executionHistoryService;

    /**
     * 节点重试/超时横切策略，默认共享单例；装配层经 NodeInstanceFactory 注入容器 Bean 替换，
     * 两条路径机制一致（见 {@link NodeExecutionPolicy}）。
     */
    protected NodeExecutionPolicy executionPolicy = DefaultNodeExecutionPolicy.shared();

    /**
     * {@code BaseNode} 创建并初始化当前类型实例。
     */
    public BaseNode() {
        this.config = NodeConfig.builder().build();
    }

    /**
     * 执行 Base 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param config 用于完成本次业务处理的 config 参数。
     */
    public BaseNode(NodeConfig config) {
        this.config = config;
    }

    /**
     * 执行 Base 相关业务数据，并返回处理结果。
     *
     * @param stateData 用于完成本次业务处理的 stateData 参数。
     * @return 返回 Base 相关操作生成的结果数据。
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
                            if (output == null || !output.isSuccess()) {
                                throw new IllegalStateException(
                                        "node returned an unsuccessful result");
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
                        new NodeExecutionPolicy.AttemptListener() {
                            @Override
                            public void onFailure(int attempt, int maxRetries, Exception error) {
                                log.warn(
                                        "节点执行失败: nodeNameLength={}, attempt={}/{}, errorType={},"
                                                + " errorMessageLength={}",
                                        valueLength(config.getNodeName()),
                                        attempt,
                                        maxRetries,
                                        error.getClass().getSimpleName(),
                                        valueLength(error.getMessage()));
                            }

                            @Override
                            public void onRetry(int attempt, int maxRetries, long delayMs) {
                                log.warn(
                                        "节点重试：nodeNamePresent={}, attempt={}/{}",
                                        config.getNodeName() != null,
                                        attempt,
                                        maxRetries);
                            }
                        });
            } catch (NodeApprovalRequiredException | NodeExecutionPolicy.RetryInterruptedException e) {
                throw e;
            } catch (Exception lastError) {
                Map<String, Object> fallback = handleException(stateData, lastError);
                if (executionHistoryService != null && executionId != null) {
                    executionHistoryService.completeExecution(
                            actor,
                            executionId,
                            String.valueOf(fallback),
                            2,
                            lastError.getMessage());
                }
                return fallback;
            }

        } catch (Exception e) {
            if (e instanceof NodeApprovalRequiredException) throw e;
            log.error(
                    "节点执行失败: nodeNameLength={}, errorType={}, errorMessageLength={}",
                    valueLength(config.getNodeName()),
                    e.getClass().getSimpleName(),
                    valueLength(e.getMessage()));
            if (executionHistoryService != null && executionId != null) {
                executionHistoryService.completeExecution(
                        actor, executionId, null, 2, e.getMessage());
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
     * 执行 Base 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param stateData 用于完成本次业务处理的 stateData 参数。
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
     * 处理 Base 相关业务数据，并返回处理结果。
     *
     * @param stateData 用于完成本次业务处理的 stateData 参数。
     * @return 返回 Base 相关操作生成的结果数据。
     */
    protected NodeInput processParameters(Map<String, Object> stateData) {
        log.debug("处理节点参数: nodeNamePresent={}", config.getNodeName() != null);
        return NodeInput.fromMap(stateData);
    }

    /**
     * 执行 Base 相关业务数据，并返回处理结果。
     *
     * @param input 用于完成本次业务处理的 input 参数。
     * @return 返回 Base 相关操作生成的结果数据。
     */
    protected abstract NodeOutput doExecute(NodeInput input) throws Exception;

    /**
     * 执行 Base 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param stateData 用于完成本次业务处理的 stateData 参数。
     * @param output 用于完成本次业务处理的 output 参数。
     */
    protected void afterExecute(Map<String, Object> stateData, NodeOutput output) {
        log.info("节点执行完成: nodeNamePresent={}", config.getNodeName() != null);
    }

    /**
     * 处理 Base 相关业务数据，并返回处理结果。
     *
     * @param stateData 用于完成本次业务处理的 stateData 参数。
     * @param e 用于完成本次业务处理的 e 参数。
     * @return 返回 Base 相关操作生成的结果数据。
     */
    protected Map<String, Object> handleException(Map<String, Object> stateData, Exception e) {
        String errorStrategy = config.getErrorStrategy();

        switch (errorStrategy) {
            case "IGNORE":
                log.warn(
                        "忽略节点异常，继续执行: errorType={}, errorMessageLength={}",
                        e.getClass().getSimpleName(),
                        valueLength(e.getMessage()));
                return Collections.emptyMap();

            case "DEFAULT":
                log.warn(
                        "使用默认值处理节点异常: errorType={}, errorMessageLength={}",
                        e.getClass().getSimpleName(),
                        valueLength(e.getMessage()));
                return createDefaultResult();

            case "THROW":
            default:
                log.error(
                        "抛出节点异常: errorType={}, errorMessageLength={}",
                        e.getClass().getSimpleName(),
                        valueLength(e.getMessage()));
                throw new RuntimeException("节点执行失败: " + config.getNodeName(), e);
        }
    }

    /**
     * 创建或保存 Base 相关业务数据，并返回处理结果。
     *
     * @return 返回 Base 相关操作生成的结果数据。
     */
    protected Map<String, Object> createDefaultResult() {
        return Map.of(NodeFields.FieldKey.ERROR.key(), "使用默认值处理",
                NodeFields.FieldKey.STATUS.key(), "DEFAULT_APPLIED");
    }

    private static int valueLength(String value) {
        return value == null ? 0 : value.length();
    }

    /**
     * 获取该节点所需的输入参数定义列表
     *
     * <p>子类应覆盖此方法，返回该节点从 AgentState 读取的所有入参的元信息。 这些信息将被 AgentLoader 聚合后存入 agent_version / agent_def
     * 的 ext_fields， 用于接口文档推导和运行时参数校验。
     *
     * @return 输入参数定义列表，子类覆盖时不能返回 null（返回空列表即可）
     */
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.Collections.emptyList();
    }

    private static String getStr(Map<String, Object> data, NodeFields.FieldKey key) {
        Object v = data.get(key.key());
        return v != null ? v.toString() : null;
    }

    private static ActorContext actor(Map<String, Object> data) {
        return NodeActorContext.require(data);
    }
}
