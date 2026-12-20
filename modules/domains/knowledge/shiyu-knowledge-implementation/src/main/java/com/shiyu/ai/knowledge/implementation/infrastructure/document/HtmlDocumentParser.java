package com.shiyu.ai.knowledge.implementation.infrastructure.document;

import com.shiyu.ai.knowledge.implementation.application.port.document.DocumentParser;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.stereotype.Component;

/**
 * HTML 文档解析器（格式标识 {@code html}）：用 Jsoup 解析标记，取 {@code <title>} 为标题、
 * 正文纯文本（去标签）为内容，不产出元数据。
 */
@Component
public class HtmlDocumentParser implements DocumentParser {
    /**
     * 返回本解析器注册的格式标识。
     *
     * @return 固定为 {@code "html"}
     */
    @Override
    public String getSupportedFormat() {
        return "html";
    }

    /**
     * 用 Jsoup 解析 HTML：标题取文档 {@code <title>}，正文取去标签后的纯文本，元数据为空串；
     * {@code content} 为 {@code null} 时按空串解析，得到空标题与空正文。
     *
     * @param content HTML 原始文本，可为 {@code null}
     * @return 标题、正文纯文本与空元数据组成的解析结果
     */
    @Override
    public ParseResult parse(String content) {
        Document document = Jsoup.parse(content == null ? "" : content);
        return new ParseResult(document.title(), document.text(), "");
    }
}
