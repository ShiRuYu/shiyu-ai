package com.shiyu.ai.common.vector.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import com.shiyu.ai.common.vector.api.VectorStoreProvider;
import com.shiyu.ai.common.vector.factory.ConfiguredVectorStoreProvider;
import com.shiyu.ai.common.vector.implementation.JVectorStore;
import com.shiyu.ai.common.vector.model.VectorStoreOptions;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 验证向量存储自动装配的 provider 解析：基础设施 provider 覆盖旧类型并告警、空白回退旧类型、未知值被拒、解析结果优先于 provider 默认值。
 *
 * <p>覆盖两个配置源的优先级：{@code shiyu.infrastructure.vector.provider} 非空时胜出，否则沿用
 * legacy 的 {@code shiyu.vector-store.type}；覆盖发生时记 WARN 日志，非法值启动即失败。
 */
class JVectorStoreAutoConfigurationTest {

    @TempDir Path tempDir;

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(
                            JVectorStoreAutoConfiguration.class, VectorStoreAutoConfiguration.class);

    @Test
    void legacyTypeAppliesWhenInfrastructureProviderIsAbsent() {
        ListAppender<ILoggingEvent> logs = attachLogCapture();
        try {
            contextRunner
                    .withPropertyValues(
                            "shiyu.vector-store.type=inmemory",
                            "shiyu.vector-store.data-dir=" + tempDir)
                    .run(
                            context -> {
                                assertThat(context).hasSingleBean(VectorStoreProvider.class);
                                assertThat(context.getBean(VectorStoreProvider.class).type())
                                        .isEqualTo("inmemory");
                                assertThat(
                                                context
                                                        .getBean(VectorStoreProperties.class)
                                                        .getType())
                                        .isEqualTo("inmemory");
                            });
            assertThat(logs.list)
                    .noneMatch(event -> event.getLevel().equals(Level.WARN));
        } finally {
            detachLogCapture(logs);
        }
    }

    @Test
    void infrastructureProviderOverridesLegacyTypeAndLogsWarning() {
        ListAppender<ILoggingEvent> logs = attachLogCapture();
        try {
            contextRunner
                    .withPropertyValues(
                            "shiyu.vector-store.type=jvector",
                            "shiyu.infrastructure.vector.provider=inmemory",
                            "shiyu.vector-store.data-dir=" + tempDir)
                    .run(
                            context -> {
                                assertThat(context.getBean(VectorStoreProvider.class).type())
                                        .isEqualTo("inmemory");
                                // 不再反向改写共享的 properties Bean：legacy 的配置值保持原样。
                                assertThat(
                                                context
                                                        .getBean(VectorStoreProperties.class)
                                                        .getType())
                                        .isEqualTo("jvector");
                            });
            assertThat(
                            logs.list.stream()
                                    .filter(event -> event.getLevel().equals(Level.WARN))
                                    .map(ILoggingEvent::getFormattedMessage)
                                    .toList())
                    .hasSize(1)
                    .first()
                    .satisfies(
                            message -> {
                                assertThat(message)
                                        .contains("shiyu.infrastructure.vector.provider=inmemory")
                                        .contains("shiyu.vector-store.type=jvector");
                            });
        } finally {
            detachLogCapture(logs);
        }
    }

    @Test
    void sameValueInBothSourcesDoesNotWarn() {
        ListAppender<ILoggingEvent> logs = attachLogCapture();
        try {
            contextRunner
                    .withPropertyValues(
                            "shiyu.vector-store.type=inmemory",
                            "shiyu.infrastructure.vector.provider=inmemory",
                            "shiyu.vector-store.data-dir=" + tempDir)
                    .run(
                            context ->
                                    assertThat(context.getBean(VectorStoreProvider.class).type())
                                            .isEqualTo("inmemory"));
            assertThat(logs.list)
                    .noneMatch(event -> event.getLevel().equals(Level.WARN));
        } finally {
            detachLogCapture(logs);
        }
    }

    @Test
    void blankInfrastructureProviderFallsBackToLegacyType() {
        contextRunner
                .withPropertyValues(
                        "shiyu.vector-store.type=jvector",
                        "shiyu.infrastructure.vector.provider=",
                        "shiyu.vector-store.data-dir=" + tempDir)
                .run(
                        context ->
                                assertThat(context.getBean(VectorStoreProvider.class).type())
                                        .isEqualTo("jvector"));
    }

    @Test
    void rejectsUnknownInfrastructureProvider() {
        contextRunner
                .withPropertyValues(
                        "shiyu.vector-store.type=inmemory",
                        "shiyu.infrastructure.vector.provider=foo",
                        "shiyu.vector-store.data-dir=" + tempDir)
                .run(
                        context ->
                                assertThat(context)
                                        .hasFailed()
                                        .getFailure()
                                        .hasRootCauseInstanceOf(IllegalArgumentException.class)
                                        .hasStackTraceContaining("foo")
                                        .hasStackTraceContaining(
                                                "shiyu.infrastructure.vector.provider"));
    }

    @Test
    void rejectsUnknownLegacyType() {
        contextRunner
                .withPropertyValues(
                        "shiyu.vector-store.type=foo",
                        "shiyu.vector-store.data-dir=" + tempDir)
                .run(
                        context ->
                                assertThat(context)
                                        .hasFailed()
                                        .getFailure()
                                        .hasRootCauseInstanceOf(IllegalArgumentException.class)
                                        .hasStackTraceContaining("foo")
                                        .hasStackTraceContaining("shiyu.vector-store.type"));
    }

    @Test
    void resolvedTypeWinsOverDefaultsInProvider() {
        VectorStoreProperties defaults = new VectorStoreProperties();
        defaults.setType("inmemory");
        VectorStoreProvider provider =
                new ConfiguredVectorStoreProvider(defaults, "jvector");

        assertThat(provider.type()).isEqualTo("jvector");
        assertThat(defaults.getType()).isEqualTo("inmemory");
        try (JVectorStore store =
                (JVectorStore)
                        provider.open(
                                VectorStoreOptions.of(
                                        "ns", 3, tempDir.resolve("jvector").toString()))) {
            assertThat(store.type()).isEqualTo("jvector");
        }
    }

    @Test
    void validateProviderAcceptsSupportedTypes() {
        VectorProviderResolver.validateProvider("pgvector", "shiyu.vector-store.type");
        VectorProviderResolver.validateProvider("PGVECTOR", "shiyu.vector-store.type");
        VectorProviderResolver.validateProvider("inmemory", "shiyu.vector-store.type");

        assertThatThrownBy(
                        () ->
                                VectorProviderResolver.validateProvider(
                                        "foo", "shiyu.infrastructure.vector.provider"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("foo")
                .hasMessageContaining("shiyu.infrastructure.vector.provider");
    }

    private ListAppender<ILoggingEvent> attachLogCapture() {
        Logger logger =
                (Logger) LoggerFactory.getLogger(VectorProviderResolver.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    private void detachLogCapture(ListAppender<ILoggingEvent> appender) {
        Logger logger =
                (Logger) LoggerFactory.getLogger(VectorProviderResolver.class);
        logger.detachAppender(appender);
        appender.stop();
    }

    @Test
    void autoConfigurationImportsResourceShipsWithThisModule() throws Exception {
        // JVectorStoreAutoConfiguration 的注册文件在本模块 resources 下，
        // 不再借 knowledge 模块的 imports 注册。
        // 直接读本模块文件，避免 classpath 上其他模块同名 imports 资源干扰。
        Path imports =
                Path.of(
                        "src/main/resources/META-INF/spring/"
                                + "org.springframework.boot.autoconfigure"
                                + ".AutoConfiguration.imports");
        assertThat(Files.readString(imports))
                .contains(JVectorStoreAutoConfiguration.class.getName());
    }
}
