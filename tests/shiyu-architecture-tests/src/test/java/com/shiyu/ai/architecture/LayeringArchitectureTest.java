package com.shiyu.ai.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import org.mapstruct.Mapper;

/**
 * 分层依赖规则：domain / contract / implementation / web / kernel 各层的依赖方向。
 *
 * <p>每条规则都先在当前代码上验证通过才收录。domain 层不依赖 web 适配器与持久化
 * 的两条规则收录时排除了 MapStruct 生成的 mapper：domain.model 包内共有 172 个
 * 生成文件（87 个 mapper 接口 + 85 个 *MapperImpl 实现类），全部来自
 * AutoMapper/MapStruct 注解处理器；手写 domain 代码对这两条规则零违反。
 *
 * <p>排除不用 {@code @Generated}：MapStruct 生成类用的
 * {@code javax.annotation.processing.Generated} 是 SOURCE 留存，javac 编译后不进
 * class 文件（javap 核实：编译后的 *MapperImpl 不含任何注解），ArchUnit 基于字
 * 节码分析，无法用它识别生成类。实际用的标记是 {@code org.mapstruct.Mapper}：
 * CLASS 留存，存在于字节码的 RuntimeInvisibleAnnotations 中（javap 核实），87 个
 * 生成接口全部带有它；实现类则通过“实现了一个 @Mapper 接口”识别。核实：源码里
 * 零手写 @Mapper、domain 包内零手写 *Mapper* 类，所以该排除只覆盖生成代码。
 *
 * <p>生成代码本身不进 git（源码里 0 个 mapper），但会编译进 jar：字节码上的耦合
 * 是真实的，只是纯机械的 BO↔DTO/DO 转换胶水，不含业务逻辑；这两条规则现在守
 * 住的是手写 domain 代码。
 */
@AnalyzeClasses(
        packages = "com.shiyu.ai",
        importOptions = {
            ImportOption.DoNotIncludeTests.class,
            ArchitectureImportOptions.DoNotIncludeLegacyPlatformBuilds.class
        })
class LayeringArchitectureTest {
    /**
     * 生成的 MapStruct mapper 接口本身（@Mapper 注解在字节码中可见，见类上 Javadoc）。
     * 实现类不带注解，用 {@link #DOMAIN_DOES_NOT_DEPEND_ON_WEB_ADAPTERS} 等规则里的
     * {@code doNotImplement} 子句排除。
     */
    private static final DescribedPredicate<JavaClass> ANNOTATED_WITH_MAPPER =
            new DescribedPredicate<JavaClass>("annotated with @Mapper") {
                @Override
                public boolean test(JavaClass input) {
                    return input.isAnnotatedWith(Mapper.class);
                }
            };

    @ArchTest
    static final ArchRule DOMAIN_DOES_NOT_DEPEND_ON_WEB_ADAPTERS =
            noClasses()
                    .that()
                    .resideInAPackage("com.shiyu.ai..implementation.domain..")
                    .and()
                    .areNotAnnotatedWith(Mapper.class)
                    .and()
                    .doNotImplement(ANNOTATED_WITH_MAPPER)
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("com.shiyu.ai..web..")
                    .because(
                            "domain logic must not depend on web adapters, own module or otherwise;"
                                    + " the web edge translates inward, not the reverse");

    @ArchTest
    static final ArchRule DOMAIN_DOES_NOT_DEPEND_ON_PERSISTENCE =
            noClasses()
                    .that()
                    .resideInAPackage("com.shiyu.ai..implementation.domain..")
                    .and()
                    .areNotAnnotatedWith(Mapper.class)
                    .and()
                    .doNotImplement(ANNOTATED_WITH_MAPPER)
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("com.shiyu.ai..persistence..")
                    .because(
                            "domain logic must not depend on persistence adapters;"
                                    + " repositories behind ports own the mapping to data objects");

    @ArchTest
    static final ArchRule DOMAIN_LAYER_DOES_NOT_DEPEND_ON_WEB =
            noClasses()
                    .that()
                    .resideInAPackage("com.shiyu.ai..implementation.domain..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("com.shiyu.ai.web..")
                    .because("domain logic must not know the HTTP edge; web adapters translate inward");

    @ArchTest
    static final ArchRule CONTRACTS_DO_NOT_DEPEND_ON_IMPLEMENTATIONS =
            noClasses()
                    .that()
                    .resideInAPackage("com.shiyu.ai..contract..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("com.shiyu.ai..implementation..")
                    .because("contracts are the stable boundary implementations depend on, not the reverse");

    @ArchTest
    static final ArchRule CONTRACTS_DO_NOT_DEPEND_ON_WEB =
            noClasses()
                    .that()
                    .resideInAPackage("com.shiyu.ai..contract..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("com.shiyu.ai.web..")
                    .because("contracts must stay usable without the HTTP edge");

    @ArchTest
    static final ArchRule IMPLEMENTATIONS_DO_NOT_DEPEND_ON_APPLICATION_LAYER =
            noClasses()
                    .that()
                    .resideInAPackage("com.shiyu.ai..implementation..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage("com.shiyu.ai.composition..", "com.shiyu.ai.bootstrap..")
                    .because("domain implementations must not depend on the composition root or bootstrap");

    @ArchTest
    static final ArchRule WEB_LAYER_DOES_NOT_REACH_INTERNAL_IMPLEMENTATION_LAYERS =
            noClasses()
                    .that()
                    .resideInAPackage("com.shiyu.ai.web..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "com.shiyu.ai..implementation.domain..",
                            "com.shiyu.ai..implementation.persistence..",
                            "com.shiyu.ai..implementation.infrastructure..")
                    .because(
                            "the web edge may only use contracts and the public surface of"
                                    + " implementations (api, application, port, service), never"
                                    + " internal domain, persistence or infrastructure classes");

    @ArchTest
    static final ArchRule KERNEL_HAS_NO_UPWARD_DEPENDENCIES =
            classes()
                    .that()
                    .resideInAPackage("com.shiyu.ai.kernel..")
                    .should()
                    .onlyDependOnClassesThat()
                    .resideInAnyPackage("com.shiyu.ai.kernel..", "java..")
                    .because("the shared kernel is the bottom layer and depends on nothing but the JDK");
}
