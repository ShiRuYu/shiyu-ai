package com.shiyu.ai.iam.implementation.request;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotBlank;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 刷新访问令牌的请求：以当前仍有效的访问令牌换取新令牌，令牌本身即凭证，不再校验密码。
 */
@Data
@Schema(description = "刷新令牌请求")
public class RefreshTokenRequest implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 当前访问令牌，须仍在有效期内，刷新后换发新令牌。
     */
    @NotBlank(message = "访问令牌不能为空")
    @Schema(description = "当前有效的访问令牌")
    private String accessToken;
}
