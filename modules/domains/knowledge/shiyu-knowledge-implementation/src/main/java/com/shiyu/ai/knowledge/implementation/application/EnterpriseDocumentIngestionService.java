package com.shiyu.ai.knowledge.implementation.application;

import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentService.DocumentView;
import com.shiyu.ai.kernel.context.ActorContext;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * 企业文档摄取注册服务：把已落存储的文件登记为文档、首个版本与摄取任务。
 *
 * <p>与文档生命周期服务（{@link EnterpriseDocumentService}）分离：本服务只负责上传文件
 * 进入知识库的登记与摄取任务编排，不处理提交、审核、发布等状态流转。
 */
public interface EnterpriseDocumentIngestionService {

    /**
     * 登记已上传到对象存储的文件：创建文档与首个版本并入队摄取任务。
     *
     * <p>同一空间内校验和相同的文件视为重复上传，直接返回已有文档与版本、不再建任务；
     * 幂等任务键已存在但原文档已删除时，任务改绑到新文档重新排队。
     *
     * @param actor 操作者上下文，决定租户与空间编辑权限校验
     * @param request 已存储文件的登记信息（空间、标题、对象键、校验和等）
     * @return 登记结果，含文档视图、版本标识、摄取任务标识与是否重复上传
     */
    UploadResult registerStoredFile(ActorContext actor, StoredFileRequest request);

    /**
     * 已存储文件的登记请求，描述文件在对象存储中的位置与元数据。
     */
    record StoredFileRequest(
            @NotNull Long spaceId,
            @NotBlank String title,
            @NotBlank String originalName,
            @NotBlank String objectKey,
            String storageProvider,
            String mimeType,
            long fileSize,
            @NotBlank String checksum) {}

    /**
     * 返回文档上传后的文档、版本、摄取任务及重复上传标志。
     */
    record UploadResult(DocumentView document, Long versionId, Long jobId, boolean duplicate) {}
}
