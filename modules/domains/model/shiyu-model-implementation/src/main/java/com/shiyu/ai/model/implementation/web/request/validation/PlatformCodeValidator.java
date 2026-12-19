package com.shiyu.ai.model.implementation.web.request.validation;

import com.shiyu.ai.model.contract.model.PlatformCode;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/** 用 PlatformCode.parse 校验平台编码；大小写不敏感，空值交给 @NotBlank 处理。 */
public class PlatformCodeValidator implements ConstraintValidator<ValidPlatformCode, String> {

    /**
     * 校验平台编码是否为已知 PlatformCode（大小写不敏感）。
     *
     * @param value 待校验的平台编码；null 或空白视为通过，交由 @NotBlank 等约束处理
     * @param context 校验上下文，本实现不自定义错误信息，未使用
     * @return 编码已知或为空返回 true，未知编码返回 false
     */
    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null || value.isBlank()) {
            return true;
        }
        return PlatformCode.parse(value) != null;
    }
}
