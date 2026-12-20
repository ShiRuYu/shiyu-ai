package com.shiyu.ai.agent.implementation.request;

import jakarta.validation.constraints.NotBlank;

import lombok.Data;

/**
 * 新建 Agent 版本（或复制版本）的请求体。新版本一律以草稿状态创建，版本号在同一 Agent 内不得重复。
 */
@Data
public class VersionRequest {

    /**
     * 新版本号，如 v1.0.0；同一 Agent 内唯一。
     */
    @NotBlank(message = "版本号不能为空")
    private String versionNumber;

    /**
     * 版本变更说明。
     */
    private String description;

    /**
     * 复制来源版本的主键 ID；非空时拷贝其图配置与画布配置，来源须属于同一 Agent，为空则创建空图草稿。
     */
    private Long copyFromVersionId;
}
