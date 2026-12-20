package com.shiyu.ai.knowledge.implementation.application;

import com.shiyu.ai.kernel.context.ActorContext;

/**
 * 文档摄取登记入口：接收文件字节或外部 URL，校验空间 EDITOR 权限与内容安全性后写入对象存储，再登记文
 * 档、版本与摄取任务；内容校验和与空间内已有文档重复时不新建文档。
 */
public interface KnowledgeDocumentUploadService {

    /**
     * 将文件内容上传到指定知识空间并登记为文档，触发后续摄取（解析/分块/建索引）。
     *
     * @param actor 当前操作主体，须对目标空间有编辑权限。
     * @param spaceId 目标知识空间标识。
     * @param title 文档标题，为空时以原始文件名作为标题。
     * @param originalName 原始文件名，用于格式判定与存储命名。
     * @param contentType 文件 MIME 类型。
     * @param content 文件字节内容。
     * @return 登记结果，含文档视图、版本与摄取任务标识；内容与已有文档重复时 duplicate 为真。
     */
    EnterpriseDocumentIngestionService.UploadResult upload(
            ActorContext actor,
            Long spaceId,
            String title,
            String originalName,
            String contentType,
            byte[] content);

    /**
     * 从外部 URL 抓取内容并作为文档导入指定知识空间，后续流程与文件上传一致。
     *
     * @param actor 当前操作主体，须对目标空间有编辑权限。
     * @param spaceId 目标知识空间标识。
     * @param title 文档标题，为空时以 URL 推导的文件名作为标题。
     * @param url 待抓取的 http/https 地址，内网与回环地址会被拒绝。
     * @return 登记结果，含文档视图、版本与摄取任务标识；内容重复时 duplicate 为真。
     */
    EnterpriseDocumentIngestionService.UploadResult importUrl(
            ActorContext actor, Long spaceId, String title, String url);
}
