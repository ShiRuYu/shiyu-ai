package com.shiyu.ai.agent.implementation.node.intent;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeInputParam;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.implementation.service.IntentService;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.List;

/**
 * 意图识别节点：把用户输入交给 {@link IntentService} 判定意图，输出意图编码、
 * 置信度与槽位，并把匹配意图定义的参数映射、槽位默认值与槽位定义透传给下游
 * （通常是工具节点）；条件边据意图编码决定路由。查询为空时直接失败并输出
 * UNKNOWN，识别异常时失败并输出 ERROR，均不向上抛。
 *
 * @author shiyu-ai
 */
@Setter
@Getter
@Slf4j
public class IntentNode extends BaseNode {

    /** 节点配置：意图分类、平台与模型名等，构造时为 null 则用默认配置。 */
    private IntentConfig config;

    /** 意图识别服务（必须依赖） */
    private final IntentService intentService;

    /**
     * 私有构造函数，强制使用 Builder 模式
     *
     * @param config 节点配置
     * @param intentService 意图识别服务
     */
    private IntentNode(IntentConfig config, IntentService intentService) {
        super(config != null ? config : new IntentConfig());
        this.config = config != null ? config : new IntentConfig();
        // 设置节点类型为 INTENT
        this.config.setNodeType(NodeType.INTENT);
        this.intentService = intentService;
    }

    /**
     * 获取 Builder 实例
     *
     * @return Builder 实例
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * IntentNode 构建器：收集配置与意图识别服务，{@link #build()} 时校验服务非空。
     */
    public static class Builder {
        /** 待注入的节点配置，可为 null（构造节点时补默认配置）。 */
        private IntentConfig config;
        /** 待注入的意图识别服务，构建时必填。 */
        private IntentService intentService;

        /**
         * 设置节点配置
         *
         * @param config 节点配置
         * @return Builder 实例
         */
        public Builder config(IntentConfig config) {
            this.config = config;
            return this;
        }

        /**
         * 设置意图识别服务
         *
         * @param intentService 意图识别服务
         * @return Builder 实例
         */
        public Builder intentService(IntentService intentService) {
            this.intentService = intentService;
            return this;
        }

        /**
         * 构建并返回 IntentNode 实例 在构建前会进行必要的校验
         *
         * @return IntentNode 实例
         * @throws IllegalStateException 如果校验失败
         */
        public IntentNode build() {
            // 校验：intentService 不能为空
            if (intentService == null) {
                throw new IllegalStateException("创建 IntentNode 失败：intentService 不能为空");
            }

            // 校验：如果配置了 config，则 config 不能为空对象（可以为 null，会自动创建）
            // 注意：config 允许为 null，会在构造函数中自动创建默认配置

            // 所有校验通过，创建并返回实例
            return new IntentNode(config, intentService);
        }
    }

    /**
     * 识别用户输入的意图：查询为空直接返回失败（意图编码 UNKNOWN）；否则按配置的
     * 分类、平台、模型与输入中的 agentId 调用意图服务，输出意图编码、名称、置信度
     * 与槽位，并从意图定义工厂补上该意图的参数映射、槽位默认值与槽位定义（有才加）。
     * 任何异常都收敛为失败输出（意图编码 ERROR），不向上抛。
     *
     * @param input 节点输入，取 query（用户文本）与 agentId（缺省 "default"）
     * @return 含意图编码、名称、置信度、槽位及可选映射/默认值的节点输出
     */
    @Override
    public NodeOutput doExecute(NodeInput input) {
        log.info(
                "开始执行意图识别节点，输入参数数量：{}",
                input == null || input.toMap() == null ? 0 : input.toMap().size());

        try {
            // 1. 获取用户输入
            String query = input.getParameter(FieldKey.QUERY, "");

            if (query.trim().isEmpty()) {
                NodeOutput output = new NodeOutput();
                output.setSuccess(false);
                output.setMsg("用户输入为空");
                output.addData(FieldKey.INTENT_CODE, "UNKNOWN");
                return output;
            }

            // 2. 调用意图识别服务（通过 category + agentId 查找定义）
            String category = config.getCategory();
            String agentId = input.getParameter(FieldKey.AGENT_ID, "default");
            String platform = config.getPlatform();
            String modelName = config.getModelName();
            var actor = com.shiyu.ai.agent.contract.node.NodeActorContext.require(input.toMap());
            IntentService.IntentRecognitionResult result =
                    intentService.recognize(
                            agentId, category, query, platform, modelName,
                            actor.tenantId().value(), actor.userId().value());

            // 3. 构建输出结果
            NodeOutput output = new NodeOutput();
            output.setSuccess(result.success());
            output.setMsg(
                    result.success()
                            ? "意图识别成功"
                            : failureMessage("意图识别失败，请稍后重试", result.errorMessage()));
            if (!result.success()) {
                log.error(
                        "意图识别失败: agentId={}, category={}, platform={}, model={},"
                                + " errorMessage={}",
                        agentId,
                        category,
                        platform,
                        modelName,
                        result.errorMessage());
            }

            // 4. 添加识别结果到输出（路由由条件边从 IntentDefinitionFactory 驱动）
            output.addData(FieldKey.INTENT_CODE, result.intentCode());
            output.addData(FieldKey.INTENT_NAME, result.intentName());
            output.addData(FieldKey.CONFIDENCE, result.confidence());
            output.addData(FieldKey.SLOTS, result.slots());

            // 5. 从工厂查找 IntentDefinition，将参数映射和 slot schema 传递给下游工具节点
            String intentCode = result.intentCode();
            if (intentCode != null && !intentCode.trim().isEmpty()) {
                List<IntentDefinition> defs = IntentDefinitionFactory.getAll(agentId);
                for (IntentDefinition def : defs) {
                    if (intentCode.equals(def.getCode())) {
                        if (def.getParameterMapping() != null
                                && !def.getParameterMapping().isEmpty()) {
                            output.addData(FieldKey.PARAMETER_MAPPING, def.getParameterMapping());
                        }
                        if (def.getSlotDefaults() != null && !def.getSlotDefaults().isEmpty()) {
                            output.addData(FieldKey.SLOT_DEFAULTS, def.getSlotDefaults());
                        }
                        if (def.getSlots() != null && !def.getSlots().isEmpty()) {
                            output.addData(FieldKey.SLOT_DEFINITIONS, def.getSlots());
                        }
                        log.debug(
                                "意图 {} 携带 mapping={}, defaults={}, slots={}",
                                intentCode,
                                def.getParameterMapping(),
                                def.getSlotDefaults(),
                                def.getSlots());
                        break;
                    }
                }
            }

            log.info(
                    "意图识别完成，intentCode={}, confidence={}",
                    result.intentCode(),
                    result.confidence());
            return output;

        } catch (Exception e) {
            log.error("意图识别失败", e);
            NodeOutput output = new NodeOutput();
            output.setSuccess(false);
            output.setMsg("意图识别失败，请稍后重试");
            output.addData(FieldKey.INTENT_CODE, "ERROR");
            return output;
        }
    }

    /**
     * 声明本节点需要的输入：API 必填的 query、上游传入的 agentId，
     * 以及配置项 category 与 confidenceThreshold。
     *
     * @return 输入参数声明列表，供图校验与参数组装使用
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of(
                NodeInputParam.apiRequired("query", "string", "用户输入文本"),
                NodeInputParam.previous("agentId", "string", "所属 Agent ID"),
                NodeInputParam.config("category", "string", "意图分类"),
                NodeInputParam.config("confidenceThreshold", "number", "置信度阈值"));
    }
}
