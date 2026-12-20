package com.shiyu.ai.iam.implementation.request;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotBlank;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 已登录用户修改自身密码的请求：须先校验旧密码与当前密码一致，再写入新密码。
 */
@Data
@Schema(description = "修改密码请求")
public class ChangePasswordRequest implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 旧密码明文，须与当前密码匹配后才允许修改。
     */
    @NotBlank(message = "旧密码不能为空")
    @Schema(description = "旧密码（需与当前密码匹配）")
    private String oldPassword;

    /**
     * 新密码明文，服务端加密后存储。
     */
    @NotBlank(message = "新密码不能为空")
    @Schema(description = "新密码")
    private String newPassword;
}
