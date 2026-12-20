package com.shiyu.ai.iam.implementation.request;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotBlank;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 短信验证码登录请求：手机号与短信验证码完成身份校验，图形验证码 key 用于防刷校验。
 */
@Data
@Schema(description = "验证码登录请求")
public class CodeLoginRequest implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 登录手机号，须为已注册账号绑定的号码。
     */
    @NotBlank(message = "手机号不能为空")
    @Schema(description = "手机号")
    private String phone;

    /**
     * 短信验证码。
     */
    @NotBlank(message = "验证码不能为空")
    @Schema(description = "短信验证码")
    private String code;

    /**
     * 图形验证码 key，从 /captcha 接口获取，与短信验证码一并校验防刷。
     */
    @NotBlank(message = "验证码Key不能为空")
    @Schema(description = "验证码Key（从 /captcha 接口获取）")
    private String captchaKey;
}
