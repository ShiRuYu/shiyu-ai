package com.shiyu.ai.iam.implementation.request;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotBlank;

import lombok.Data;

/**
 * 设置当前用户时区的请求，时区以 IANA 标识（如 {@code Asia/Shanghai}）表示。
 */
@Data
@Schema(description = "设置时区请求")
public class SetTimezoneRequest {

    /** 时区标识符，例如：Asia/Shanghai */
    @NotBlank(message = "时区不能为空")
    @Schema(description = "时区名称，如 Asia/Shanghai")
    private String timezone;
}
