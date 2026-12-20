package com.shiyu.ai.common.foundation.module;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.context.annotation.Conditional;

/**
 * 按业务模块开关条件装配：标注在配置类/Bean 方法上，开关见
 * {@code shiyu.modules.<value>.enabled}，判定见 {@link BusinessModuleCondition}。
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Conditional(BusinessModuleCondition.class)
public @interface ConditionalOnBusinessModule {

    /**
     * 返回模块稳定标识，用于拼接配置键。
     *
     * @return 模块标识。
     */
    String value();

    /**
     * 返回未配置开关时是否启用该模块。
     *
     * @return 缺省启用状态。
     */
    boolean matchIfMissing() default false;
}
