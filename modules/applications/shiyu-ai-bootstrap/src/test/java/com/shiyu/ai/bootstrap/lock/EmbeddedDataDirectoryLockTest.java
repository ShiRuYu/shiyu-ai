package com.shiyu.ai.bootstrap.lock;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 验证嵌入式数据目录解析：显式 home 优先、无配置时用本地 runtime 目录、从嵌套打包 jar 目录也能定位。
 */
class EmbeddedDataDirectoryLockTest {

    @Test
    void shouldResolveAppHomeUsingStartupPrecedence() {
        assertThat(EmbeddedDataDirectoryLock.resolveAppHome("system-home", "env-home", "fallback"))
                .isEqualTo("system-home");
        assertThat(EmbeddedDataDirectoryLock.resolveAppHome(" ", "env-home", "fallback"))
                .isEqualTo("env-home");
        assertThat(EmbeddedDataDirectoryLock.resolveAppHome(null, " ", "fallback"))
                .isEqualTo("fallback");
        assertThat(EmbeddedDataDirectoryLock.resolveAppHome(null, null, " ")).isEqualTo(".");
    }

    @Test
    void shouldPreferLocalRuntimeDirectoryWhenNoExplicitHomeIsSet() throws Exception {
        Path project = Files.createTempDirectory("shiyu-app-home-");
        Files.createDirectories(project.resolve("runtime/dev"));
        assertThat(EmbeddedDataDirectoryLock.resolveDefaultAppHome(project.toString()))
                .isEqualTo(project.resolve("runtime/dev").toString());
        assertThat(
                        EmbeddedDataDirectoryLock.resolveDefaultAppHome(
                                project.resolve("missing").toString()))
                .isEqualTo(project.resolve("missing").toString());
    }

    @Test
    void shouldFindRuntimeDirectoryWhenStartedFromNestedPackagedJarDirectory() throws Exception {
        Path project = Files.createTempDirectory("shiyu-nested-app-home-");
        Files.writeString(
                project.resolve("pom.xml"), "<project><packaging>pom</packaging></project>");
        Path nestedJarDirectory = project.resolve("modules/applications/shiyu-ai-bootstrap/target");
        Files.createDirectories(nestedJarDirectory);
        Files.createDirectories(project.resolve("runtime/dev"));

        assertThat(EmbeddedDataDirectoryLock.resolveDefaultAppHome(nestedJarDirectory.toString()))
                .isEqualTo(project.resolve("runtime/dev").toString());
    }

    @Test
    void shouldFindRuntimeDirectoryWhenRootPackagingElementIsFormatted() throws Exception {
        Path project = Files.createTempDirectory("shiyu-formatted-app-home-");
        Files.writeString(
                project.resolve("pom.xml"), "<project><packaging>\n  pom\n</packaging></project>");
        Path nestedJarDirectory = project.resolve("modules/applications/shiyu-ai-bootstrap/target");
        Files.createDirectories(nestedJarDirectory);
        Files.createDirectories(project.resolve("runtime/dev"));

        assertThat(EmbeddedDataDirectoryLock.resolveDefaultAppHome(nestedJarDirectory.toString()))
                .isEqualTo(project.resolve("runtime/dev").toString());
    }
}
