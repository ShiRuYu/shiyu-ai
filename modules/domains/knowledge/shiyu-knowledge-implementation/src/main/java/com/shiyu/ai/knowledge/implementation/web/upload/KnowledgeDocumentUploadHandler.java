package com.shiyu.ai.knowledge.implementation.web.upload;

import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.SpaceRole;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentIngestionService.StoredFileRequest;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentIngestionService.UploadResult;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.file.port.ResumableUploadHandler;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.RoleId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentIngestionService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

/**
 * 知识文档的断点续传回调：上传前校验空间 EDITOR，按租户+空间生成存储命名空间，分片合并后把已存文件登记为文档并触发摄取。
 */
@Component
@RequiredArgsConstructor
public class KnowledgeDocumentUploadHandler implements ResumableUploadHandler {

    /**
     * 把已落存储的文件登记为文档并触发摄取的服务。
     */
    private final EnterpriseDocumentIngestionService documentIngestionService;
    /**
     * 上传授权时的空间角色校验服务。
     */
    private final KnowledgeSpaceService spaceService;

    /**
     * 校验上传者对目标空间有 EDITOR 及以上权限，无权时抛 ServiceException。
     *
     * @param actor 上传者身份（租户、用户、角色与平台管理员标记）
     * @param spaceId 目标知识空间 ID
     */
    @Override
    public void authorize(UploadActor actor, Long spaceId) {
        spaceService.requireAccess(
                spaceId, KnowledgeSpaceService.SpaceRole.EDITOR, toKnowledgeActor(actor));
    }

    /**
     * 生成分片与原件的存储命名空间，按租户与空间隔离。
     *
     * @param tenantId 租户标识
     * @param spaceId 知识空间 ID
     * @return 形如 knowledge/{tenantId}/{spaceId} 的命名空间
     */
    @Override
    public String namespace(TenantId tenantId, Long spaceId) {
        return "knowledge/" + tenantId.value() + "/" + spaceId;
    }

    /**
     * 分片合并落存储后登记为知识文档：先复检空间 EDITOR 与租户一致性，再登记并触发摄取。
     *
     * @param actor 上传者身份（租户、用户、角色与平台管理员标记）
     * @param request 已存文件的空间、标题、原名、objectKey、存储方、类型、大小与校验和
     * @return 登记结果，含 UploadResult 与内容是否重复的标记
     */
    @Override
    public RegistrationResult register(UploadActor actor, UploadRegistration request) {
        authorize(actor, request.spaceId());
        if (!actor.tenantId().equals(request.tenantId())) {
            throw new IllegalArgumentException(
                    "upload registration tenant does not match actor tenant");
        }
        EnterpriseDocumentIngestionService.UploadResult result =
                documentIngestionService.registerStoredFile(
                        toKnowledgeActor(actor),
                        new EnterpriseDocumentIngestionService.StoredFileRequest(
                                request.spaceId(),
                                request.title(),
                                request.originalName(),
                                request.objectKey(),
                                request.storageProvider(),
                                request.contentType(),
                                request.size(),
                                request.checksum()));
        return new RegistrationResult(result, result.duplicate());
    }

    private ActorContext toKnowledgeActor(UploadActor actor) {
        RoleId roleId = actor.roleId();
        return new ActorContext(actor.tenantId(), actor.userId(), roleId, actor.platformAdmin());
    }
}
