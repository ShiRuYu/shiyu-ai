package com.shiyu.ai.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.web.interceptor.UserContextInterceptor;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

@AnalyzeClasses(
        packages = "com.shiyu.ai",
        importOptions = {
            ImportOption.DoNotIncludeTests.class,
            ArchitectureImportOptions.DoNotIncludeLegacyPlatformBuilds.class
        })
class ContextBoundaryArchitectureTest {
    @ArchTest
    static final ArchRule DOMAIN_AND_APPLICATION_LAYERS_DO_NOT_READ_THREAD_CONTEXT =
            noClasses()
                    .that()
                    .resideInAnyPackage(
                            "com.shiyu.ai..implementation.application..",
                            "com.shiyu.ai..implementation.domain..")
                    .should()
                    .dependOnClassesThat()
                    .haveFullyQualifiedName("com.shiyu.ai.common.foundation.context.UserContextHolder")
                    .because("ActorContext must enter through an explicit application boundary");

    @ArchTest
    static final ArchRule DOMAIN_AND_PORT_LAYERS_DO_NOT_READ_TENANT_SCOPE =
            noClasses()
                    .that()
                    .resideInAnyPackage(
                            "com.shiyu.ai..implementation.domain..",
                            "com.shiyu.ai..implementation..port..")
                    .should()
                    .dependOnClassesThat()
                    .haveFullyQualifiedName("com.shiyu.ai.kernel.context.TenantScope")
                    .because(
                            "TenantScope is not a domain or port concern; authorized application"
                                    + " orchestration and persistence adapters validate it");

    @ArchTest
    static final ArchRule LEGACY_KNOWLEDGE_DOMAIN_DOES_NOT_READ_THREAD_CONTEXT =
            noClasses()
                    .that()
                    .resideInAPackage("com.shiyu.ai.knowledge..")
                    .should()
                    .dependOnClassesThat()
                    .haveFullyQualifiedName("com.shiyu.ai.common.foundation.context.UserContextHolder")
                    .because("knowledge application services must receive ActorContext explicitly");

    /**
     * 整个 web 层（ai-web 模块的全部子包，以及各实现模块的 web 适配器包）都不得直接读线程上下文；
     * 唯一例外是 HTTP 认证适配器本身。
     *
     * <p>此前这里枚举了 web.agent / web.chat / web.conversation 等十余个子包，但它们在主代码里
     * 并不存在（控制器早已收进各实现模块的 web 包），枚举是失效的旧清单；现在改用包树通配，
     * 当前与未来新增的子包都会自动纳入规则。例外只有一处：UserContextInterceptor 是
     * 写入线程上下文的认证适配器本身。SaInterceptorConfig 曾经也在这里排除（它只有一条
     * 未使用的 UserContextHolder import），该 import 已由 ai-web 侧删除（javap 核实编译后
     * 的 class 不再引用 UserContextHolder），排除随之清理。
     */
    @ArchTest
    static final ArchRule WEB_DOMAIN_ADAPTERS_DO_NOT_READ_THREAD_CONTEXT =
            noClasses()
                    .that()
                    .resideInAnyPackage("com.shiyu.ai.web..", "com.shiyu.ai..implementation.web..")
                    .and()
                    .doNotHaveFullyQualifiedName(
                            "com.shiyu.ai.web.interceptor.UserContextInterceptor")
                    .should()
                    .dependOnClassesThat()
                    .haveFullyQualifiedName("com.shiyu.ai.common.foundation.context.UserContextHolder")
                    .because(
                            "only the HTTP authentication adapter may translate thread context into"
                                    + " ActorContext");

    /**
     * 证明上面这条规则不是空转的：此前漏掉的 interceptor 包确实在扫描范围内，
     * 且排除项是“承重”的——认证适配器本身确实触碰线程上下文，去掉排除规则就会失败。
     */
    @Test
    void webInterceptorPackageIsCoveredByThreadContextRule() {
        JavaClasses webClasses =
                new ClassFileImporter()
                        .withImportOption(new ImportOption.DoNotIncludeTests())
                        .withImportOption(
                                new ArchitectureImportOptions.DoNotIncludeLegacyPlatformBuilds())
                        .importPackages("com.shiyu.ai.web");

        assertTrue(
                webClasses.stream()
                        .anyMatch(
                                javaClass ->
                                        javaClass
                                                .getPackageName()
                                                .equals("com.shiyu.ai.web.interceptor")),
                "the interceptor package must be part of the architecture scan");
        JavaClass interceptor = webClasses.get(UserContextInterceptor.class);
        assertTrue(
                interceptor.getDirectDependenciesFromSelf().stream()
                        .anyMatch(
                                dependency ->
                                        dependency
                                                .getTargetClass()
                                                .getName()
                                                .equals(UserContextHolder.class.getName())),
                "the auth adapter must genuinely touch thread context, so its exclusion is load-bearing");
    }
}
