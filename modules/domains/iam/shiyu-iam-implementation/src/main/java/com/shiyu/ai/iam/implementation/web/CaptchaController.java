package com.shiyu.ai.iam.implementation.web;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.iam.implementation.service.CaptchaService;
import com.shiyu.ai.iam.implementation.vo.CaptchaVO;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

/**
 * 图形验证码端点，前缀 {@code /api/iam/auth/captcha}：生成验证码并校验用户输入，供登录、注册等流程前置校验；未标注权限码。
 */
@Slf4j
@Tag(name = "Captcha", description = "Captcha")
@RestController
@RequestMapping("/api/iam/auth/captcha")
public class CaptchaController {

    /**
     * 验证码服务，生成与校验图形验证码。
     */
    private final CaptchaService captchaService;

    /**
     * 注入图形验证码服务，负责验证码的生成与校验。
     *
     * @param captchaService 图形验证码生成与校验服务
     */
    public CaptchaController(CaptchaService captchaService) {
        this.captchaService = captchaService;
    }

    /**
     * 获取验证码
     *
     * @return SVG 格式的验证码图片
     */
    @Operation(summary = "Get Captcha")
    @GetMapping("")
    public Result<CaptchaVO> getCaptcha() {
        log.info("收到验证码请求");

        try {
            // 生成验证码
            CaptchaVO captchaVO = captchaService.generateCaptcha();

            // 返回结果
            return Result.success(captchaVO);

        } catch (Exception e) {
            log.error("生成验证码失败", e);
            return Result.fail("生成验证码失败");
        }
    }

    /**
     * 验证验证码
     *
     * @param request 验证请求（包含 key 和 code）
     * @return 验证结果
     */
    @Operation(summary = "Validate Captcha")
    @PostMapping("/validate")
    public Result<ValidateCaptchaResponse> validateCaptcha(
            @Valid @RequestBody ValidateCaptchaRequest request) {
        log.info("收到验证码验证请求");

        try {
            // 验证验证码
            boolean valid = captchaService.validateCaptcha(request.getKey(), request.getCode());

            ValidateCaptchaResponse response;
            if (valid) {
                response = new ValidateCaptchaResponse(true, "验证码正确");
                return Result.success(response);
            } else {
                response = new ValidateCaptchaResponse(false, "验证码错误");
                return Result.success(response);
            }

        } catch (Exception e) {
            log.error("验证验证码失败", e);
            return Result.fail("验证验证码失败");
        }
    }

    /**
     * 验证码校验请求体：{@code key} 为生成验证码时返回的标识，{@code code} 为用户输入的验证码内容。
     */
    @lombok.Getter
    @lombok.Setter
    @lombok.AllArgsConstructor
    public static class ValidateCaptchaRequest {
        /** 验证码 key */
        private String key;

        /** 用户输入的验证码 */
        private String code;
    }

    /**
     * 验证码校验响应体：{@code success} 表示是否校验通过，{@code message} 为通过或错误提示。
     */
    @lombok.Getter
    @lombok.Setter
    @lombok.AllArgsConstructor
    public static class ValidateCaptchaResponse {
        /** 是否成功 */
        private Boolean success;

        /** 消息 */
        private String message;
    }
}
