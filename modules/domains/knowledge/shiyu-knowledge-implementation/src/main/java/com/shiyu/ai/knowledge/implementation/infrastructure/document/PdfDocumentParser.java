package com.shiyu.ai.knowledge.implementation.infrastructure.document;

import com.shiyu.ai.knowledge.implementation.application.port.document.DocumentParser;

import lombok.extern.slf4j.Slf4j;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * PDF 文档解析器（格式标识 {@code pdf}）：用 PDFBox 按版面位置顺序抽取文本，
 * 标题优先取文档信息中的 Title，否则取首个非空行（截断至 100 字），元数据记录页数。
 */
@Slf4j
@Component
public class PdfDocumentParser implements DocumentParser {

    /**
     * 返回本解析器注册的格式标识。
     *
     * @return 固定为 {@code "pdf"}
     */
    @Override
    public String getSupportedFormat() {
        return "pdf";
    }

    /**
     * 解析以字符串承载的 PDF 内容：不以 {@code %PDF} 开头时不做抽取，原样作为正文返回；
     * 以 {@code %PDF} 开头时按 UTF-8 转字节后交 PDFBox 抽取（按位置排序），标题取文档信息
     * Title 或首个非空行（截断至 100 字），元数据为 {@code pages=<页数>}。编码转换失败时
     * 原样返回输入；PDFBox 解析失败时返回空正文且元数据为 {@code error: 文档解析失败 [异常类型: 消息]}。
     *
     * @param content PDF 内容字符串，可为 {@code null} 或空白（此时三段皆空）
     * @return 标题、抽取正文与页数元数据组成的解析结果
     */
    @Override
    public ParseResult parse(String content) {
        if (content == null || content.isBlank()) {
            return new ParseResult("", "", "");
        }

        if (!content.startsWith("%PDF")) {
            return new ParseResult("", content, "");
        }

        byte[] pdfBytes;
        try {
            pdfBytes = content.getBytes("UTF-8");
        } catch (Exception e) {
            log.warn("PDF 内容编码转换失败", e);
            return new ParseResult("", content, "");
        }

        try (PDDocument document = Loader.loadPDF(pdfBytes)) {

            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String text = stripper.getText(document);

            // 尝试从文档信息中提取标题
            String title = "";
            if (document.getDocumentInformation() != null) {
                String docTitle = document.getDocumentInformation().getTitle();
                if (docTitle != null && !docTitle.isBlank()) {
                    title = docTitle;
                }
            }

            // 如果文档信息没有标题，取第一段非空行
            if (title.isBlank()) {
                for (String line : text.split("\n")) {
                    String trimmed = line.trim();
                    if (!trimmed.isBlank()) {
                        title = trimmed.length() > 100 ? trimmed.substring(0, 100) : trimmed;
                        break;
                    }
                }
            }

            int pageCount = document.getNumberOfPages();
            String metadata = String.format("pages=%d", pageCount);

            log.debug("PDF 解析完成: pages={}, textLength={}", pageCount, text.length());
            return new ParseResult(title, text, metadata);

        } catch (IOException | RuntimeException e) {
            log.error("PDF 解析失败: contentLength={}", content.length(), e);
            return new ParseResult(
                    "", "", "error: 文档解析失败 [" + e.getClass().getSimpleName()
                            + ": " + e.getMessage() + "]");
        }
    }

    /** 解析 PDF 字节数组 */
    public ParseResult parse(byte[] pdfBytes) {
        if (pdfBytes == null || pdfBytes.length == 0) {
            return new ParseResult("", "", "");
        }

        try (PDDocument document = Loader.loadPDF(pdfBytes)) {

            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String text = stripper.getText(document);

            String title = "";
            if (document.getDocumentInformation() != null) {
                String docTitle = document.getDocumentInformation().getTitle();
                if (docTitle != null && !docTitle.isBlank()) {
                    title = docTitle;
                }
            }

            int pageCount = document.getNumberOfPages();
            String metadata = String.format("pages=%d", pageCount);

            return new ParseResult(title, text, metadata);

        } catch (IOException | RuntimeException e) {
            log.error("PDF 解析失败: byteLength={}", pdfBytes.length, e);
            return new ParseResult(
                    "", "", "error: 文档解析失败 [" + e.getClass().getSimpleName()
                            + ": " + e.getMessage() + "]");
        }
    }
}
