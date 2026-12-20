package com.shiyu.ai.knowledge.implementation.web.controller;

import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentService.DocumentView;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentIngestionService.UploadResult;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentService.VersionView;
import com.shiyu.ai.knowledge.implementation.web.api.KnowledgeApiVersion;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.file.service.ResumableUploadService;
import com.shiyu.ai.common.storage.file.port.ResumableUploadHandler;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentService;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentIngestionService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeDocumentUploadService;

import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 知识文档端点：空间内文档分页、直传/URL 导入/分片上传、生命周期流转（提交、审核、发布、归档、回滚）、删除与原件预览。
 * 读操作要求 knowledge:document:list，上传与提交要求 knowledge:document:upload，审核/发布/归档/回滚要求 knowledge:edit，
 * 删除要求 knowledge:document:delete；服务层另按空间角色 VIEWER/EDITOR/REVIEWER 校验。
 */
@RestController
@RequestMapping("/api/knowledge")
@RequiredArgsConstructor
@Tag(name = "知识文档")
public class KnowledgeDocumentController {

    /**
     * 文档查询与生命周期流转服务。
     */
    private final EnterpriseDocumentService documentService;
    /**
     * 文件直传与 URL 导入的登记、摄取触发服务。
     */
    private final KnowledgeDocumentUploadService uploadService;
    /**
     * 原件预览时按 objectKey 打开存储对象。
     */
    private final ObjectStorage objectStorage;
    /**
     * 断点续传会话的创建、分片写入、完成与取消服务。
     */
    private final ResumableUploadService resumableUploadService;

    /**
     * 按空间分页列出文档，可按关键词、生命周期状态与解析状态过滤；需该空间 VIEWER，pageSize 上限 100。
     *
     * @param spaceId 知识空间 ID
     * @param pageNum 页码，从 1 开始，缺省 1
     * @param pageSize 每页条数，缺省 20，上限截断为 100
     * @param keyword 标题等关键词，为空时不过滤
     * @param lifecycleStatus 生命周期状态编码（如 DRAFT/PUBLISHED），为空时不过滤
     * @param parseStatus 解析状态编码，为空时不过滤
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 文档视图分页
     */
    @SaCheckPermission("knowledge:document:list")
    @GetMapping("/spaces/{spaceId}/documents")
    public Result<PageData<EnterpriseDocumentService.DocumentView>> page(
            @PathVariable Long spaceId,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String lifecycleStatus,
            @RequestParam(required = false) String parseStatus,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(
                documentService.page(
                        currentActor(),
                        spaceId,
                        pageNum,
                        Math.min(pageSize, 100),
                        keyword,
                        lifecycleStatus,
                        parseStatus));
   }

    /**
     * 直传单个文件到指定空间：登记为知识文档并触发摄取；空文件直接拒绝，无原始文件名时按 document.txt 登记。
     *
     * @param spaceId 目标知识空间 ID
     * @param file 上传的文件内容，不得为空
     * @param title 文档标题，为空时由服务层按文件名确定
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 登记结果，含文档视图、版本与摄取任务标识；内容重复时 duplicate 为真
     */
   @PostMapping(
           value = "/spaces/{spaceId}/documents",
           consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
   @SaCheckPermission("knowledge:document:upload")
   public Result<EnterpriseDocumentIngestionService.UploadResult> upload(
            @PathVariable Long spaceId,
            @RequestPart("file") MultipartFile file,
            @RequestParam(required = false) String title,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        if (file == null || file.isEmpty()) {
            throw new ServiceException("上传文件不能为空");
        }
        try {
            String originalName =
                    file.getOriginalFilename() == null
                            ? "document.txt"
                            : file.getOriginalFilename();
            return Result.success(
                    uploadService.upload(
                            currentActor(),
                            spaceId,
                            title,
                            originalName,
                            file.getContentType(),
                            file.getBytes()));
        } catch (IOException exception) {
            throw new ServiceException("读取上传文件失败: spaceId=" + spaceId, exception);
        }
    }

    /**
     * 从外部 URL 导入文档到指定空间：服务端抓取 URL 内容后按文件上传流程登记并触发摄取。
     *
     * @param spaceId 目标知识空间标识。
     * @param request 导入请求，url 为必填的 http/https 地址，title 为可选文档标题。
     * @param version 知识 API 版本请求头，须为当前版本。
     * @return 登记结果，含文档视图、版本与摄取任务标识；内容重复时 duplicate 为真。
     */
    @PostMapping("/spaces/{spaceId}/documents/import-url")
    @SaCheckPermission("knowledge:document:upload")
    public Result<EnterpriseDocumentIngestionService.UploadResult> importUrl(
            @PathVariable Long spaceId,
            @RequestBody @Valid ImportUrlRequest request,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(
                uploadService.importUrl(currentActor(), spaceId, request.title(), request.url()));
    }

    /**
     * 为指定空间开启断点续传会话，后续按会话逐片上传、最后 complete 登记为文档。
     *
     * @param spaceId 目标知识空间 ID
     * @param request 文件名、内容类型、总大小、校验和与可选标题
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 上传会话，含 sessionId、总分片数、已收分片与分片大小
     */
    @PostMapping("/spaces/{spaceId}/documents/upload-sessions")
    @SaCheckPermission("knowledge:document:upload")
    public Result<ResumableUploadService.UploadSession> beginUpload(
            @PathVariable Long spaceId,
            @RequestBody @Valid ResumableUploadService.BeginRequest request,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(resumableUploadService.begin(currentUploadActor(), spaceId, request));
    }

    /**
     * 查询断点续传会话进度，供客户端断线后只补传未收分片。
     *
     * @param sessionId 创建会话时返回的会话标识
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 上传会话，含已收分片列表与总分片数
     */
    @GetMapping("/documents/upload-sessions/{sessionId}")
    @SaCheckPermission("knowledge:document:upload")
    public Result<ResumableUploadService.UploadSession> uploadStatus(
            @PathVariable String sessionId,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(resumableUploadService.status(currentUploadActor(), sessionId));
   }

   /**
    * 向断点续传会话写入一片内容；读取分片字节失败时抛 ServiceException。
    *
    * @param sessionId 上传会话标识
    * @param index 分片序号
    * @param totalChunks 客户端声明的总分片数
    * @param chunk 本片文件内容
    * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
    * @return 写入后的上传会话，含已收分片列表
    */
    @PostMapping(
            value = "/documents/upload-sessions/{sessionId}/chunks/{index}",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
   @SaCheckPermission("knowledge:document:upload")
   public Result<ResumableUploadService.UploadSession> uploadChunk(
            @PathVariable String sessionId,
            @PathVariable int index,
            @RequestParam int totalChunks,
            @RequestPart("file") MultipartFile chunk,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        try {
            return Result.success(
                    resumableUploadService.writeChunk(
                            currentUploadActor(), sessionId, index, totalChunks, chunk.getBytes()));
        } catch (IOException exception) {
            throw new ServiceException(
                    "读取上传分片失败: sessionId=" + sessionId + ", index=" + index, exception);
        }
    }

    /**
     * 完成分片上传会话：合并已上传分片并登记为知识文档，触发后续摄取。
     *
     * @param sessionId 上传会话标识，由创建上传会话端点返回。
     * @param version 知识 API 版本请求头，须为当前版本。
     * @return 登记结果，含文档视图、版本与摄取任务标识；内容重复时 duplicate 为真，
     *         会话未完成文档注册时抛 ServiceException。
     */
    @PostMapping("/documents/upload-sessions/{sessionId}/complete")
    @SaCheckPermission("knowledge:document:upload")
    public Result<EnterpriseDocumentIngestionService.UploadResult> completeUpload(
            @PathVariable String sessionId,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        ResumableUploadHandler.RegistrationResult registration =
                resumableUploadService.complete(currentUploadActor(), sessionId);
        if (!(registration.value() instanceof EnterpriseDocumentIngestionService.UploadResult result)) {
            throw new ServiceException("上传结果未完成知识文档注册");
        }
        return Result.success(result);
    }

    /**
     * 取消断点续传会话并丢弃已收分片，不登记文档。
     *
     * @param sessionId 上传会话标识
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 空结果，成功即表示操作完成
     */
    @DeleteMapping("/documents/upload-sessions/{sessionId}")
    @SaCheckPermission("knowledge:document:upload")
    public Result<Void> cancelUpload(
            @PathVariable String sessionId,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        resumableUploadService.cancel(currentUploadActor(), sessionId);
        return Result.success();
    }

    /**
     * 按 ID 读取文档视图；需文档所在空间 VIEWER。
     *
     * @param id 文档 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 文档视图，含生命周期/解析状态与当前版本信息
     */
    @SaCheckPermission("knowledge:document:list")
    @GetMapping("/documents/{id}")
    public Result<EnterpriseDocumentService.DocumentView> get(
            @PathVariable Long id,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(documentService.get(currentActor(), id));
    }

    /**
     * 列出文档的全部历史版本，供回滚前挑选目标版本；需文档所在空间 VIEWER。
     *
     * @param id 文档 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 版本视图列表，无版本时为空列表
     */
    @SaCheckPermission("knowledge:document:list")
    @GetMapping("/documents/{id}/versions")
    public Result<List<EnterpriseDocumentService.VersionView>> versions(
            @PathVariable Long id,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(documentService.versions(currentActor(), id));
    }

    /**
     * 将草稿文档提交审核：DRAFT 转 REVIEWING，需空间 EDITOR。
     *
     * @param id 文档 ID
     * @param comment 提交说明，写入审计记录，可为空
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 流转后的文档视图
     */
    @PostMapping("/documents/{id}/submit")
    @SaCheckPermission("knowledge:document:upload")
    public Result<EnterpriseDocumentService.DocumentView> submit(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(documentService.submit(currentActor(), id, comment));
    }

    /**
     * 审核通过待审文档并直接发布：REVIEWING 转 PUBLISHED，需空间 REVIEWER，且须先满足空间的文档绑定要求。
     *
     * @param id 文档 ID
     * @param comment 审核意见，写入审计记录，可为空
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 发布后的文档视图
     */
    @PostMapping("/documents/{id}/approve")
    @SaCheckPermission("knowledge:edit")
    public Result<EnterpriseDocumentService.DocumentView> approve(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(documentService.approve(currentActor(), id, comment));
    }

    /**
     * 驳回待审文档退回草稿：REVIEWING 转 DRAFT，需空间 REVIEWER。
     *
     * @param id 文档 ID
     * @param comment 驳回意见，写入审计记录，可为空
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 退回草稿后的文档视图
     */
    @PostMapping("/documents/{id}/reject")
    @SaCheckPermission("knowledge:edit")
    public Result<EnterpriseDocumentService.DocumentView> reject(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(documentService.reject(currentActor(), id, comment));
    }

    /**
     * 直接发布文档（转 PUBLISHED，需空间 EDITOR）；空间 reviewMode 为 REQUIRED 时拒绝，须走提交审核，
     * 且须先满足空间的文档绑定要求。
     *
     * @param id 文档 ID
     * @param comment 发布说明，写入审计记录，可为空
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 发布后的文档视图
     */
    @PostMapping("/documents/{id}/publish")
    @SaCheckPermission("knowledge:edit")
    public Result<EnterpriseDocumentService.DocumentView> publish(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(documentService.publish(currentActor(), id, comment));
    }

    /**
     * 归档已发布文档：PUBLISHED 转 ARCHIVED，需空间 EDITOR。
     *
     * @param id 文档 ID
     * @param comment 归档说明，写入审计记录，可为空
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 归档后的文档视图
     */
    @PostMapping("/documents/{id}/archive")
    @SaCheckPermission("knowledge:edit")
    public Result<EnterpriseDocumentService.DocumentView> archive(
            @PathVariable Long id,
            @RequestParam(required = false) String comment,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(documentService.archive(currentActor(), id, comment));
    }

    /**
     * 以历史版本内容生成新版本并设为当前版本，需空间 EDITOR；目标版本须解析就绪且有切片。
     * 原文档已发布且空间不强制审核时新版本直接发布并重建索引，否则落为草稿。
     *
     * @param id 文档 ID
     * @param versionId 要回滚到的历史版本 ID，须属于该文档
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 回滚后的文档视图，当前版本指向新生成的版本
     */
    @PostMapping("/documents/{id}/versions/{versionId}/rollback")
    @SaCheckPermission("knowledge:edit")
    public Result<EnterpriseDocumentService.DocumentView> rollback(
            @PathVariable Long id,
            @PathVariable Long versionId,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        return Result.success(documentService.rollback(currentActor(), id, versionId));
    }

    /**
     * 删除文档及其知识点关联与摄取产物，需空间 EDITOR。
     *
     * @param id 文档 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 空结果，成功即表示操作完成
     */
    @DeleteMapping("/documents/{id}")
    @SaCheckPermission("knowledge:document:delete")
    public Result<Void> delete(
            @PathVariable Long id,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        documentService.delete(currentActor(), id);
        return Result.success();
    }

    /**
     * 以内联方式返回文档原件字节供浏览器预览：先按空间 VIEWER 校验，再按 objectKey 打开存储对象，
     * 文件名经 UTF-8 编码写入 Content-Disposition；读取失败抛 ServiceException。
     *
     * @param id 文档 ID
     * @param version 版本请求头，缺省为 1，仅接受 1 或 v1
     * @return 原件字节流，内容类型取存储对象记录值，缺失时为 application/octet-stream
     */
    @SaCheckPermission("knowledge:document:list")
    @GetMapping("/documents/{id}/preview")
    public ResponseEntity<byte[]> preview(
            @PathVariable Long id,
            @RequestHeader(
                            value = KnowledgeApiVersion.HEADER,
                            defaultValue = KnowledgeApiVersion.CURRENT)
                    String version) {
        KnowledgeApiVersion.requireCurrent(version);
        EnterpriseDocumentService.DocumentView document = documentService.get(currentActor(), id);
        try (ObjectStorage.ReadableObject object = objectStorage.open(document.objectKey())) {
            String encodedName =
                    URLEncoder.encode(object.originalName(), StandardCharsets.UTF_8)
                            .replace("+", "%20");
            return ResponseEntity.ok()
                    .contentType(
                            MediaType.parseMediaType(
                                    object.contentType() == null
                                            ? MediaType.APPLICATION_OCTET_STREAM_VALUE
                                            : object.contentType()))
                    .header(
                            HttpHeaders.CONTENT_DISPOSITION,
                            "inline; filename*=UTF-8''" + encodedName)
                    .body(object.inputStream().readAllBytes());
        } catch (IOException exception) {
            throw new ServiceException("文件预览失败: documentId=" + id, exception);
        }
    }

    /**
     * URL 导入请求：url 为必填的 http/https 地址，title 为可选文档标题。
     */
    public record ImportUrlRequest(@NotBlank String url, String title) {}

    private ActorContext currentActor() {
        return ActorContextHttpAdapter.currentActor();
    }

    private ResumableUploadHandler.UploadActor currentUploadActor() {
        ActorContext actor = currentActor();
        return new ResumableUploadHandler.UploadActor(
                actor.tenantId(), actor.userId(), actor.activeRoleId(), actor.platformAdmin());
    }
}
