package com.shiyu.ai.common.storage.file.port;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;
import com.shiyu.ai.kernel.context.RoleId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

/**
 * 分片上传的业务接入端口：存储层负责分片与合并，业务方实现鉴权、命名空间划分与合并后登记（如建知识库文档）。
 */
public interface ResumableUploadHandler {

    /**
     * 校验 actor 能否向该空间上传，无权时抛异常阻断。
     *
     * @param actor 上传者（租户/用户/角色/平台管理员标记）
     * @param spaceId 目标空间 id，可为 null
     */
    void authorize(UploadActor actor, Long spaceId);

    /**
     * 给出该租户/空间的存储命名空间前缀，决定合并后文件的落盘位置。
     *
     * @param tenantId 租户 id
     * @param spaceId 空间 id，可为 null
     *
     * @return 命名空间前缀
     */
    String namespace(TenantId tenantId, Long spaceId);

    /**
     * 文件合并落盘后登记业务记录；内容重复时应返回 duplicate=true 而非重复建档。
     *
     * @param actor 上传者
     * @param request 登记信息（标题、原始名、objectKey、provider、类型、大小、校验和）
     *
     * @return 登记结果，value 为业务对象、duplicate 标记是否命中已有内容
     */
    RegistrationResult register(UploadActor actor, UploadRegistration request);

    /**
     * 上传者身份：tenantId/userId 必填（构造时校验），platformAdmin 标记平台管理员可跨租户。
     */
    record UploadActor(TenantId tenantId, UserId userId, RoleId roleId, boolean platformAdmin) {
        public UploadActor {
            if (tenantId == null || userId == null) {
                throw new IllegalArgumentException("tenantId and userId are required");
            }
        }
    }

    /**
     * 合并完成后的登记请求：objectKey/storageProvider 指向已落盘文件，checksum 用于业务侧去重。
     */
    record UploadRegistration(
            TenantId tenantId,
            Long spaceId,
            String title,
            String originalName,
            String objectKey,
            String storageProvider,
            String contentType,
            long size,
            String checksum) {}

    /**
     * 登记结果：value 为业务侧返回对象，duplicate=true 表示内容已存在、未重复建档。
     */
    record RegistrationResult(Object value, boolean duplicate) {}
}
