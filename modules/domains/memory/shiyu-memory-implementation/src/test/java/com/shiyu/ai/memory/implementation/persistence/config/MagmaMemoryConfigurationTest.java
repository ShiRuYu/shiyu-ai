package com.shiyu.ai.memory.implementation.persistence.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;

import com.shiyu.ai.memory.implementation.domain.magma.port.MemoryAccessPolicy;
import com.shiyu.ai.memory.implementation.domain.magma.port.MemoryAccessRequest;
import com.shiyu.ai.memory.implementation.domain.magma.service.DefaultMemoryAccessPolicy;
import com.shiyu.ai.memory.implementation.domain.magma.service.MagmaMemoryService;
import com.shiyu.ai.memory.implementation.persistence.repository.JVectorMemorySemanticIndex;
import com.shiyu.ai.memory.implementation.persistence.repository.JdbcMagmaMemoryRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 验证默认策略 Bean 的注册：无自定义策略时提供默认 Bean，有自定义策略时不覆盖。
 */
class MagmaMemoryConfigurationTest {

    private AnnotationConfigApplicationContext context;

    @AfterEach
    void closeContext() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    void registersDefaultPolicyWhenNoCustomPolicyExists() {
        context = new AnnotationConfigApplicationContext();
        context.registerBean(JdbcMagmaMemoryRepository.class, () -> mock(JdbcMagmaMemoryRepository.class));
        context.registerBean(JVectorMemorySemanticIndex.class, () -> mock(JVectorMemorySemanticIndex.class));
        context.register(MagmaMemoryConfiguration.class);
        context.refresh();

        assertEquals(1, context.getBeansOfType(MemoryAccessPolicy.class).size());
        assertInstanceOf(DefaultMemoryAccessPolicy.class, context.getBean(MemoryAccessPolicy.class));
        // 服务拿到的是同一个默认策略 Bean。
        MagmaMemoryService service = context.getBean(MagmaMemoryService.class);
        assertSame(context.getBean(MemoryAccessPolicy.class), policyOf(service));
    }

    @Test
    void doesNotRegisterDefaultPolicyWhenCustomPolicyExists() {
        context = new AnnotationConfigApplicationContext();
        context.registerBean(JdbcMagmaMemoryRepository.class, () -> mock(JdbcMagmaMemoryRepository.class));
        context.registerBean(JVectorMemorySemanticIndex.class, () -> mock(JVectorMemorySemanticIndex.class));
        context.register(CustomPolicyConfiguration.class);
        context.register(MagmaMemoryConfiguration.class);
        context.refresh();

        assertEquals(1, context.getBeansOfType(MemoryAccessPolicy.class).size());
        assertInstanceOf(CustomPolicy.class, context.getBean(MemoryAccessPolicy.class));
        assertSame(context.getBean(CustomPolicy.class), policyOf(context.getBean(MagmaMemoryService.class)));
    }

    private static MemoryAccessPolicy policyOf(MagmaMemoryService service) {
        try {
            var field = MagmaMemoryService.class.getDeclaredField("accessPolicy");
            field.setAccessible(true);
            return (MemoryAccessPolicy) field.get(service);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Configuration
    static class CustomPolicyConfiguration {
        @Bean
        CustomPolicy customPolicy() {
            return new CustomPolicy();
        }
    }

    static class CustomPolicy implements MemoryAccessPolicy {
        @Override
        public boolean canRead(MemoryAccessRequest request) {
            return true;
        }
    }
}
