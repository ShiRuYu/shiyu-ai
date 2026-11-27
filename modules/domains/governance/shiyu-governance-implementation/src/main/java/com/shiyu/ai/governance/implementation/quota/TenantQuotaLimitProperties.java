package com.shiyu.ai.governance.implementation.quota;

import lombok.Getter;
import lombok.Setter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 租户级配额限额覆盖配置。
 *
 * <p>key 为租户 id；未配置的租户或未配置的单项回落到全局默认值
 * （{@code shiyu.usage.quota.daily-token-limit} 等）。回落的只是限额数值，
 * 用量池始终按租户独立计量，不存在租户之间共享额度池。
 *
 * <p>示例：{@code shiyu.usage.quota.tenants.7.daily-token-limit=5000}。
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "shiyu.usage.quota")
public class TenantQuotaLimitProperties {

    /** 按租户覆盖的限额，key 为租户 id。 */
    private Map<String, TenantLimit> tenants = new LinkedHashMap<>();

    /** 单个租户的限额覆盖；为空的项回落到全局默认值。 */
    @Getter
    @Setter
    public static class TenantLimit {
        /** 每日 token 上限，0 表示不限。 */
        private Long dailyTokenLimit;
        /** 最大并发预留数，必须大于 0 才生效。 */
        private Integer concurrentLimit;
        /** 每分钟请求上限，0 表示不限。 */
        private Long rpmLimit;
    }
}
