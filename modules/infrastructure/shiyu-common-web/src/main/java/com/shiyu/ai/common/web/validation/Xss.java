package com.shiyu.ai.common.web.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标注字符串字段/参数/方法返回值不得包含脚本或非法 HTML 标签，
 * 由 {@link XssValidator} 在 Bean Validation 时校验。
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(
        value = {
            ElementType.METHOD,
            ElementType.FIELD,
            ElementType.CONSTRUCTOR,
            ElementType.PARAMETER
        })
@Constraint(validatedBy = {XssValidator.class})
public @interface Xss {

    /**
     * 校验失败时的提示消息。
     *
     * @return 违规提示文案
     */
    String message() default "不允许任何脚本运行";

    /**
     * 本约束所属的校验分组，空表示默认分组。
     *
     * @return 校验分组类型数组
     */
    Class<?>[] groups() default {};

    /**
     * 附带给校验框架的元数据载荷类型，一般不使用。
     *
     * @return 载荷类型数组
     */
    Class<? extends Payload>[] payload() default {};
}
