package com.shiyu.ai.common.web.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;

/**
 * {@link Xss} 约束的校验器：用 Jsoup 基础白名单净化后与原文比对，
 * 净化会改动原文即说明含有白名单外标签或脚本，判定不通过。
 */
public class XssValidator implements ConstraintValidator<Xss, String> {

    /**
     * 校验字符串是否不含非法标签：{@code null} 或空串直接通过（必填与否由其他约束管），
     * 其余用 Jsoup {@code Safelist.basic()} 净化后与原文全等才算通过——
     * 因此连白名单内的标签只要被净化改写（如属性被剥离）也会判不通过。
     *
     * @param value 待校验的字符串
     * @param constraintValidatorContext 校验上下文，未使用
     * @return 净化前后一致时为 {@code true}
     */
    @Override
    public boolean isValid(String value, ConstraintValidatorContext constraintValidatorContext) {
        if (value == null || value.isEmpty()) {
            return true;
        }
        // 使用 Jsoup 白名单净化后比对：若前后不一致则说明含有非法标签
        String cleaned = Jsoup.clean(value, Safelist.basic());
        return cleaned.equals(value);
    }
}
