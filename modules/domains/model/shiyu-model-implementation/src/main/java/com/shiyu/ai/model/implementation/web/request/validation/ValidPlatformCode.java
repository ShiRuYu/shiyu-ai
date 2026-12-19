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

    /** 校验失败时的默认错误消息，列出全部合法平台编码。 */
    String message() default "平台编码非法，仅支持 OPENAI、DEEPSEEK、OPENROUTER、SILICON_FLOW、OLLAMA";

    /** 校验分组；默认空数组表示 Default 分组，标准约束注解元素。 */
    Class<?>[] groups() default {};

    /** 约束负载，供调用方附加元数据；本校验不使用，标准约束注解元素。 */
    Class<? extends Payload>[] payload() default {};
}
