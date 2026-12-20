package com.shiyu.ai.memory.implementation.persistence.config;
import com.shiyu.ai.memory.implementation.domain.magma.port.MemoryAccessPolicy;
import com.shiyu.ai.memory.implementation.domain.magma.service.DefaultMemoryAccessPolicy;
import com.shiyu.ai.memory.implementation.domain.magma.service.MagmaMemoryService;

import com.shiyu.ai.memory.contract.model.*;
import com.shiyu.ai.memory.implementation.persistence.repository.JVectorMemorySemanticIndex;
import com.shiyu.ai.memory.implementation.persistence.repository.JdbcMagmaMemoryRepository;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * MAGMA 记忆的装配：注册默认访问策略与 MagmaMemoryService，并开启定时任务
 * （整理 worker 的调度依赖）。仓储与语义索引由组件扫描提供。
 */
@Configuration
@EnableScheduling
public class MagmaMemoryConfiguration {
    /**
     * 默认访问策略：同租户且同所有者放行，其余拒绝。已有自定义
     * {@link MemoryAccessPolicy} Bean 时不注册，不覆盖业务方的共享规则。
     */
    @Bean
    @ConditionalOnMissingBean(MemoryAccessPolicy.class)
    public MemoryAccessPolicy defaultMemoryAccessPolicy() {
        return new DefaultMemoryAccessPolicy();
    }

    /**
     * 组装记忆服务：访问策略取容器中排序最靠前的 MemoryAccessPolicy Bean，
     * 自定义策略优先于默认策略；一个都没有时传 null，服务内部 fail-closed
     * 拒绝一切读取。
     *
     * @param repository JDBC 仓储，事件、关系边与追踪落库
     * @param index JVector 语义索引
     * @param accessPolicies 容器内全部访问策略候选
     * @return 记忆服务 Bean
     */
    @Bean
    public MagmaMemoryService magmaMemoryService(
            JdbcMagmaMemoryRepository repository,
            JVectorMemorySemanticIndex index,
            ObjectProvider<MemoryAccessPolicy> accessPolicies) {
        return new MagmaMemoryService(
                repository, index, accessPolicies.orderedStream().findFirst().orElse(null));
    }
}
