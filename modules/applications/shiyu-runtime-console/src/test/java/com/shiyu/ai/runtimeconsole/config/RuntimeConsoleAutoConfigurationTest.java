package com.shiyu.ai.runtimeconsole.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.common.web.config.WebPublicPathContributor;
import com.shiyu.ai.runtimeconsole.auth.ConsoleAccessFilter;
import com.shiyu.ai.runtimeconsole.auth.ConsoleSessionController;
import com.shiyu.ai.runtimeconsole.auth.ConsoleSessionStore;
import com.shiyu.ai.runtimeconsole.lifecycle.RuntimeLifecycleController;
import com.shiyu.ai.runtimeconsole.web.ConsoleWebController;
import com.shiyu.ai.runtimeconsole.web.RuntimeConsoleController;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.nio.file.Path;
import java.util.List;

/**
 * 验证运行时控制台默认开启：未配置或显式 {@code shiyu.console.enabled=true}
 * 时装配控制台 controller、访问 filter 与公开路径贡献者；仅显式关闭时不注册。
 */
class RuntimeConsoleAutoConfigurationTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withConfiguration(
                            AutoConfigurations.of(RuntimeConsoleAutoConfiguration.class));

    @Test
    void consoleIsEnabledByDefaultAndRegistersControllerAndFilter(@TempDir Path appHome) {
        runner.withSystemProperties("app.home=" + appHome)
                .run(
                        context -> {
                            assertEquals(
                                    1,
                                    context.getBeansOfType(RuntimeConsoleController.class)
                                            .size());
                            assertEquals(
                                    1,
                                    context.getBeansOfType(ConsoleWebController.class).size());
                            assertEquals(
                                    1,
                                    context.getBeansOfType(ConsoleSessionController.class)
                                            .size());
                            assertEquals(
                                    1,
                                    context.getBeansOfType(ConfigConsoleController.class)
                                            .size());
                            assertEquals(
                                    1,
                                    context.getBeansOfType(RuntimeLifecycleController.class)
                                            .size());
                            assertEquals(
                                    1, context.getBeansOfType(ConsoleAccessFilter.class).size());
                            assertEquals(
                                    1, context.getBeansOfType(ConsoleSessionStore.class).size());
                            assertEquals(
                                    List.of("/console/**"),
                                    List.copyOf(
                                            context.getBean(WebPublicPathContributor.class)
                                                    .publicPathPatterns()));
                        });
    }

    @Test
    void consoleStaysDisabledWhenExplicitlyTurnedOff() {
        runner.withPropertyValues("shiyu.console.enabled=false")
                .run(
                        context -> {
                            assertTrue(
                                    context.getBeansOfType(RuntimeConsoleController.class)
                                            .isEmpty());
                            assertTrue(
                                    context.getBeansOfType(ConsoleAccessFilter.class).isEmpty());
                            assertTrue(
                                    context.getBeansOfType(ConsoleSessionStore.class).isEmpty());
                            assertTrue(
                                    context.getBeansOfType(WebPublicPathContributor.class)
                                            .isEmpty());
                        });
    }

    @Test
    void consoleRegistersControllerAndFilterWhenExplicitlyEnabled(
            @TempDir Path appHome) {
        runner.withPropertyValues("shiyu.console.enabled=true")
                .withSystemProperties("app.home=" + appHome)
                .run(
                        context -> {
                            assertEquals(
                                    1,
                                    context.getBeansOfType(RuntimeConsoleController.class)
                                            .size());
                            assertEquals(
                                    1,
                                    context.getBeansOfType(ConsoleWebController.class).size());
                            assertEquals(
                                    1,
                                    context.getBeansOfType(ConsoleSessionController.class)
                                            .size());
                            assertEquals(
                                    1,
                                    context.getBeansOfType(ConfigConsoleController.class)
                                            .size());
                            assertEquals(
                                    1,
                                    context.getBeansOfType(RuntimeLifecycleController.class)
                                            .size());
                            assertEquals(
                                    1, context.getBeansOfType(ConsoleAccessFilter.class).size());
                            assertEquals(
                                    List.of("/console/**"),
                                    List.copyOf(
                                            context.getBean(WebPublicPathContributor.class)
                                                    .publicPathPatterns()));
                        });
    }
}
