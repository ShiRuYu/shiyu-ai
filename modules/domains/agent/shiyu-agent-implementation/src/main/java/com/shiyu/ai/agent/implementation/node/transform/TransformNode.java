package com.shiyu.ai.agent.implementation.node.transform;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeInputParam;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.common.foundation.utils.JSONUtils;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;

/**
 * 数据转换节点：按 input、data、content、text、query 的优先级取首个非空上游值，
 * 按转换类型做大小写、去空白、JSON 与 Map 互转或 {input} 模板替换，
 * 结果写入 TRANSFORMED_DATA，字符串结果同时写入 MESSAGES。
 *
 * @author shiyu-ai
 */
@Setter
@Getter
@Slf4j
public class TransformNode extends BaseNode {

    /** 节点配置，提供默认转换类型与模板；为空时构造器补默认值。 */
    private TransformConfig config;

    /** 备选的输入字段键，按优先级从高到低排列 */
    private static final FieldKey[] GET_INPUT_KEYS = {
        FieldKey.INPUT, FieldKey.DATA, FieldKey.CONTENT, FieldKey.TEXT, FieldKey.QUERY
    };

    /**
     * 私有构造函数，强制使用 Builder 模式
     *
     * @param config 节点配置
     */
    private TransformNode(TransformConfig config) {
        super(config != null ? config : new TransformConfig());
        this.config = config != null ? config : new TransformConfig();
        // 设置节点类型为 TRANSFORM
        this.config.setNodeType(NodeType.TRANSFORM);
    }

    /**
     * 获取 Builder 实例
     *
     * @return Builder 实例
     */
    public static Builder builder() {
        return new Builder();
    }

    /** TransformNode 的构建器，仅需可选的节点配置。 */
    public static class Builder {
        private TransformConfig config;

        /**
         * 设置节点配置
         *
         * @param config 节点配置
         * @return Builder 实例
         */
        public Builder config(TransformConfig config) {
            this.config = config;
            return this;
        }

        /**
         * 构建并返回 TransformNode 实例
         *
         * @return TransformNode 实例
         */
        public TransformNode build() {
            return new TransformNode(config);
        }
    }

    /**
     * 取上游文本并按转换类型转换：UPPERCASE、LOWERCASE、TRIM、JSON_TO_MAP、
     * MAP_TO_JSON 或 TEMPLATE。
     *
     * <p>转换类型优先取 input 的 transformType、缺省用配置；类型为空或未知时原样返回输入，
     * JSON 解析失败时内部返回空 Map，均不算节点失败。其它异常收敛为失败输出。
     *
     * @param input 上游输出，含待转换文本及可选的 transformType
     * @return 成功时 data 含 TRANSFORMED_DATA，字符串结果另含 MESSAGES；异常时为失败输出
     */
    @Override
    protected NodeOutput doExecute(NodeInput input) throws Exception {
        log.info("执行数据转换节点：{}", config.getNodeName());
        log.debug(
                "转换配置：transformType={}, inputFormat={}, outputFormat={}",
                config.getTransformType(),
                config.getInputFormat(),
                config.getOutputFormat());

        try {
            // 1. 获取输入数据
            String inputData = getInputData(input);

            // 2. 根据转换类型执行转换
            Object result =
                    transformData(
                            inputData,
                            input.getParameter(FieldKey.TRANSFORM_TYPE, config.getTransformType()));

            // 3. 构建输出结果
            NodeOutput output = new NodeOutput();
            output.setSuccess(true);
            output.setMsg("数据转换成功");
            output.addData(FieldKey.TRANSFORMED_DATA, result);

            // 将转换后的数据也添加到 messages（标准格式）
            if (result instanceof String str) {
                output.addData(FieldKey.MESSAGES, str);
            }

            log.info("数据转换成功");
            return output;

        } catch (Exception e) {
            log.error("数据转换节点执行失败", e);
            NodeOutput output = new NodeOutput();
            output.setSuccess(false);
            output.setMsg("数据转换节点执行失败，请稍后重试");
            return output;
        }
    }

    /** 获取输入数据 */
    private String getInputData(NodeInput input) {
        // 尝试多个可能的键，按优先级查找
        for (FieldKey fieldKey : GET_INPUT_KEYS) {
            Object value = input.getParameter(fieldKey, null);
            if (value != null) {
                return value.toString();
            }
        }

        return "";
    }

    /** 执行数据转换 */
    private Object transformData(String inputData, String transformType) {
        if (transformType == null) {
            return inputData;
        }

        switch (transformType) {
            case "UPPERCASE":
                return inputData.toUpperCase();
            case "LOWERCASE":
                return inputData.toLowerCase();
            case "TRIM":
                return inputData.trim();
            case "JSON_TO_MAP":
                return parseJsonToMap(inputData);
            case "MAP_TO_JSON":
                return convertMapToJson(inputData);
            case "TEMPLATE":
                return applyTemplate(inputData);
            default:
                log.warn("未知的转换类型：{}，返回原始数据", transformType);
                return inputData;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseJsonToMap(String json) {
        try {
            return JSONUtils.parseMap(json);
        } catch (Exception e) {
            log.warn(
                    "JSON 解析失败，返回空 Map: nodeId={}, errorType={}, errorMessage={}",
                    config.getNodeId(),
                    e.getClass().getSimpleName(),
                    e.getMessage());
            return Map.of();
        }
    }

    private String convertMapToJson(String mapData) {
        try {
            Map<String, Object> map = JSONUtils.parseMap(mapData);
            return map != null ? JSONUtils.toJsonString(map) : "{}";
        } catch (Exception e) {
            log.warn(
                    "Map 转换 JSON 失败，尝试视为 Map 字符串: nodeId={}, errorType={}, errorMessage={}",
                    config.getNodeId(),
                    e.getClass().getSimpleName(),
                    e.getMessage());
            return "{\"data\": \"" + mapData + "\"}";
        }
    }

    /** 应用模板转换 */
    private String applyTemplate(String inputData) {
        String template = config.getTemplate();
        if (template == null || template.isEmpty()) {
            return inputData;
        }

        // 简单的变量替换
        return template.replace("{input}", inputData);
    }

    /**
     * 声明 input、data、content 三种前序输入与转换类型配置。
     *
     * @return 输入参数声明列表
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of(
                NodeInputParam.previous("input", "object", "输入数据"),
                NodeInputParam.previous("data", "object", "数据内容"),
                NodeInputParam.previous("content", "string", "文本内容"),
                NodeInputParam.config("transformType", "string", "转换类型"));
    }
}
