package com.shiyu.ai.web.config;

import com.shiyu.ai.common.foundation.context.UserContextHolder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.function.Supplier;

/**
 * 审计操作人装配：为持久化审计监听提供当前操作人标识。持久化层不直接读
 * HTTP 线程上下文（架构规则禁止），由 Web 层在此桥接当前用户上下文：
 * 用户名优先（与 create_by 列宽及种子/系统值口径一致），用户名缺失时退到
 * 用户 ID 字符串，无上下文（系统任务、未登录路径）返回 null 由监听填 "unknown"。
 */
@Configuration
public class AuditOperatorConfig {

    /**
     * 审计操作人供应器 Bean，供 MyBatis 审计监听注入。
     *
     * @return 当前操作人标识供应器，无用户上下文时返回 null
     */
    @Bean("auditOperatorSupplier")
    public Supplier<String> auditOperatorSupplier() {
        return () -> {
            String username = UserContextHolder.getUsername();
            if (username != null && !username.isBlank()) {
                return username;
            }
            Long userId = UserContextHolder.getUserId();
            return userId == null ? null : String.valueOf(userId);
        };
    }
}
