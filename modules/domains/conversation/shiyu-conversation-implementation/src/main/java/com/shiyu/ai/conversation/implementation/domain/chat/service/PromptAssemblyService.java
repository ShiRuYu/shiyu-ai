package com.shiyu.ai.conversation.implementation.domain.chat.service;

import com.shiyu.ai.conversation.implementation.domain.chat.model.LorebookEntry;

import com.shiyu.ai.conversation.implementation.domain.chat.model.CharacterCardV2;

import com.shiyu.ai.conversation.implementation.domain.chat.model.Persona;

import com.shiyu.ai.conversation.implementation.domain.model.ContentPart;
import com.shiyu.ai.common.foundation.utils.TokenEstimator;
import com.shiyu.ai.conversation.implementation.domain.model.ConversationMessage;
import com.shiyu.ai.conversation.implementation.domain.model.MessageRole;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 按固定层序拼装角色扮演提示词：平台安全、会话 system、角色卡、用户人设、世界书、
 * 记忆（magma）、历史、当前消息；空层跳过，世界书只取启用条目并按优先级降序。
 */
@Service
public class PromptAssemblyService {
    /**
     * 按层序拼装提示词，世界书启用条目全部拼入（不做关键词过滤与预算截断）。
     *
     * @param platformSafety 平台安全层消息，可为空
     * @param conversationSystem 会话级 system 消息，可为空
     * @param character 角色卡，拼为一条 system 消息（名/描述/systemPrompt），可为空
     * @param persona 用户人设，拼为一条 system 消息（名/身份/语气），可为空
     * @param lorebook 世界书条目，仅启用者按优先级降序拼入，可为空
     * @param magma 记忆层消息，可为空
     * @param history 历史消息，可为空
     * @param current 当前用户消息，置于末尾，可为空
     * @return 按层序拼装的不可变消息序列
     */
    public List<ConversationMessage> assemble(
            List<ConversationMessage> platformSafety,
            List<ConversationMessage> conversationSystem,
            CharacterCardV2 character,
            Persona persona,
            List<LorebookEntry> lorebook,
            List<ConversationMessage> magma,
            List<ConversationMessage> history,
            ConversationMessage current) {
        List<ConversationMessage> result = new ArrayList<>();
        result.addAll(platformSafety == null ? List.of() : platformSafety);
        result.addAll(conversationSystem == null ? List.of() : conversationSystem);
        if (character != null)
            result.add(
                    system(
                            "character",
                            character.name()
                                    + "\n"
                                    + character.description()
                                    + "\n"
                                    + character.systemPrompt()));
        if (persona != null)
            result.add(
                    system(
                            "persona",
                            persona.name() + "\n" + persona.identity() + "\n" + persona.tone()));
        if (lorebook != null)
            lorebook.stream()
                    .filter(LorebookEntry::enabled)
                    .sorted(java.util.Comparator.comparingInt(LorebookEntry::priority).reversed())
                    .forEach(e -> result.add(system("lorebook", e.content())));
        result.addAll(magma == null ? List.of() : magma);
        result.addAll(history == null ? List.of() : history);
        if (current != null) result.add(current);
        return List.copyOf(result);
    }

    /**
     * 按层序拼装提示词，世界书先按关键词命中过滤、再在 token 预算内按优先级降序取舍：
     * 条目按 TokenEstimator 口径估算并受条目自身预算封顶，超预算条目跳过（不阻断后续条目），
     * 内容超条目预算时截断。query 为空或条目无关键词时视为命中。
     *
     * @param platformSafety 平台安全层消息，可为空
     * @param conversationSystem 会话级 system 消息，可为空
     * @param character 角色卡，拼为一条 system 消息（名/描述/systemPrompt），可为空
     * @param persona 用户人设，拼为一条 system 消息（名/身份/语气），可为空
     * @param lorebook 世界书条目，仅启用且命中关键词者在预算内拼入，可为空
     * @param magma 记忆层消息，可为空
     * @param history 历史消息，可为空
     * @param current 当前用户消息，置于末尾，可为空
     * @param query 关键词匹配文本（通常为当前用户输入），可为空表示不过滤
     * @param lorebookTokenBudget 世界书层 token 总预算，负值按 0 处理
     * @return 按层序拼装的不可变消息序列
     */
    public List<ConversationMessage> assemble(
            List<ConversationMessage> platformSafety,
            List<ConversationMessage> conversationSystem,
            CharacterCardV2 character,
            Persona persona,
            List<LorebookEntry> lorebook,
            List<ConversationMessage> magma,
            List<ConversationMessage> history,
            ConversationMessage current,
            String query,
            int lorebookTokenBudget) {
        List<LorebookEntry> selected =
                (lorebook == null ? List.<LorebookEntry>of() : lorebook)
                        .stream()
                                .filter(LorebookEntry::enabled)
                                .filter(
                                        entry ->
                                                query == null
                                                        || query.isBlank()
                                                        || entry.keys().isEmpty()
                                                        || entry.keys().stream()
                                                                .anyMatch(
                                                                        key ->
                                                                                query.toLowerCase(
                                                                                                java
                                                                                                        .util
                                                                                                        .Locale
                                                                                                        .ROOT)
                                                                                        .contains(
                                                                                                key
                                                                                                        .toLowerCase(
                                                                                                                java
                                                                                                                        .util
                                                                                                                        .Locale
                                                                                                                        .ROOT))))
                                .sorted(
                                        java.util.Comparator.comparingInt(LorebookEntry::priority)
                                                .reversed())
                                .toList();
        List<LorebookEntry> withinBudget = new ArrayList<>();
        int used = 0;
        int budget = Math.max(0, lorebookTokenBudget);
        for (LorebookEntry entry : selected) {
            int estimate = Math.max(1, TokenEstimator.estimateTokens(entry.content()));
            int cap = entry.tokenBudget() > 0 ? Math.min(entry.tokenBudget(), estimate) : estimate;
            if (used + cap > budget) continue;
            String content = entry.content() == null ? "" : entry.content();
            if (entry.tokenBudget() > 0) {
                content = TokenEstimator.truncateToTokenBudget(content, entry.tokenBudget());
            }
            withinBudget.add(
                    new LorebookEntry(
                            entry.id(),
                            entry.keys(),
                            content,
                            entry.priority(),
                            entry.insertionPosition(),
                            entry.tokenBudget(),
                            entry.enabled()));
            used += cap;
        }
        return assemble(
                platformSafety,
                conversationSystem,
                character,
                persona,
                withinBudget,
                magma,
                history,
                current);
    }

    private ConversationMessage system(String source, String text) {
        return new ConversationMessage(
                source,
                "prompt-preview",
                null,
                null,
                MessageRole.SYSTEM,
                List.of(ContentPart.text(text)),
                java.util.Map.of(),
                com.shiyu.ai.conversation.implementation.domain.model.MessageStatus.COMPLETED,
                0,
                null,
                java.time.Instant.now(),
                java.time.Instant.now());
    }
}
