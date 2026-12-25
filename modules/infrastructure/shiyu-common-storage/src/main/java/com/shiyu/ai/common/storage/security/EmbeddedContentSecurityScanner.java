package com.shiyu.ai.common.storage.security;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 内嵌上传内容扫描：扩展名白名单（pdf/docx/md/txt/常见图片，危险扩展名显式拒绝）、大小上限、声明 contentType 与扩展名推断类型一致性、PDF/图片魔数、docx（zip）条目数与膨胀比检查；不通过抛 ServiceException。
 */
@Component
public class EmbeddedContentSecurityScanner implements ContentSecurityScanner {

    private static final Set<String> DANGEROUS =
            Set.of("exe", "dll", "com", "bat", "cmd", "ps1", "sh", "jar", "msi", "js");
    // 白名单不含 html/htm：浏览器会内联渲染 HTML，上传的 HTML 经公开直链
    // 或被嵌进页面即存储型 XSS；知识库等场景请用 md/txt/pdf。
    private static final Set<String> ALLOWED =
            Set.of(
                    "pdf",
                    "docx",
                    "md",
                    "markdown",
                    "txt",
                    "png",
                    "jpg",
                    "jpeg",
                    "gif",
                    "webp");
    // 扩展名推断类型 -> 可接受的声明类型（含常见别名）。声明为空、application/octet-stream
    // 或 */* 视为客户端未声明具体类型，放行并以扩展名与魔数检查为准，避免误杀
    // 浏览器/操作系统对 md、docx 等类型识别不全的合法上传。
    private static final Map<String, Set<String>> DECLARED_TYPES =
            Map.ofEntries(
                    Map.entry("pdf", Set.of("application/pdf", "application/x-pdf")),
                    Map.entry(
                            "docx",
                            Set.of(
                                    "application/vnd.openxmlformats-officedocument"
                                            + ".wordprocessingml.document",
                                    "application/zip")),
                    Map.entry(
                            "md",
                            Set.of("text/markdown", "text/x-markdown", "text/plain")),
                    Map.entry(
                            "markdown",
                            Set.of("text/markdown", "text/x-markdown", "text/plain")),
                    Map.entry("txt", Set.of("text/plain")),
                    Map.entry("png", Set.of("image/png", "image/x-png")),
                    Map.entry("jpg", Set.of("image/jpeg", "image/jpg", "image/pjpeg")),
                    Map.entry("jpeg", Set.of("image/jpeg", "image/jpg", "image/pjpeg")),
                    Map.entry("gif", Set.of("image/gif")),
                    Map.entry("webp", Set.of("image/webp")));
    private static final Set<String> UNDECLARED =
            Set.of("application/octet-stream", "binary/octet-stream", "*/*");
    /** 魔数检查需读的文件头长度：webp 的 RIFF....WEBP 最长，为 12 字节。 */
    private static final int HEAD_BYTES = 12;

    /**
     * 单文件大小上限，配置 shiyu.storage.security.max-file-size，默认 200MB；也作 docx 膨胀上限的下限。
     */
    @Value("${shiyu.storage.security.max-file-size:200MB}")
    private DataSize maxFileSize;

    /**
     * 校验上传内容：扩展名须在白名单且不在危险名单、非空且不超过上限；声明 contentType
     * （忽略 charset 等参数）须与扩展名推断类型相符，空声明/octet-stream 放行；
     * pdf 与图片查魔数，docx 查 zip 条目数（1~10000）与解压膨胀（≤max(上限, 原始大小×100)）。
     *
     * @param fileName 原始文件名，取扩展名判定
     * @param contentType 客户端声明的 MIME 类型，可带 charset 参数，可为空
     *
     * @param content 文件全部字节
     */
    @Override
    public void validate(String fileName, String contentType, byte[] content) {
        try {
            validate(
                    fileName,
                    contentType,
                    content == null ? null : new ByteArrayInputStream(content),
                    content == null ? 0 : content.length);
        } catch (IOException impossible) {
            // ByteArrayInputStream 不抛 IOException
            throw new ServiceException("文件读取失败", impossible);
        }
    }

    /**
     * 流式校验：只读文件头 12 字节查魔数（webp 最长），docx 另流式扫 zip 条目与膨胀；
     * 不把整文件读入内存。size 为调用方声明的实际字节数，大小上限与膨胀比以此为准。
     *
     * @param fileName 原始文件名，取扩展名判定
     * @param contentType 客户端声明的 MIME 类型，可带 charset 参数，可为空
     * @param input 内容流，调用方负责关闭；非 docx 只消费文件头
     * @param size 内容实际字节数
     * @throws IOException 读取文件头失败
     */
    @Override
    public void validate(String fileName, String contentType, InputStream input, long size)
            throws IOException {
        String extension = extension(fileName);
        if (DANGEROUS.contains(extension) || !ALLOWED.contains(extension)) {
            throw new ServiceException("不支持或存在风险的文件类型: " + extension);
        }
        if (input == null || size <= 0 || size > maxFileSize.toBytes()) {
            throw new ServiceException("文件为空或超过大小限制");
        }
        validateDeclaredType(extension, contentType);
        BufferedInputStream buffered =
                input instanceof BufferedInputStream already
                        ? already
                        : new BufferedInputStream(input);
        buffered.mark(HEAD_BYTES);
        byte[] head = buffered.readNBytes(HEAD_BYTES);
        if ("pdf".equals(extension) && !startsWith(head, "%PDF-".getBytes())) {
            throw new ServiceException("PDF 文件签名不正确");
        }
        if ("docx".equals(extension)) {
            buffered.reset();
            validateZip(buffered, size);
        }
        validateImageSignature(extension, head);
    }

    private void validateDeclaredType(String extension, String contentType) {
        String declared = normalize(contentType);
        if (declared.isEmpty() || UNDECLARED.contains(declared)) {
            return;
        }
        if (!DECLARED_TYPES.getOrDefault(extension, Set.of()).contains(declared)) {
            String shown = declared.length() > 100 ? declared.substring(0, 100) : declared;
            throw new ServiceException("声明的文件类型与扩展名不一致: " + shown + " / ." + extension);
        }
    }

    private String normalize(String contentType) {
        if (contentType == null) {
            return "";
        }
        int parameters = contentType.indexOf(';');
        String base = parameters < 0 ? contentType : contentType.substring(0, parameters);
        return base.trim().toLowerCase(Locale.ROOT);
    }

    private void validateImageSignature(String extension, byte[] content) {
        boolean matches =
                switch (extension) {
                    case "png" ->
                            startsWith(
                                    content,
                                    new byte[] {
                                        (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
                                    });
                    case "jpg", "jpeg" ->
                            startsWith(content, new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});
                    case "gif" ->
                            startsWith(content, "GIF87a".getBytes())
                                    || startsWith(content, "GIF89a".getBytes());
                    case "webp" ->
                            content.length >= 12
                                    && startsWith(content, "RIFF".getBytes())
                                    && content[8] == 'W'
                                    && content[9] == 'E'
                                    && content[10] == 'B'
                                    && content[11] == 'P';
                    default -> true;
                };
        if (!matches) {
            throw new ServiceException("图片文件签名不正确");
        }
    }

    private void validateZip(InputStream content, long contentLength) {
        long expanded = 0;
        int entries = 0;
        try (ZipInputStream input = new ZipInputStream(content)) {
            ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = input.getNextEntry()) != null) {
                if (++entries > 10_000) {
                    throw new ServiceException("压缩文档包含过多条目");
                }
                int read;
                while ((read = input.read(buffer)) >= 0) {
                    expanded += read;
                    if (expanded > Math.max(maxFileSize.toBytes(), contentLength * 100L)) {
                        throw new ServiceException("压缩文档膨胀比例异常");
                    }
                }
            }
            if (entries == 0) {
                // 非 zip 字节 ZipInputStream 只会得到零条目，不能当作合法 docx 放行。
                throw new ServiceException("压缩文档结构无效");
            }
        } catch (IOException exception) {
            throw new ServiceException("压缩文档结构无效", exception);
        }
    }

    private boolean startsWith(byte[] content, byte[] signature) {
        if (content.length < signature.length) return false;
        for (int i = 0; i < signature.length; i++) {
            if (content[i] != signature[i]) return false;
        }
        return true;
    }

    private String extension(String name) {
        int index = name == null ? -1 : name.lastIndexOf('.');
        return index < 0 ? "" : name.substring(index + 1).toLowerCase(Locale.ROOT);
    }
}
