package com.shiyu.ai.education.implementation.web.controller;

import static org.springframework.http.HttpStatus.NOT_FOUND;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.file.service.FileStorageManager;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;

import lombok.RequiredArgsConstructor;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 教育资源文件内容接口（{@code /api/education/education-resources}），
 * 类级要求 {@code edu:resource:list} 权限。按文件名在登录租户专属的
 * 存储命名空间内定位文件并内联返回，避免跨租户读取。
 */
@RestController
@RequestMapping("/education-resources")
@RequiredArgsConstructor
@SaCheckPermission("edu:resource:list")
public class EducationResourceContentController {

    /** 文件存储管理器，按租户命名空间列举与打开已存文件。 */
    private final FileStorageManager storageManager;

    /**
     * 内联打开当前租户教育资源目录下的指定文件。文件名含空白、{@code ..}、
     * 斜杠或反斜杠时直接返回 404；租户目录下无此文件同样返回 404。
     * 响应带存储中的内容类型（无法解析时按二进制流）与 UTF-8 文件名。
     *
     * @param fileName 文件名（不含目录），取自路径
     * @return 文件内容流，内联展示
     * @throws IOException 打开存储对象失败时抛出
     */
    @GetMapping("/{fileName:.+}")
    public ResponseEntity<InputStreamResource> open(@PathVariable String fileName)
            throws IOException {
        if (fileName.isBlank()
                || fileName.contains("..")
                || fileName.contains("/")
                || fileName.contains("\\")) {
            throw new ResponseStatusException(NOT_FOUND);
        }
        long tenantId = ActorContextHttpAdapter.tenantId();
        String namespace = "tenant/" + tenantId + "/education-resources";
        StoredFile file =
                storageManager.list(namespace).stream()
                        .filter(candidate -> fileName.equals(candidate.name()))
                        .findFirst()
                        .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
        StorageObject object = storageManager.open(file.key());
        MediaType contentType = mediaType(object.contentType());
        ContentDisposition disposition =
                ContentDisposition.inline().filename(object.name(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .contentType(contentType)
                .contentLength(object.size())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(new InputStreamResource(object.inputStream()));
    }

    private MediaType mediaType(String contentType) {
        try {
            return MediaType.parseMediaType(
                    contentType == null ? MediaType.APPLICATION_OCTET_STREAM_VALUE : contentType);
        } catch (IllegalArgumentException ignored) {
            // 存储的 contentType 畸形时回退二进制流类型，属预期容错。
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }
}
