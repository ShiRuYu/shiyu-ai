package com.shiyu.ai.common.foundation.config;

import jakarta.validation.Validator;

import org.hibernate.validator.HibernateValidator;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.util.Properties;

/**
 * 装配 Jakarta Validation 校验器：Hibernate Validator 实现，消息走 Spring 国际化消息源，
 * 关闭快速失败（一次收集全部校验错误）。
 *
 * <p>应用已自备 {@link Validator} 时本装配退让，不与应用/Boot 的校验器冲突；
 * 本装配生效时 Boot 的 {@code ValidationAutoConfiguration} 亦会因已有
 * {@link Validator} 而退让其默认校验器，语义与此前一致。
 */
@AutoConfiguration
public class ValidatorConfig {

    /** 配置校验框架；容器中已有 {@link Validator} 时不装配。 */
    @Bean
    @ConditionalOnMissingBean(Validator.class)
    public Validator validator(MessageSource messageSource) {
        LocalValidatorFactoryBean factoryBean = new LocalValidatorFactoryBean();
        // 国际化
        factoryBean.setValidationMessageSource(messageSource);
        // 设置使用 HibernateValidator 校验器
        factoryBean.setProviderClass(HibernateValidator.class);
        Properties properties = new Properties();
        // 关闭快速失败：一次收集全部校验错误，而非命中第一个即返回
        properties.setProperty("hibernate.validator.fail_fast", "false");
        factoryBean.setValidationProperties(properties);
        // 加载配置
        factoryBean.afterPropertiesSet();
        return factoryBean.getValidator();
    }
}
