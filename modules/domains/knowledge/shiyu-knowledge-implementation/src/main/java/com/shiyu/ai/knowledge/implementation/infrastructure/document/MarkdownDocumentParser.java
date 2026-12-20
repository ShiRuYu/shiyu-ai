package com.shiyu.ai.knowledge.implementation.infrastructure.document;

import com.shiyu.ai.knowledge.implementation.application.port.document.DocumentParser;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

/**
 * Markdown 文档解析器（格式标识 {@code md}）：不渲染标记，只提取首个一级标题与
 * front matter，正文保留 Markdown 原文供后续分块。
 */
@Slf4j
@Component
public class MarkdownDocumentParser implements DocumentParser {

    /**
     * 返回本解析器注册的格式标识。
     *
     * @return 固定为 {@code "md"}
     */
    @Override
    public String getSupportedFormat() {
        return "md";
    }

    /**
     * 提取 Markdown 标题与元数据：标题为首个 {@code # } 一级标题行（无则为空串）；
     * 文本以 {@code ---} 开头时，两道 {@code ---} 之间的 YAML front matter 作为元数据，
     * 其后内容为正文，否则全文为正文。空输入返回三段皆空的结果。
     *
     * @param content Markdown 原始文本，可为 {@code null} 或空白
     * @return 标题、正文（已剥离 front matter）与元数据组成的解析结果
     */
    @Override
    public ParseResult parse(String content) {
        if (content == null || content.isBlank()) {
            return new ParseResult("", "", "");
        }

        String title = "";
        String body = content;
        String metadata = "";

        // 提取第一个 # 标题作为文档标题
        for (String line : content.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("# ") || trimmed.startsWith("#\t")) {
                title = trimmed.replaceFirst("^#\\s+", "").trim();
                break;
            }
        }

        // 提取 front matter（--- 之间的 YAML）
        if (content.startsWith("---")) {
            int end = content.indexOf("---", 3);
            if (end > 0) {
                metadata = content.substring(3, end).trim();
                body = content.substring(end + 3).trim();
            }
        }

        return new ParseResult(title, body, metadata);
    }
}
