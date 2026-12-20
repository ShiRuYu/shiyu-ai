package com.shiyu.ai.conversation.implementation.domain.chat.model;

import java.util.List;

/**
 * 世界书条目：对话中命中关键词时把 content 注入上下文的设定片段，
 * priority 决定多条命中时的注入顺序，tokenBudget 限制单条占用。
 *
 * @param id 条目标识
 * @param keys 触发关键词列表，为 null 时归一为空列表（空则不触发）
 * @param content 注入的设定文本
 * @param priority 优先级，数值口径与排序方向以注入组装处为准
 * @param insertionPosition 插入位置标识（如系统提示前/后）
 * @param tokenBudget 本条 token 预算上限
 * @param enabled 是否启用，停用条目不参与触发
 */
public record LorebookEntry(
        String id,
        List<String> keys,
        String content,
        int priority,
        String insertionPosition,
        int tokenBudget,
        boolean enabled) {
    public LorebookEntry {
        keys = keys == null ? List.of() : List.copyOf(keys);
    }
}
