package com.shiyu.ai.agent.implementation.node.output;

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
 * 输出格式化节点：把上游文本按配置转成 JSON、XML、Markdown、HTML 或纯文本，
 * 也可套用模板，结果写入 FORMATTED_CONTENT 与 MESSAGES。
 *
 * @author shiyu-ai
 */
@Setter
@Getter
@Slf4j
public class OutputFormatNode extends BaseNode {

    /** 节点配置，决定输出格式、是否美化与模板；为空时构造器补默认值。 */
    private OutputFormatConfig config;

    /** 备选的输入字段键集合，按优先级从高到低排列 */
    private static final FieldKey[] GET_CONTENT_KEYS = {
        FieldKey.CONTENT, FieldKey.RESPONSE, FieldKey.RESULT,
        FieldKey.OUTPUT, FieldKey.ANSWER, FieldKey.TOOL_RESULT, FieldKey.MESSAGES
    };

    /**
     * 私有构造函数，强制使用 Builder 模式
     *
     * @param config 节点配置
     */
    private OutputFormatNode(OutputFormatConfig config) {
        super(config != null ? config : new OutputFormatConfig());
        this.config = config != null ? config : new OutputFormatConfig();
        // 设置节点类型为 OUTPUT_FORMAT
        this.config.setNodeType(NodeType.OUTPUT_FORMAT);
    }

    /**
     * 获取 Builder 实例
     *
     * @return Builder 实例
     */
    public static Builder builder() {
        return new Builder();
    }

    /** OutputFormatNode 的构建器，仅需可选的节点配置。 */
    public static class Builder {
        private OutputFormatConfig config;

        /**
         * 设置节点配置
         *
         * @param config 节点配置
         * @return Builder 实例
         */
        public Builder config(OutputFormatConfig config) {
            this.config = config;
            return this;
        }

        /**
         * 构建并返回 OutputFormatNode 实例
         *
         * @return OutputFormatNode 实例
         */
        public OutputFormatNode build() {
            return new OutputFormatNode(config);
        }
    }

    /**
     * 按 content、response、result、output、answer、messages 的优先级取首个非空上游值并格式化。
     *
     * <p>配置为已知格式（JSON、XML、MARKDOWN、HTML、TEXT、PLAIN_TEXT）时按该格式转换，
     * 其中 TEXT 与 PLAIN_TEXT 等价（TEXT 为配置默认值与注册表选项，PLAIN_TEXT 为别名）：
     * 纯文本先套用模板（替换 {content} 与 {result}），未配模板时按 prettyPrint 决定是否压缩空白。
     * 未知格式同样走模板/美化回退。异常收敛为失败输出，不向外抛出。
     *
     * @param input 上游输出，含待格式化的文本字段
     * @return 成功时 data 含 FORMATTED_CONTENT 与 MESSAGES（同一格式化文本）；异常时为失败输出
     */
    @Override
    protected NodeOutput doExecute(NodeInput input) throws Exception {
        log.info("执行输出格式化节点：{}", config.getNodeName());
        log.debug(
                "格式化配置：outputFormat={}, prettyPrint={}, template={}",
                config.getOutputFormat(),
                config.getPrettyPrint(),
                config.getTemplate());

        try {
            // 1. 获取待格式化的内容
            String content = getContent(input);

            // 2. 根据配置进行格式化
            String formattedContent = formatContent(content);

            // 3. 构建输出结果
            NodeOutput output = new NodeOutput();
            output.setSuccess(true);
            output.setMsg("输出格式化成功");
            output.addData(FieldKey.FORMATTED_CONTENT, formattedContent);
            output.addData(FieldKey.MESSAGES, formattedContent);

            log.info("输出格式化成功");
            return output;

        } catch (Exception e) {
            log.error("输出格式化节点执行失败", e);
            NodeOutput output = new NodeOutput();
            output.setSuccess(false);
            output.setMsg("输出格式化节点执行失败，请稍后重试");
            return output;
        }
    }

    /** 获取待格式化的内容 */
    private String getContent(NodeInput input) {
        // 尝试多个可能的键，按优先级查找
        for (FieldKey fieldKey : GET_CONTENT_KEYS) {
            Object value = input.getParameter(fieldKey, null);
            if (value != null) {
                return value.toString();
            }
        }

        return "";
    }

    /** 格式化内容 */
    private String formatContent(String content) {
        String format = config.getOutputFormat();

        // 根据格式类型进行处理
        if (format != null) {
            switch (format) {
                case "JSON":
                    return formatAsJson(content);
                case "XML":
                    return formatAsXml(content);
                case "MARKDOWN":
                    return formatAsMarkdown(content);
                case "HTML":
                    return formatAsHtml(content);
                case "TEXT":
                case "PLAIN_TEXT":
                    return formatAsPlainText(content);
                default:
                    log.warn("未知的输出格式：{}，使用纯文本", format);
            }
        }

        return formatAsPlainText(content);
    }

    /** 纯文本格式化：有模板时套用模板，否则按 prettyPrint 决定是否压缩空白。 */
    private String formatAsPlainText(String content) {
        if (config.getTemplate() != null && !config.getTemplate().isEmpty()) {
            return applyTemplate(content);
        }
        return config.getPrettyPrint() != null && config.getPrettyPrint()
                ? prettifyContent(content)
                : content;
    }

    /** 格式化为 JSON */
    private String formatAsJson(String content) {
        try {
            Map<String, Object> parsed = JSONUtils.parseMap(content);
            if (parsed != null) {
                if (config.getPrettyPrint() != null && config.getPrettyPrint()) {
                    return JSONUtils.toPrettyJsonString(parsed);
                }
                return JSONUtils.toJsonString(parsed);
            }
        } catch (Exception parseFailure) {
            // 内容不是 JSON 属预期输入形态，走转义兜底；debug 留痕区分解析器故障与普通文本，不记内容原文。
            log.debug(
                    "JSON 格式化解析失败，走转义兜底: nodeId={}, contentLength={}, errorType={}, errorMessage={}",
                    config.getNodeId(),
                    content.length(),
                    parseFailure.getClass().getSimpleName(),
                    parseFailure.getMessage());
        }
        String escaped = content.replace("\"", "\\\"");
        return "{\"result\": \"" + escaped + "\"}";
    }

    /** 格式化为 XML */
    private String formatAsXml(String content) {
        return "<response>\n  <content>" + content + "</content>\n</response>";
    }

    /** 格式化为 Markdown */
    private String formatAsMarkdown(String content) {
        // 简单的 Markdown 格式化
        return "## 回复\n\n" + content + "\n";
    }

    /** 格式化为 HTML */
    private String formatAsHtml(String content) {
        return "<div class=\"response\">\n  <p>" + content + "</p>\n</div>";
    }

    /** 应用模板 */
    private String applyTemplate(String content) {
        String template = config.getTemplate();
        return template.replace("{content}", content).replace("{result}", content);
    }

    /** 美化内容 */
    private String prettifyContent(String content) {
        // 简单的文本美化：添加适当的换行和空格
        return content.trim().replaceAll("\\s+", " ");
    }

    /**
     * 声明待格式化内容（content、response）与输出格式、美化开关两项配置。
     *
     * @return 输入参数声明列表
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of(
                NodeInputParam.previous("content", "string", "待格式化内容"),
                NodeInputParam.previous("response", "object", "响应内容"),
                NodeInputParam.config(
                        "outputFormat",
                        "string",
                        "输出格式（TEXT/PLAIN_TEXT/JSON/XML/MARKDOWN/HTML，TEXT 与 PLAIN_TEXT 等价）"),
                NodeInputParam.config("prettyPrint", "boolean", "是否美化输出"));
    }
}
