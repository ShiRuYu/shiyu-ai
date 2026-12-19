package com.shiyu.ai.knowledge.implementation.application.port.document;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 文档解析器注册表：构造时按支持格式建索引，统一两条摄入路径的解析器选择。
 *
 * <p>两条路径的历史语义不同，本注册表以兜底策略参数保留各自行为，不擅自统一：
 * 同步摄入路径（{@link FallbackPolicy#NONE}）按格式精确匹配、无兜底；
 * 后台摄取路径（{@link FallbackPolicy#NORMALIZE_AND_TEXT}）先规范化别名
 * （markdown→md、htm→html），未命中时告警并回退纯文本解析器。
 */
@Slf4j
@Component
public class DocumentParserRegistry {

    /**
     * 解析器选择的兜底策略，区分两条摄入路径的历史语义。
     */
    public enum FallbackPolicy {
        /** 精确匹配（忽略大小写），未命中返回空。 */
        NONE,
        /** 别名规范化后匹配，未命中告警并回退纯文本解析器。 */
        NORMALIZE_AND_TEXT
    }

    private final Map<String, DocumentParser> parsersByFormat;

    /**
     * 以全部文档解析器构建注册表，同格式多个解析器时保留先注册者。
     *
     * @param parsers 文档解析器集合，可为空
     */
    public DocumentParserRegistry(List<DocumentParser> parsers) {
        Map<String, DocumentParser> byFormat = new LinkedHashMap<>();
        if (parsers != null) {
            for (DocumentParser parser : parsers) {
                String format = normalize(parser.getSupportedFormat());
                if (format != null) {
                    byFormat.putIfAbsent(format, parser);
                }
            }
        }
        this.parsersByFormat = Map.copyOf(byFormat);
    }

    /**
     * 按文件格式或文档类型选择解析器。
     *
     * @param format 文件格式或文档类型，可为空
     * @param policy 兜底策略，决定是否规范化别名并回退纯文本解析器
     * @return 命中的解析器；精确策略未命中、或兜底策略下无纯文本解析器时返回空
     */
    public Optional<DocumentParser> select(String format, FallbackPolicy policy) {
        if (policy == FallbackPolicy.NONE) {
            return find(format);
        }
        String normalized =
                "markdown".equalsIgnoreCase(format)
                        ? "md"
                        : "htm".equalsIgnoreCase(format) ? "html" : format;
        Optional<DocumentParser> direct = find(normalized);
        if (direct.isPresent()) return direct;
        // 语义文档类型（如 REFERENCE/ARTICLE/TEXTBOOK/LECTURE 等）或未知类型：
        // 回退到纯文本解析，避免后台摄取任务直接失败
        log.warn("未找到文档类型 [{}] 的解析器，回退使用纯文本解析", format);
        return find("txt");
    }

    private Optional<DocumentParser> find(String format) {
        if (format == null) return Optional.empty();
        return Optional.ofNullable(parsersByFormat.get(normalize(format)));
    }

    private static String normalize(String format) {
        return format == null ? null : format.toLowerCase(Locale.ROOT);
    }
}
