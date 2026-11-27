package com.shiyu.ai.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 业务约定测试：从前只覆盖 education（见 BusinessModuleConventionTest），
 * 这里把同样的“每域必有契约面”约束扩展到 domains 下的 8 个域。
 *
 * <p>每条约定都先在当前代码上验证通过才收录；若某域不满足，测试失败即是
 * 待修信号，不放宽阈值。
 */
@AnalyzeClasses(
        packages = "com.shiyu.ai",
        importOptions = {
            ImportOption.DoNotIncludeTests.class,
            ArchitectureImportOptions.DoNotIncludeLegacyPlatformBuilds.class
        })
class DomainConventionTest {

    /** modules/domains 下的 8 个域；education 在 modules/business 下，已由 BusinessModuleConventionTest 覆盖。 */
    private static final List<String> DOMAINS =
            List.of(
                    "agent",
                    "conversation",
                    "governance",
                    "iam",
                    "knowledge",
                    "memory",
                    "model",
                    "tooling");

    private static final Pattern PUBLIC_TOP_LEVEL_TYPE =
            Pattern.compile("public\\s+(final\\s+|abstract\\s+|sealed\\s+)?(class|interface|enum|record)\\b");

    @ArchTest
    static final ArchRule PERSISTENCE_LAYERS_DO_NOT_READ_THREAD_CONTEXT =
            noClasses()
                    .that()
                    .resideInAPackage("com.shiyu.ai..implementation.persistence..")
                    .should()
                    .dependOnClassesThat()
                    .haveFullyQualifiedName("com.shiyu.ai.common.foundation.context.UserContextHolder")
                    .because(
                            "repositories must receive tenant scope explicitly; thread context"
                                    + " is an HTTP-edge concern in every domain, not just IAM");

    @Test
    void everyDomainHasContractAndImplementationModules() {
        Path domainsRoot = repositoryRoot().resolve("modules/domains");
        for (String domain : DOMAINS) {
            Path contract = domainsRoot.resolve(domain).resolve("shiyu-" + domain + "-contract");
            Path implementation =
                    domainsRoot.resolve(domain).resolve("shiyu-" + domain + "-implementation");
            assertTrue(Files.isRegularFile(contract.resolve("pom.xml")), contract.toString());
            assertTrue(
                    Files.isRegularFile(implementation.resolve("pom.xml")), implementation.toString());
        }
    }

    @Test
    void everyDomainContractContainsRealApiTypes() throws IOException {
        Path domainsRoot = repositoryRoot().resolve("modules/domains");
        for (String domain : DOMAINS) {
            Path contractSources =
                    domainsRoot
                            .resolve(domain)
                            .resolve("shiyu-" + domain + "-contract")
                            .resolve("src/main/java");
            List<Path> apiTypes;
            try (Stream<Path> files = Files.walk(contractSources)) {
                apiTypes =
                        files.filter(path -> path.getFileName().toString().endsWith(".java"))
                                .filter(path -> !path.getFileName().toString().endsWith("ContractModule.java"))
                                .toList();
            }
            assertTrue(
                    apiTypes.size() >= 2,
                    domain + " contract must contain real API types beyond the marker module interface");
            for (Path apiType : apiTypes) {
                assertTrue(
                        PUBLIC_TOP_LEVEL_TYPE.matcher(Files.readString(apiType)).find(),
                        apiType + " must declare a public top-level type");
            }
        }
    }

    @Test
    void everyDomainImplementationDependsOnItsContract() throws IOException {
        Path domainsRoot = repositoryRoot().resolve("modules/domains");
        for (String domain : DOMAINS) {
            Path pom =
                    domainsRoot
                            .resolve(domain)
                            .resolve("shiyu-" + domain + "-implementation")
                            .resolve("pom.xml");
            assertTrue(
                    Files.readString(pom).contains("<artifactId>shiyu-" + domain + "-contract</artifactId>"),
                    pom.toString());
        }
    }

    @Test
    void everyDomainImplementationExposesPorts() throws IOException {
        Path domainsRoot = repositoryRoot().resolve("modules/domains");
        for (String domain : DOMAINS) {
            Path implementationSources =
                    domainsRoot
                            .resolve(domain)
                            .resolve("shiyu-" + domain + "-implementation")
                            .resolve("src/main/java");
            boolean hasPortPackage;
            try (Stream<Path> dirs = Files.walk(implementationSources)) {
                hasPortPackage =
                        dirs.filter(Files::isDirectory)
                                .anyMatch(path -> path.getFileName().toString().equals("port"));
            }
            assertTrue(hasPortPackage, domain + " implementation must expose a port package");
        }
    }

    @Test
    void domainCountMatchesDirectoryLayout() throws IOException {
        Path domainsRoot = repositoryRoot().resolve("modules/domains");
        List<String> onDisk;
        try (Stream<Path> areas = Files.list(domainsRoot)) {
            onDisk =
                    areas.filter(Files::isDirectory)
                            .map(path -> path.getFileName().toString())
                            .sorted()
                            .toList();
        }
        assertEquals(DOMAINS.stream().sorted().toList(), onDisk, "DOMAINS must track modules/domains");
    }

    private Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("pom.xml"))
                    && Files.isDirectory(current.resolve("modules"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new AssertionError("repository root not found");
    }
}
