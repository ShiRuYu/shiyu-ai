package com.shiyu.ai.knowledge.implementation.application.port.document;

import java.nio.charset.StandardCharsets;

/**
 * 文档解析端口：每种实现处理一种文件格式（txt/md/html/pdf/docx），把原始内容抽取为标题、正文与元数据
 * ，供摄取流程分块与建索引；按格式标识由注册表选型。
 */
public interface DocumentParser {

    /**
     * 返回本解析器处理的文件格式标识（如 txt、md、html、pdf、docx），供注册表按扩展名匹配。
     *
     * @return 小写格式标识
     */
    String getSupportedFormat();

    /**
     * 解析文本内容，抽取标题、正文与元数据；二进制格式的实现会把 content 视为已解码文本或忽略其编码
     * 细节。
     *
     * @param content 待解析的文档文本内容
     * @return 解析结果：标题、纯文本正文与元数据串
     */
    ParseResult parse(String content);

    /**
     * 按 UTF-8 把字节解码为文本后转交 {@link #parse(String)}；二进制格式应覆写本方法直接处理字节。
     *
     * @param content 文档原始字节
     * @return 解析结果：标题、纯文本正文与元数据串
     */
    default ParseResult parse(byte[] content) {
        return parse(new String(content, StandardCharsets.UTF_8));
    }

    /**
     * 解析结果：抽取的标题、纯文本正文与元数据串。
     */
    record ParseResult(String title, String text, String metadata) {}
}
