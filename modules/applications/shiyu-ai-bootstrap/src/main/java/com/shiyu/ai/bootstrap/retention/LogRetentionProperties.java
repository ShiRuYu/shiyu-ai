package com.shiyu.ai.bootstrap.retention;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 历史日志保留配置（shiyu.retention.logs）：定时清理开关、文件最长保留天数与总量上限，
 * 默认值分别为开、30 天、2 GiB。
 */
@Data
@Component
@ConfigurationProperties(prefix = "shiyu.retention.logs")
public class LogRetentionProperties {

    /**
     * 是否启用定时清理；关闭后 LogRetentionService 不删任何文件。
     */
    private boolean enabled = true;
    /**
     * 历史日志最长保留天数（按最后修改时间），清理时至少按 1 天计。
     */
    private int maxAgeDays = 30;
    /**
     * 历史日志总量上限（字节）；超限时从最旧文件开始删除。
     */
    private long maxTotalBytes = 2L * 1024 * 1024 * 1024;
}
