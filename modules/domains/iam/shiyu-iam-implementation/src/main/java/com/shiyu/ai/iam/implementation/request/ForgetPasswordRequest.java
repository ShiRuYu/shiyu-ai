package com.shiyu.ai.iam.implementation.request;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 忘记密码重置请求：以注册邮箱加邮箱验证码证明身份，图形验证码 key 做防刷校验，校验通过后写入新密码。
 */
@Data
@Schema(description = "忘记密码请求")
public class ForgetPasswordRequest implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 注册邮箱，验证码发送与账号定位均以此为准。
     */
    @NotBlank(message = "邮箱不能为空")
    @Email(message = "邮箱格式不正确")
    @Schema(description = "注册邮箱")
    private String email;

    /**
     * 重置后的新密码明文，服务端加密后存储。
     */
    @NotBlank(message = "新密码不能为空")
    @Schema(description = "新密码")
    private String newPassword;

    /**
     * 邮箱验证码。
     */
    @NotBlank(message = "验证码不能为空")
    @Schema(description = "邮箱验证码")
    private String code;

    /**
     * 图形验证码 key，从 /captcha 接口获取，用于防刷校验。
     */
    @NotBlank(message = "验证码Key不能为空")
    @Schema(description = "验证码Key（从 /captcha 接口获取）")
    private String captchaKey;
}
