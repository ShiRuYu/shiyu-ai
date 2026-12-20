package com.shiyu.ai.agent.implementation.startup;

import com.shiyu.ai.agent.implementation.domain.model.IntentDefBO;
import com.shiyu.ai.agent.implementation.node.intent.IntentDefinitionFactory;
import com.shiyu.ai.agent.implementation.port.repository.IntentDefRepository;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import jakarta.annotation.Resource;

import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 应用启动时在租户 1 的作用域内加载 {@code agentId=default} 的意图定义到 {@code IntentDefinitionFactory} 静态表；
 * 数据库无数据或加载异常时以空表刷新以清除静态残留，不阻断启动。
 */
@Slf4j
@Component
public class IntentDefApplicationRunner implements ApplicationRunner {

    /** 意图定义仓储，按租户与 Agent 标识查询意图定义。 */
    @Resource private IntentDefRepository intentDefRepository;

    @Override
    public void run(ApplicationArguments args) {
        try {
            TenantScope.withTenant(
                    new TenantId(1L),
                    () -> {
                        List<IntentDefBO> boList =
                                intentDefRepository.selectByAgentId(
                                        new TenantId(1L), "default");
                        if (boList == null || boList.isEmpty()) {
                            log.warn("DB 中未找到意图定义数据（agentId=default），使用空表");
                            // 即使没有数据也要调用 reloadFromDb 以清空 static 块可能遗留的数据
                            IntentDefinitionFactory.reloadFromDb(List.of());
                        } else {
                            IntentDefinitionFactory.reloadFromDb(boList);
                            log.info(
                                    "从 DB 加载了 {} 条意图定义到 IntentDefinitionFactory",
                                    boList.size());
                        }
                        return null;
                    });
        } catch (Exception e) {
            log.error("从 DB 加载意图定义失败，将使用空表", e);
            IntentDefinitionFactory.reloadFromDb(List.of());
        }
    }
}
