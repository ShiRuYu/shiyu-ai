package com.shiyu.ai.governance.implementation.usage.config;

import com.shiyu.ai.governance.contract.UsageGovernance;
import com.shiyu.ai.governance.implementation.usage.port.BillingPriceProvider;
import com.shiyu.ai.governance.implementation.usage.port.repository.UsageRecordRepository;
import com.shiyu.ai.governance.implementation.usage.realtime.UsageRealtimePublisher;
import com.shiyu.ai.governance.implementation.usage.service.UsageRecordService;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 用量记账的装配：绑定模型价格配置，组装 {@code UsageRecordService} 并将其暴露为
 * {@code UsageGovernance} 契约实现。价格查询器可被自定义实现替换；实时推送可选，
 * 缺失时记账照常进行、只是不推送。
 */
@Slf4j
@Configuration
@EnableConfigurationProperties(BillingPricingProperties.class)
public class UsageAutoConfiguration {

    /**
     * 未提供自定义价格服务时，使用应用配置创建模型价格查询器。
     *
     * @param properties 各模型的价格配置。
     * @return 未配置价格的模型返回 {@code null} 的价格查询器。
     */
    @Bean
    @ConditionalOnMissingBean(BillingPriceProvider.class)
    public BillingPriceProvider billingPriceProvider(BillingPricingProperties properties) {
        return new ConfiguredBillingPriceProvider(properties);
    }

    /**
     * 创建用量记账服务：仓储为必需依赖，实时推送与模型价格查询器可选接入，
     * 缺失时分别不推送、LLM 费用留空。
     *
     * @param usageRecordRepository 用量记录仓储，负责幂等落库。
     * @param publisher 实时用量推送器，可为 {@code null}。
     * @param billingPriceProvider 模型价格查询器，可为 {@code null}。
     * @return 组装好的记账服务（同时实现 {@code UsageGovernance}）。
     */
    @Bean
    @ConditionalOnMissingBean
    public UsageRecordService usageRecordService(
            UsageRecordRepository usageRecordRepository,
            @Autowired(required = false) UsageRealtimePublisher publisher,
            @Autowired(required = false) BillingPriceProvider billingPriceProvider) {
        UsageRecordService service = new UsageRecordService(usageRecordRepository);
        if (publisher != null) {
            service.setRealtimePublisher(publisher);
            log.info("WebSocket 推送服务已接入 UsageRecordService");
        }
        if (billingPriceProvider != null) service.setBillingPriceProvider(billingPriceProvider);
        log.info("创建 UsageRecordService");
        return service;
    }

    /**
     * 将记账服务暴露为 {@code UsageGovernance} 契约 Bean；已有自定义实现时不注册。
     *
     * @param usageRecordService 记账服务实例。
     * @return 同一实例的契约视图。
     */
    @Bean
    @ConditionalOnMissingBean(UsageGovernance.class)
    public UsageGovernance usageGovernance(UsageRecordService usageRecordService) {
        return usageRecordService;
    }
}
