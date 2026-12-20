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
     * 声明的数据库类型（h2/mysql/postgresql），须与激活 profile 的实际数据源一致，启动时交叉校验。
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
     * 归一 provider 取值：null 或空白回退 h2，其余去首尾空白并转小写；
     * 是否受支持不在此判断，由 {@link #validate()} 负责。
     *
     * @return 规范化后的数据库 provider 名
     */
    public String normalizedProvider() {
        return provider == null || provider.isBlank()
                ? "h2"
                : provider.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 校验规范化后的 provider 在 h2/mysql/postgresql 内，否则抛
     * {@link IllegalArgumentException} 阻止启动。
     */
    public void validate() {
        String normalized = normalizedProvider();
        if (!SUPPORTED.contains(normalized)) {
            throw new IllegalArgumentException(
                    "不支持的数据库 provider: " + provider + "，可用类型: " + SUPPORTED);
        }
    }
}
