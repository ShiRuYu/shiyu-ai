package com.shiyu.ai.iam.implementation.api.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.Data;

/**
 * 权限码（auth code）创建/更新请求。权限码是可授予租户与角色的细粒度权限标识，
 * 编码按 {@code 模块:资源:动作} 分段（如 {@code agent:document:read}），长度不超过 64。
 */
@Data
public class AuthCodeRequest {
    /**
     * 权限编码，按 {@code 模块:资源:动作} 分段，必填且最长 64 字符。
     */
    @NotBlank
    @Size(max = 64)
    private String code;

    /**
     * 权限码展示名称。
     */
    private String name;
}
