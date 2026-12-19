package com.shiyu.ai.knowledge.implementation.application.port.document;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 文档解析器注册表：构造时按支持格式建索引，同步与后台两条摄入路径共用同一选择语义。
 *
 * <p>选择时先规范化别名（markdown→md、htm→html）再按格式匹配（忽略大小写）；
 * 未命中（语义文档类型或未知格式）时告警并回退纯文本解析器，
 * 避免摄入因格式不认识直接失败；无纯文本解析器注册时返回空。
 */
@Slf4j
@Component
public class DocumentParserRegistry {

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
     * 按文件格式或文档类型选择解析器：别名规范化后匹配，未命中回退纯文本解析器。
     *
     * @param format 文件格式或文档类型，可为空（为空时回退纯文本解析器）
     * @return 命中的解析器；未命中且无纯文本解析器注册时返回空
     */
    public Optional<DocumentParser> select(String format) {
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
