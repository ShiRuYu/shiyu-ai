package com.shiyu.ai.model.implementation.web.request.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 平台编码必须是 model-contract 中定义的 PlatformCode 之一。 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Constraint(validatedBy = {PlatformCodeValidator.class})
public @interface ValidPlatformCode {

    /**
     * 执行 ValidPlatformCode 相关业务数据，并返回处理结果。
     *
     * @return 返回 ValidPlatformCode 相关操作生成的结果数据。
     */
    String message() default "平台编码非法，仅支持 OPENAI、DEEPSEEK、OPENROUTER、SILICON_FLOW、OLLAMA";

    /**
     * 执行 ValidPlatformCode 相关业务数据，并返回处理结果。
     *
     * @return 返回 ValidPlatformCode 相关操作生成的结果数据。
     */
    Class<?>[] groups() default {};

    /**
     * 执行 ValidPlatformCode 相关业务数据，并返回处理结果。
     *
     * @return 返回 ValidPlatformCode 相关操作生成的结果数据。
     */
    Class<? extends Payload>[] payload() default {};
}
