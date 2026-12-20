package com.shiyu.ai.knowledge.implementation.infrastructure.document;

import com.shiyu.ai.knowledge.implementation.application.port.document.DocumentParser;

import org.springframework.stereotype.Component;

/**
 * 纯文本解析器（格式标识 {@code txt}）：正文原样保留，标题取首个非空行（截断至 100 字），
 * 不产出元数据。
 */
@Component
public class TextDocumentParser implements DocumentParser {
    /**
     * 返回本解析器注册的格式标识。
     *
     * @return 固定为 {@code "txt"}
     */
    @Override
    public String getSupportedFormat() {
        return "txt";
    }

    /**
     * 原样保留纯文本为正文，标题取首个非空行并截断至 100 字，元数据为空串；
     * {@code content} 为 {@code null} 时标题与正文均为空串。
     *
     * @param content 纯文本内容，可为 {@code null}
     * @return 标题、正文与空元数据组成的解析结果
     */
    @Override
    public ParseResult parse(String content) {
        String text = content == null ? "" : content;
        String title =
                text.lines()
                        .map(String::trim)
                        .filter(line -> !line.isEmpty())
                        .findFirst()
                        .map(line -> line.length() > 100 ? line.substring(0, 100) : line)
                        .orElse("");
        return new ParseResult(title, text, "");
    }
}
