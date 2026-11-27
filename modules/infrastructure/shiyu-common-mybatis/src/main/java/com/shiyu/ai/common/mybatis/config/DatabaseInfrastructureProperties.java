package com.shiyu.ai.common.mybatis.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import jakarta.annotation.PostConstruct;

import lombok.Getter;
import lombok.Setter;

import java.util.Locale;
import java.util.Set;

/**
 * 数据库 provider 声明（{@code shiyu.infrastructure.database.provider}）。
 *
 * <p>注意：本属性只是“声明当前在用的数据库”，并不决定装配。真正的数据源切换由激活的 Spring
 * profile 决定（{@code application-<profile>.yml} 里的 {@code mybatis-flex.datasource.agent}
 * 配置块）；启动时 composition 的 DatabaseInitializer 会拿本属性与数据源的实际产品名交叉校验，不一致
 * 直接拒绝启动。所以改数据库时 profile 与本属性必须一起改，只改其中一处会在启动时报错，而不是静默生效。
 */
@ConfigurationProperties(prefix = "shiyu.infrastructure.database")
@Getter
@Setter
public class DatabaseInfrastructureProperties {

    private static final Set<String> SUPPORTED = Set.of("h2", "mysql", "postgresql");

    /**
     * 提供者，表示当前对象中的对应属性。
     */
    private String provider = "h2";

    /**
     * Bean 创建时即校验 provider 取值，非法值在启动早期就失败，而不是等到初始化数据库时才暴露。
     */
    @PostConstruct
    public void validateOnStartup() {
        validate();
    }

    /**
     * 执行 数据库 Infrastructure 相关业务数据，并返回处理结果。
     *
     * @return 返回 数据库 Infrastructure 相关操作生成的结果数据。
     */
    public String normalizedProvider() {
        return provider == null || provider.isBlank()
                ? "h2"
                : provider.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * {@code validate} 校验当前操作的输入或状态是否满足约束。
     */
    public void validate() {
        String normalized = normalizedProvider();
        if (!SUPPORTED.contains(normalized)) {
            throw new IllegalArgumentException(
                    "不支持的数据库 provider: " + provider + "，可用类型: " + SUPPORTED);
        }
    }
}
