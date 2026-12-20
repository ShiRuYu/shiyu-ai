package com.shiyu.ai.agent.implementation.node.rag;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeInputParam;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.*;
import java.util.stream.Collectors;

/**
 * RAG 增强节点：对上游检索文档按 score 降序处理，支持 SUMMARIZATION（摘要合并）、
 * RE_RANK（重排序）、FILTER（相似度阈值过滤）三种策略，
 * 产出增强文档列表与截断到 maxLength 内的上下文文本。
 * 无输入文档时跳过增强，并按需透传原上下文。
 */
@Setter
@Getter
@Slf4j
public class RagEnhancementNode extends BaseNode {

    /** 节点配置，提供增强策略与长度、阈值等默认值；为空时构造器补默认值。 */
    private RagEnhancementConfig config;

    private RagEnhancementNode(RagEnhancementConfig config) {
        super(config != null ? config : new RagEnhancementConfig());
        this.config = config != null ? config : new RagEnhancementConfig();
        this.config.setNodeType(NodeType.RAG_ENHANCEMENT);
    }

    /**
     * 创建构建器，用于注入节点配置。
     *
     * @return 新的构建器实例
     */
    public static Builder builder() {
        return new Builder();
    }

    /** RagEnhancementNode 的构建器，仅需可选的节点配置。 */
    public static class Builder {
        /** 待注入的节点配置，可为 null，节点构造时补默认值。 */
        private RagEnhancementConfig config;

        /**
         * 设置节点配置；传 null 时节点构造时使用默认配置。
         *
         * @param config RAG 增强节点配置，可为 null
         * @return 当前构建器，便于链式调用
         */
        public Builder config(RagEnhancementConfig config) {
            this.config = config;
            return this;
        }

        /**
         * 创建节点，未设置配置时使用默认配置。
         *
         * @return RAG 增强节点实例
         */
        public RagEnhancementNode build() {
            return new RagEnhancementNode(config);
        }
    }

    /**
     * 按策略增强检索文档并拼装上下文文本。
     *
     * <p>策略、窗口、长度、阈值与 addContext 优先取 input、缺省回退到配置；
     * 策略缺省为 SUMMARIZATION，未知策略同样按摘要合并处理。
     * 文档为空时返回成功并跳过（addContext 为真时透传原上下文）；
     * 正常执行时 addContext 为真才写入 CONTEXT，ENHANCED_DOCUMENTS、
     * ENHANCED_COUNT 与 ENHANCEMENT_STRATEGY 始终写入。异常收敛为失败输出。
     *
     * @param input 含 documents、context 及可选的策略覆盖项
     * @return 增强后的文档、数量、实际策略与可选上下文；异常时为失败输出
     */
    @Override
    protected NodeOutput doExecute(NodeInput input) throws Exception {
        log.info("执行 RAG 增强节点: {}", config.getNodeName());
        log.debug(
                "增强配置: strategy={}, addContext={}, contextWindowSize={}, maxLength={}",
                config.getEnhancementStrategy(),
                config.getAddContext(),
                config.getContextWindowSize(),
                config.getMaxLength());

        try {
            // 1. 从输入中提取文档列表
            List<Map<String, Object>> documents =
                    input.getParameter(FieldKey.DOCUMENTS, Collections.emptyList());
            String originalContext = input.getParameter(FieldKey.CONTEXT, "");

            if (documents == null || documents.isEmpty()) {
                log.warn("RAG 增强节点: 输入文档列表为空，跳过增强");
                NodeOutput output = new NodeOutput();
                output.setSuccess(true);
                output.setMsg("RAG 增强跳过: 无输入文档");
                Boolean addCtx =
                        input.getParameter(
                                FieldKey.ADD_CONTEXT,
                                config.getAddContext() != null && config.getAddContext());
                if (addCtx != null && addCtx) {
                    output.addData(FieldKey.CONTEXT, originalContext);
                }
                return output;
            }

            // 2. 读取配置参数（优先从 input，回退到 config）
            String strategy =
                    input.getParameter(
                            FieldKey.ENHANCEMENT_STRATEGY, config.getEnhancementStrategy());
            if (strategy == null) {
                strategy = "SUMMARIZATION";
            }
            strategy = strategy.toUpperCase();

            int windowSize =
                    input.getParameter(
                            FieldKey.CONTEXT_WINDOW_SIZE,
                            config.getContextWindowSize() != null
                                    ? config.getContextWindowSize()
                                    : 3);
            int maxLen =
                    input.getParameter(
                            FieldKey.MAX_LENGTH,
                            config.getMaxLength() != null ? config.getMaxLength() : 2000);
            double threshold =
                    input.getParameter(
                            FieldKey.SIMILARITY_THRESHOLD,
                            config.getSimilarityThreshold() != null
                                    ? config.getSimilarityThreshold()
                                    : 0.5);
            Boolean addContext =
                    input.getParameter(
                            FieldKey.ADD_CONTEXT,
                            config.getAddContext() != null && config.getAddContext());

            // 3. 执行增强策略
            EnhancedResult enhanced =
                    switch (strategy) {
                        case "RE_RANK" -> reRank(documents, windowSize, maxLen);
                        case "FILTER" -> filter(documents, threshold, maxLen);
                        default -> summarize(documents, windowSize, maxLen);
                    };

            log.info(
                    "增强策略 [{}]: 输入 {} 篇文档, 输出 {} 篇, 上下文长度 {} 字符",
                    strategy,
                    documents.size(),
                    enhanced.documents().size(),
                    enhanced.context().length());

            // 4. 构建输出
            NodeOutput output = new NodeOutput();
            output.setSuccess(true);
            output.setMsg("RAG 增强成功 (策略: " + strategy + ")");

            if (addContext != null && addContext) {
                output.addData(FieldKey.CONTEXT, enhanced.context());
            }
            output.addData(FieldKey.ENHANCED_DOCUMENTS, enhanced.documents());
            output.addData(FieldKey.ENHANCED_COUNT, enhanced.documents().size());
            output.addData(FieldKey.ENHANCEMENT_STRATEGY, strategy);

            return output;

        } catch (Exception e) {
            log.error("RAG 增强节点执行失败", e);
            NodeOutput output = new NodeOutput();
            output.setSuccess(false);
            output.setMsg("RAG 增强失败，请稍后重试");
            return output;
        }
    }

    // ======================== 增强策略 ========================

    /** SUMMARIZATION: 摘要合并 + 上下文窗口截断 */
    private EnhancedResult summarize(
            List<Map<String, Object>> documents, int windowSize, int maxLen) {
        List<Map<String, Object>> topDocs =
                sortByScore(documents).stream()
                        .limit(Math.max(1, windowSize))
                        .collect(Collectors.toList());

        StringBuilder sb = new StringBuilder();
        sb.append("以下是检索到的相关文档摘要：\n\n");
        for (int i = 0; i < topDocs.size(); i++) {
            Map<String, Object> doc = topDocs.get(i);
            String content = strField(doc, "content", "");
            double score = numField(doc, "score", 0.0);
            sb.append("【文档 ")
                    .append(i + 1)
                    .append("】(相关度: ")
                    .append(String.format("%.2f", score))
                    .append(")\n");
            if (content.length() > maxLen / Math.max(1, topDocs.size())) {
                content = content.substring(0, maxLen / Math.max(1, topDocs.size())) + "...(截断)";
            }
            sb.append(content).append("\n\n");
        }

        String context = sb.toString();
        if (context.length() > maxLen) {
            context = context.substring(0, maxLen) + "\n...(上下文截断)";
        }
        return new EnhancedResult(topDocs, context);
    }

    /** RE_RANK: 按分数重排序 + 上下文窗口 */
    private EnhancedResult reRank(List<Map<String, Object>> documents, int windowSize, int maxLen) {
        List<Map<String, Object>> sorted = sortByScore(documents);
        List<Map<String, Object>> topDocs =
                sorted.stream().limit(Math.max(1, windowSize)).collect(Collectors.toList());

        StringBuilder sb = new StringBuilder();
        sb.append("重排序后的相关文档（按相关度降序）：\n\n");
        for (int i = 0; i < topDocs.size(); i++) {
            Map<String, Object> doc = topDocs.get(i);
            String content = strField(doc, "content", "");
            double score = numField(doc, "score", 0.0);
            sb.append("[")
                    .append(i + 1)
                    .append("] score=")
                    .append(String.format("%.2f", score))
                    .append("\n")
                    .append(content)
                    .append("\n\n");
        }

        String context = sb.toString();
        if (context.length() > maxLen) {
            context = context.substring(0, maxLen) + "\n...(上下文截断)";
        }
        return new EnhancedResult(topDocs, context);
    }

    /** FILTER: 按相似度阈值过滤 + 分数排序 */
    private EnhancedResult filter(
            List<Map<String, Object>> documents, double threshold, int maxLen) {
        List<Map<String, Object>> filtered =
                sortByScore(documents).stream()
                        .filter(doc -> numField(doc, "score", 0.0) >= threshold)
                        .collect(Collectors.toList());

        StringBuilder sb = new StringBuilder();
        sb.append("过滤后的相关文档（阈值: ").append(String.format("%.2f", threshold)).append("）：\n\n");
        for (int i = 0; i < filtered.size(); i++) {
            Map<String, Object> doc = filtered.get(i);
            String content = strField(doc, "content", "");
            double score = numField(doc, "score", 0.0);
            sb.append("【文档 ")
                    .append(i + 1)
                    .append("】(score=")
                    .append(String.format("%.2f", score))
                    .append(")\n")
                    .append(content)
                    .append("\n\n");
        }

        String context = sb.toString();
        if (context.length() > maxLen) {
            context = context.substring(0, maxLen) + "\n...(上下文截断)";
        }
        return new EnhancedResult(filtered, context);
    }

    // ======================== 工具方法 ========================

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> sortByScore(List<Map<String, Object>> documents) {
        List<Map<String, Object>> sorted = new ArrayList<>(documents);
        sorted.sort(
                (a, b) -> {
                    double sa = numField(a, "score", 0.0);
                    double sb = numField(b, "score", 0.0);
                    return Double.compare(sb, sa);
                });
        return sorted;
    }

    private String strField(Map<String, Object> map, String key, String def) {
        Object v = map.get(key);
        return v != null ? v.toString() : def;
    }

    private double numField(Map<String, Object> map, String key, double def) {
        Object v = map.get(key);
        if (v instanceof Number n) return n.doubleValue();
        if (v instanceof String s) {
            try {
                return Double.parseDouble(s);
            } catch (NumberFormatException ignored) {
                // 配置值非数字时回退默认值，属预期容错，不打日志避免刷屏。
            }
        }
        return def;
    }

    /**
     * 增强策略的产物。
     *
     * @param documents 策略保留的文档列表
     * @param context 由保留文档拼成的上下文文本
     */
    private record EnhancedResult(List<Map<String, Object>> documents, String context) {}

    /**
     * 声明上游文档列表及增强策略、上下文窗口、最大长度三项配置。
     *
     * @return 输入参数声明列表
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of(
                NodeInputParam.previous("documents", "array", "检索到的文档列表"),
                NodeInputParam.config("enhancementStrategy", "string", "增强策略"),
                NodeInputParam.config("contextWindowSize", "number", "上下文窗口大小"),
                NodeInputParam.config("maxLength", "number", "最大长度"));
    }
}
