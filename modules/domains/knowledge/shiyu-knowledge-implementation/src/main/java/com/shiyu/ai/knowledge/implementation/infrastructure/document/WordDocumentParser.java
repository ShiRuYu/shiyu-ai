package com.shiyu.ai.knowledge.implementation.infrastructure.document;

import com.shiyu.ai.knowledge.implementation.application.port.document.DocumentParser;

import lombok.extern.slf4j.Slf4j;

import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;

/**
 * Word 文档解析器（格式标识 {@code docx}，仅 OOXML）：用 POI XWPF 抽取段落与表格文本，
 * 标题优先取核心属性 Title，否则取首个非空行（截断至 100 字），元数据记录段落数与表格数。
 */
@Slf4j
@Component
public class WordDocumentParser implements DocumentParser {

    /**
     * 返回本解析器注册的格式标识。
     *
     * @return 固定为 {@code "docx"}
     */
    @Override
    public String getSupportedFormat() {
        return "docx";
    }

    /**
     * 解析以字符串承载的 .docx 内容：不以 ZIP 魔数 {@code PK} 开头时视为纯文本原样返回
     * （测试场景）；以 {@code PK} 开头时按 UTF-8 转字节后交 {@link #parse(byte[])} 用 POI 抽取。
     * 编码转换失败时原样返回输入；空输入返回三段皆空的结果。
     *
     * @param content .docx 内容字符串，可为 {@code null} 或空白
     * @return 标题、抽取正文与段落/表格数元数据组成的解析结果
     */
    @Override
    public ParseResult parse(String content) {
        if (content == null || content.isBlank()) {
            return new ParseResult("", "", "");
        }

        // 非真实 .docx 时，作为纯文本返回（测试场景）
        if (!content.startsWith("PK")) {
            return new ParseResult("", content, "");
        }

        byte[] docxBytes;
        try {
            docxBytes = content.getBytes("UTF-8");
        } catch (Exception e) {
            log.warn("DOCX 内容编码转换失败", e);
            return new ParseResult("", content, "");
        }

        return parse(docxBytes);
    }

    /** 解析 .docx 字节数组 */
    public ParseResult parse(byte[] docxBytes) {
        if (docxBytes == null || docxBytes.length == 0) {
            return new ParseResult("", "", "");
        }

        try (ByteArrayInputStream bais = new ByteArrayInputStream(docxBytes);
                XWPFDocument document = new XWPFDocument(bais);
                XWPFWordExtractor extractor = new XWPFWordExtractor(document)) {

            String text = extractor.getText();

            // 从文档属性提取标题
            String title = "";
            if (document.getProperties() != null
                    && document.getProperties().getCoreProperties() != null) {
                String coreTitle = document.getProperties().getCoreProperties().getTitle();
                if (coreTitle != null && !coreTitle.isBlank()) {
                    title = coreTitle;
                }
            }

            // 如果文档属性没有标题，取第一段非空行
            if (title.isBlank()) {
                for (String line : text.split("\n")) {
                    String trimmed = line.trim();
                    if (!trimmed.isBlank()) {
                        title = trimmed.length() > 100 ? trimmed.substring(0, 100) : trimmed;
                        break;
                    }
                }
            }

            int paragraphCount = document.getParagraphs().size();
            int tableCount = document.getTables().size();
            String metadata = String.format("paragraphs=%d, tables=%d", paragraphCount, tableCount);

            log.debug(
                    "Word 解析完成: paragraphs={}, tables={}, textLength={}",
                    paragraphCount,
                    tableCount,
                    text.length());
            return new ParseResult(title, text, metadata);

        } catch (IOException | RuntimeException e) {
            log.error("Word 文档解析失败: byteLength={}", docxBytes.length, e);
            return new ParseResult(
                    "", "", "error: 文档解析失败 [" + e.getClass().getSimpleName()
                            + ": " + e.getMessage() + "]");
        }
    }
}
