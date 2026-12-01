package com.shiyu.ai.model.implementation.web.request.validation;

import com.shiyu.ai.model.contract.model.PlatformCode;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/** 用 PlatformCode.parse 校验平台编码；大小写不敏感，空值交给 @NotBlank 处理。 */
public class PlatformCodeValidator implements ConstraintValidator<ValidPlatformCode, String> {

    /**
     * 校验或判断 PlatformCode 相关的请求、状态和访问规则。
     *
     * @param value 用于完成本次业务处理的 value 参数。
     * @param context 用于完成本次业务处理的 context 参数。
     * @return 返回本次条件判断是否成立。
     */
    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null || value.isBlank()) {
            return true;
        }
        return PlatformCode.parse(value) != null;
    }
}
