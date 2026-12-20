package com.shiyu.ai.agent.implementation.runtime.service;

import com.shiyu.ai.agent.contract.runtime.*;

import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;

/**
 * 默认上下文可读策略：fail-closed 校验 accessScope 与查询是否匹配，无法识别的
 * scope 一律拒绝。合法 scope 只有两类：
 *
 * <ul>
 *   <li>来源标签：{@code subject}（ContextItem 未声明 scope 时的默认值，任意命名空间）、
 *       {@code knowledge-access}（知识检索来源，命名空间为空/knowledge/rag）、
 *       {@code tenant-subject}（记忆检索来源，命名空间为空/memory/magma）；标签表示
 *       来源已在查询时按租户与所有者限定范围，本策略再校验标签与命名空间相符。
 *   <li>参数化 scope：{@code tenant:<租户id>} 必填且须与查询租户一致，可选
 *       {@code user:<用户id>}、{@code namespace:<命名空间>} 出现时须与查询一致，
 *       如 {@code tenant:1:user:2}。
 * </ul>
 */
@Component
public class DefaultContextPolicy implements ContextPolicy {
    /**
     * 判断条目是否可读：item、query 非空且 accessScope 为与查询命名空间相符的
     * 来源标签，或租户（及出现时的用户、命名空间）与查询一致的参数化 scope 时放行；
     * 空白、未知标签、未知键、重复键、非数字 id 等一律拒绝，不抛错。
     *
     * @param item 候选上下文条目
     * @param query 本次检索条件，含租户、所有者与命名空间
     * @return 是否放行该条目
     */
    @Override
    public boolean canRead(ContextItem item, ContextQuery query) {
        if (item == null || query == null || item.accessScope() == null) return false;
        String scope = item.accessScope().trim();
        if (scope.isEmpty()) return false;
        return switch (scope) {
            case "subject" -> true;
            case "knowledge-access" -> namespaceMatches(query, "knowledge", "rag");
            case "tenant-subject" -> namespaceMatches(query, "memory", "magma");
            default -> parameterizedMatches(scope, query);
        };
    }

    /** 来源标签的命名空间校验：查询命名空间为空（不限来源）或命中任一允许值时相符。 */
    private static boolean namespaceMatches(ContextQuery query, String... allowed) {
        String namespace = query.namespace();
        if (namespace == null || namespace.isBlank()) return true;
        for (String value : allowed) {
            if (value.equalsIgnoreCase(namespace.trim())) return true;
        }
        return false;
    }

    /** 参数化 scope 校验：冒号分隔的键值对，tenant 必填且匹配，user/namespace 出现时匹配。 */
    private static boolean parameterizedMatches(String scope, ContextQuery query) {
        String[] parts = scope.split(":", -1);
        if (parts.length < 2 || parts.length % 2 != 0) return false;
        Set<String> seen = new HashSet<>();
        boolean tenantMatched = false;
        for (int i = 0; i < parts.length; i += 2) {
            String key = parts[i].trim();
            String value = parts[i + 1].trim();
            if (value.isEmpty() || !seen.add(key)) return false;
            switch (key) {
                case "tenant" -> {
                    if (!idMatches(value, query.tenantId().value())) return false;
                    tenantMatched = true;
                }
                case "user" -> {
                    if (!idMatches(value, query.ownerUserId().value())) return false;
                }
                case "namespace" -> {
                    String namespace = query.namespace();
                    if (namespace == null || !value.equalsIgnoreCase(namespace.trim()))
                        return false;
                }
                default -> {
                    return false;
                }
            }
        }
        return tenantMatched;
    }

    /** id 段校验：须为十进制数字且与查询中的 id 相等，非数字直接拒绝。 */
    private static boolean idMatches(String value, long expected) {
        try {
            return Long.parseLong(value) == expected;
        } catch (NumberFormatException notNumeric) {
            return false;
        }
    }
}
