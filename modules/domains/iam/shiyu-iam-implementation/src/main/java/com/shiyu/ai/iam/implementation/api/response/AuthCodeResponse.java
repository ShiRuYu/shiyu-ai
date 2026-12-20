package com.shiyu.ai.iam.implementation.api.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 权限码的接口返回视图，含编码、名称、启用状态与审计时间，不暴露租户授予关系。
 */
@Data
public class AuthCodeResponse {
    /**
     * 权限码 ID。
     */
    private Long id;
    /**
     * 权限编码，如 {@code agent:document:read}。
     */
    private String code;
    /**
     * 权限码展示名称。
     */
    private String name;
    /**
     * 启用状态：1 启用，0 停用。
     */
    private Integer status;
    /**
     * 创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 最近更新时间。
     */
    private LocalDateTime updateTime;
}
