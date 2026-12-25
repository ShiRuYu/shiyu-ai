package com.shiyu.ai.common.storage.web;
import com.shiyu.ai.common.storage.file.service.FileStorageManager;

import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.NOT_FOUND;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * 文件管理接口（/api/iam/files）：按当前租户 namespace=tenant/{tenantId} 隔离列举/上传，下载/删除校验 key 以本租户前缀开头；各接口需对应 file:* 权限，下载一律 attachment 不内联渲染。
 */
@Slf4j
@Tag(name = "File", description = "文件管理")
// 不用 @RestController：那是组件扫描型注解，本类由 FileStorageConfiguration 以 @Bean 显式注册；
// @RequestMapping 使其仍被识别为 handler，@ResponseBody 保留原 @RestController 的响应体语义。
@ResponseBody
@RequestMapping("/api/iam/files")
@RequiredArgsConstructor
public class FileController {

    /**
     * 文件存储门面，执行列举/上传/打开/删除。
     */
    private final FileStorageManager storageManager;
    /**
     * 内容安全扫描器：主上传路径以前从不调用它，任意类型文件都能入库。
     * 现在上传前必须先过扫描（类型白名单、大小、PDF/Office 签名），
     * 不通过直接拒绝，不落盘。
     */
    private final ContentSecurityScanner securityScanner;

    /**
     * GET /config：返回当前后端类型与支持类型集合。需 file:list 权限。
     *
     * @return {currentType, supportedTypes}
     */
    @Operation(summary = "获取文件存储配置")
    @SaCheckPermission("file:list")
    @GetMapping("/config")
    public Result<Map<String, Object>> config() {
        return Result.success(
                Map.of(
                        "currentType",
                        storageManager.type(),
                        "supportedTypes",
                        FileStorageManager.SUPPORTED_TYPES));
    }

    /**
     * GET /：列举当前租户 namespace 下文件，url 为带鉴权的下载接口地址；IO 失败返回失败结果。需 file:list 权限。
     *
     * @return 文件视图列表
     */
    @Operation(summary = "获取文件列表")
    @SaCheckPermission("file:list")
    @GetMapping
    public Result<List<FileView>> list() {
        String namespace = tenantNamespace();
        try {
            return Result.success(
                    storageManager.list(namespace).stream().map(this::toView).toList());
        } catch (IOException ex) {
            log.error("读取文件列表失败: namespace={}", namespace, ex);
            return Result.fail("读取文件列表失败");
        }
    }

    /**
     * POST /upload：空文件直接失败；先流式过安全扫描（拒绝时返回扫描原因、不落盘），再流式存入当前租户 namespace，全程不把整文件读入内存。需 file:upload 权限。
     *
     * @param file 上传的 multipart 文件
     * @return 已存文件视图
     */
    @Operation(summary = "上传文件")
    @SaCheckPermission("file:upload")
    @PostMapping("/upload")
    public Result<FileView> upload(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return Result.fail("上传文件不能为空");
        }
        try {
            // 流式扫描（只读文件头，docx 流式扫 zip）后重新打开流落盘：
            // MultipartFile.getInputStream() 每次返回新流（磁盘暂存文件可重读），
            // 不再 getBytes() 把上限 200MB 的整文件读入内存。
            try (java.io.InputStream input = file.getInputStream()) {
                securityScanner.validate(
                        file.getOriginalFilename(), file.getContentType(), input, file.getSize());
            }
            StoredFile storedFile;
            try (java.io.InputStream input = file.getInputStream()) {
                storedFile =
                        storageManager.upload(
                                tenantNamespace(),
                                file.getOriginalFilename(),
                                file.getContentType(),
                                file.getSize(),
                                input);
            }
            log.info(
                    "文件上传成功: keyLength={}, size={}, contentType={}",
                    storedFile.key() == null ? 0 : storedFile.key().length(),
                    file.getSize(),
                    file.getContentType());
            return Result.success(toView(storedFile));
        } catch (com.shiyu.ai.common.foundation.exception.ServiceException ex) {
            // 扫描拒绝（类型不在白名单、超大、签名不对）：直接把原因返回调用方，
            // 不落盘、不走到存储层。
            log.warn(
                    "文件上传被安全扫描拒绝: namespace={}, fileName={}, size={},"
                            + " contentType={}, reason={}",
                    tenantNamespace(),
                    file.getOriginalFilename(),
                    file.getSize(),
                    file.getContentType(),
                    ex.getMessage());
            return Result.fail(ex.getMessage());
        } catch (IOException ex) {
            log.error(
                    "文件上传失败: namespace={}, fileName={}, size={}, contentType={}",
                    tenantNamespace(),
                    file.getOriginalFilename(),
                    file.getSize(),
                    file.getContentType(),
                    ex);
            return Result.fail("文件上传失败");
        }
    }

    /**
     * GET /download：校验 key 属当前租户（否则 403），不存在 404；以 attachment 流式返回并带类型与长度。需 file:download 权限。
     *
     * @param key 存储键
     * @return 文件流响应
     */
    @Operation(summary = "下载文件")
    @SaCheckPermission("file:download")
    @GetMapping("/download")
    public ResponseEntity<InputStreamResource> download(@RequestParam String key)
            throws IOException {
        verifyTenantKey(key);
        StorageObject object;
        try {
            object = storageManager.open(key);
        } catch (FileNotFoundException ex) {
            throw new ResponseStatusException(NOT_FOUND, "文件不存在", ex);
        }
        try {
            ContentDisposition disposition =
                    ContentDisposition.attachment()
                            .filename(
                                    object.name() == null || object.name().isBlank()
                                            ? "download"
                                            : object.name(),
                                    StandardCharsets.UTF_8)
                            .build();
            ResponseEntity.BodyBuilder response =
                    ResponseEntity.ok()
                            .contentType(parseContentType(object.contentType()))
                            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString());
            // size 未知（-1，部分 S3 兼容实现不返回长度）时不设 Content-Length，走分块传输
            if (object.size() >= 0) {
                response.contentLength(object.size());
            }
            return response.body(new InputStreamResource(object.inputStream()));
        } catch (RuntimeException failure) {
            // 组装响应失败（非法文件名/类型等）必须关掉已打开的流，否则连接/句柄泄漏；
            // 成功路径由 Spring 的 Resource 消息转换器写完后关闭。
            try {
                object.inputStream().close();
            } catch (IOException ignored) {
            }
            throw failure;
        }
    }

    private MediaType parseContentType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
        try {
            return MediaType.parseMediaType(contentType);
        } catch (org.springframework.http.InvalidMediaTypeException invalid) {
            // 存储里记录了非法类型不能让下载 500 并泄漏流，退化为二进制附件
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }

    /**
     * DELETE /：校验 key 属当前租户（否则 403）后删除；IO 失败返回失败结果。需 file:delete 权限。
     *
     * @param key 存储键
     * @return 成功为 true
     */
    @Operation(summary = "删除文件")
    @SaCheckPermission("file:delete")
    @DeleteMapping
    public Result<Boolean> delete(@RequestParam String key) {
        try {
            verifyTenantKey(key);
            storageManager.delete(key);
            return Result.success(true);
        } catch (IOException ex) {
            log.error("删除文件失败: namespace={}, key={}", tenantNamespace(), key, ex);
            return Result.fail("文件删除失败");
        }
    }

    private String tenantNamespace() {
        long tenantId = ActorContextHttpAdapter.tenantId();
        return "tenant/" + tenantId;
    }

    private void verifyTenantKey(String key) {
        String prefix = tenantNamespace() + "/";
        // 先规范化再校验前缀：tenant/1/../2/... 前缀合法但规范化后落入其他租户。
        String normalized =
                key == null
                        ? null
                        : java.nio.file.Path.of(key.replace('\\', '/'))
                                .normalize()
                                .toString()
                                .replace('\\', '/');
        if (normalized == null
                || normalized.startsWith("/")
                || normalized.contains("..")
                || !normalized.startsWith(prefix)) {
            throw new ResponseStatusException(FORBIDDEN, "无权访问该文件");
        }
    }

    private FileView toView(StoredFile file) {
        // 一律走带权限校验的 /download 接口返回文件，不直接暴露 S3 公开直链：
        // 公开直链是永久有效的未鉴权 URL，浏览器还会按 Content-Type 内联渲染
        // （上传过 HTML 时即存储型 XSS）。下载接口强制 attachment，不内联。
        String url =
                "/api/iam/files/download?key="
                        + URLEncoder.encode(file.key(), StandardCharsets.UTF_8);
        return new FileView(
                file.key(),
                file.name(),
                file.size(),
                file.contentType(),
                file.lastModified(),
                url,
                file.storageType());
    }

    /**
     * 文件视图：url 为鉴权下载地址（非后端直链），storageType 为实际后端。
     */
    public record FileView(
            String key,
            String name,
            long size,
            String contentType,
            java.time.Instant lastModified,
            String url,
            String storageType) {}
}
