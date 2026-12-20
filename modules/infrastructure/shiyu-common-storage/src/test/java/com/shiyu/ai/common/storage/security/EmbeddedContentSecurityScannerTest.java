package com.shiyu.ai.common.storage.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shiyu.ai.common.foundation.exception.ServiceException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.unit.DataSize;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 验证声明 contentType 与扩展名推断类型的一致性校验，以及空声明/octet-stream/charset 等合法上传不被误杀。
 */
class EmbeddedContentSecurityScannerTest {

    private EmbeddedContentSecurityScanner scanner;

    @BeforeEach
    void setUp() {
        scanner = new EmbeddedContentSecurityScanner();
        ReflectionTestUtils.setField(scanner, "maxFileSize", DataSize.ofMegabytes(200));
    }

    @Test
    void rejectsDeclaredTypeMismatchingExtension() {
        byte[] text = "hello".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> scanner.validate("notes.txt", "text/html", text))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("声明的文件类型与扩展名不一致");
        assertThatThrownBy(() -> scanner.validate("notes.txt", "application/pdf", text))
                .isInstanceOf(ServiceException.class);
        assertThatThrownBy(
                        () ->
                                scanner.validate(
                                        "doc.pdf",
                                        "image/png",
                                        "%PDF-1.7".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("声明的文件类型与扩展名不一致");
        assertThatThrownBy(() -> scanner.validate("a.png", "text/html", pngBytes()))
                .isInstanceOf(ServiceException.class);
    }

    @Test
    void acceptsMatchingAndUndeclaredTypes() throws Exception {
        byte[] text = "hello".getBytes(StandardCharsets.UTF_8);
        scanner.validate("notes.txt", "text/plain", text);
        scanner.validate("notes.txt", "text/plain; charset=UTF-8", text);
        scanner.validate("notes.txt", null, text);
        scanner.validate("notes.txt", "", text);
        scanner.validate("notes.txt", "application/octet-stream", text);
        scanner.validate("readme.md", "text/markdown", text);
        // 浏览器对 .md 常声明 text/plain 或 octet-stream，不能误杀。
        scanner.validate("readme.md", "text/plain; charset=UTF-8", text);
        scanner.validate("readme.md", "application/octet-stream", text);
        byte[] pdf = "%PDF-1.7".getBytes(StandardCharsets.UTF_8);
        scanner.validate("doc.pdf", "application/pdf", pdf);
        scanner.validate("doc.pdf", "application/octet-stream", pdf);
        scanner.validate(
                "doc.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                docxBytes());
        scanner.validate("doc.docx", "application/zip", docxBytes());
        scanner.validate("doc.docx", "application/octet-stream", docxBytes());
        scanner.validate("a.png", "IMAGE/PNG", pngBytes());
        scanner.validate(
                "a.jpg", "image/jpeg", new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x00});
        scanner.validate("a.gif", "image/gif", "GIF89a".getBytes(StandardCharsets.UTF_8));
        scanner.validate(
                "a.webp",
                "image/webp",
                new byte[] {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'});
    }

    @Test
    void rejectsContentNotMatchingExtensionSignature() {
        byte[] html = "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> scanner.validate("a.png", "image/png", html))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("图片文件签名不正确");
        assertThatThrownBy(() -> scanner.validate("doc.docx", "application/octet-stream", html))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("压缩文档结构无效");
    }

    private byte[] pngBytes() {
        return new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00};
    }

    private byte[] docxBytes() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(output)) {
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write("<w:document/>".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return output.toByteArray();
    }
}
