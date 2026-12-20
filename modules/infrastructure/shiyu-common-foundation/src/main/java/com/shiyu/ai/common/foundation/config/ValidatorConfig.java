package com.shiyu.ai.common.foundation.config;

import jakarta.validation.Validator;

import org.hibernate.validator.HibernateValidator;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.util.Properties;

/**
 * 装配 Jakarta Validation 校验器：Hibernate Validator 实现，消息走 Spring 国际化消息源。
 */
@AutoConfiguration
public class ValidatorConfig {

    /** 配置校验框架 */
    @Bean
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
