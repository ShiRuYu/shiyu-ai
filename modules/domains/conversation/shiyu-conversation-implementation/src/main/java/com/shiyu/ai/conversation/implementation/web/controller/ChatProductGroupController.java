package com.shiyu.ai.conversation.implementation.web.controller;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.implementation.application.ConversationService;
import com.shiyu.ai.conversation.implementation.application.GenerationRunner;
import com.shiyu.ai.conversation.implementation.domain.chat.model.GroupChat;
import com.shiyu.ai.conversation.implementation.domain.chat.model.GroupChatAsset;
import com.shiyu.ai.conversation.implementation.domain.chat.model.SpeakerPolicy;
import com.shiyu.ai.conversation.implementation.domain.chat.service.GroupTurnPlanner;
import com.shiyu.ai.conversation.implementation.domain.model.Conversation;
import com.shiyu.ai.conversation.implementation.domain.port.ChatProductRepository;
import com.shiyu.ai.conversation.implementation.domain.port.ConversationRepository;
import com.shiyu.ai.conversation.implementation.domain.port.GenerationRepository;
import com.shiyu.ai.kernel.context.TenantId;

import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

/**
 * 提供群聊资产管理、下一发言者规划和单轮生成启动端点。
 */
@Tag(name = "Chat Product Assets")
@RestController
@RequestMapping("/api/conversation/chat-products")
public class ChatProductGroupController extends ChatProductControllerSupport {
    /** 群聊轮次所属会话的查询仓储。 */
    private final ConversationRepository conversations;

    /** 创建群聊消息生成并处理准入拒绝回滚的会话服务。 */
    private final ConversationService conversationService;

    /** 启动已创建群聊生成的运行器。 */
    private final GenerationRunner generationRunner;

    /** 查询群聊会话既有生成和运行状态的仓储。 */
    private final GenerationRepository generationRepository;

    /**
     * 注入群聊资产、会话、生成仓储及生成启动所需的协作组件。
     */
    public ChatProductGroupController(
            ChatProductRepository repository,
            ConversationRepository conversations,
            ConversationService conversationService,
            GenerationRunner generationRunner,
            GenerationRepository generationRepository) {
        super(repository);
        this.conversations = conversations;
        this.conversationService = conversationService;
        this.generationRunner = generationRunner;
        this.generationRepository = generationRepository;
    }

    /**
     * 为当前租户和用户创建群聊资产。
     */
    @PostMapping("/groups")
    public Result<GroupChatAsset> createGroup(@RequestBody GroupRequest request) {
        Instant now = Instant.now();
        GroupChat group =
                new GroupChat(
                        id(),
                        request.name,
                        request.participants,
                        request.speakerPolicy,
                        request.maxTurns,
                        request.tokenBudget);
        return Result.success(
                repository.saveGroup(
                        new GroupChatAsset(group.id(), tenant(), user(), group, now, now)));
    }

    /**
     * 列出当前用户的群聊资产。
     */
    @GetMapping("/groups")
    public Result<List<GroupChatAsset>> groups() {
        return Result.success(repository.listGroups(tenantId(), user()));
    }

    /**
     * 按标识读取当前用户的群聊资产，不存在时拒绝请求。
     */
    @GetMapping("/groups/{id}")
    public Result<GroupChatAsset> group(@PathVariable String id) {
        return Result.success(
                repository
                        .findGroup(tenantId(), user(), id)
                        .orElseThrow(() -> new IllegalArgumentException("group not found")));
    }

    /**
     * 删除当前用户的指定群聊资产。
     */
    @DeleteMapping("/groups/{id}")
    public Result<Void> deleteGroup(@PathVariable String id) {
        repository.deleteGroup(tenantId(), user(), id);
        return Result.success();
    }

    /**
     * 根据已完成发言、指定发言者和已消耗 token 规划下一位群聊发言者。
     */
    @PostMapping("/groups/{id}/next-speaker")
    public Result<GroupTurnPlanner.TurnDecision> nextSpeaker(
            @PathVariable String id, @RequestBody(required = false) TurnRequest request) {
        GroupChatAsset asset =
                repository
                        .findGroup(tenantId(), user(), id)
                        .orElseThrow(() -> new IllegalArgumentException("group not found"));
        TurnRequest input = request == null ? new TurnRequest() : request;
        return Result.success(
                GroupTurnPlanner.next(
                        asset.group(),
                        input.completedSpeakerIds,
                        input.requestedSpeakerId,
                        input.consumedTokens));
    }

    /**
     * 校验群聊与会话后规划发言者，并为该发言者创建和启动一轮生成。
     */
    @PostMapping("/groups/{id}/turn")
    public Result<GroupTurnRun> runTurn(
            @PathVariable String id, @RequestBody TurnRunRequest request) {
        if (request == null || request.conversationId == null || request.conversationId.isBlank()) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                    "conversationId is required");
        }
        if (request.content == null || request.content.isBlank()) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                    "content is required");
        }
        GroupChatAsset asset =
                repository
                        .findGroup(tenantId(), user(), id)
                        .orElseThrow(() -> new IllegalArgumentException("group not found"));
        Conversation conversation =
                conversations
                        .findConversation(
                                request.conversationId,
                                new com.shiyu.ai.kernel.context.TenantId(tenant()),
                                user())
                        .orElseThrow(() -> new IllegalArgumentException("conversation not found"));
        if (generationRepository.hasRunningConversation(
                request.conversationId, new com.shiyu.ai.kernel.context.TenantId(tenant()), user())) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT,
                    "a group turn is already running");
        }
        List<com.shiyu.ai.conversation.contract.model.GenerationRun> priorRuns =
                generationRepository.listConversation(
                        request.conversationId,
                        new com.shiyu.ai.kernel.context.TenantId(tenant()),
                        user(),
                        1000);
        List<String> completedSpeakers =
                priorRuns.stream()
                        .filter(
                                run ->
                                        run.status()
                                                        == com.shiyu.ai.conversation.contract.model
                                                                .GenerationStatus.COMPLETED
                                                && run.speakerId() != null)
                        .map(com.shiyu.ai.conversation.contract.model.GenerationRun::speakerId)
                        .toList();
        int consumedTokens =
                priorRuns.stream()
                        .filter(
                                run ->
                                        run.status()
                                                        == com.shiyu.ai.conversation.contract.model
                                                                .GenerationStatus.COMPLETED
                                                && run.speakerId() != null)
                        .mapToLong(
                                com.shiyu.ai.conversation.contract.model.GenerationRun
                                        ::completionTokens)
                        .mapToInt(value -> (int) Math.min(Integer.MAX_VALUE, Math.max(0, value)))
                        .sum();
        GroupTurnPlanner.TurnDecision decision =
                GroupTurnPlanner.next(
                        asset.group(),
                        completedSpeakers,
                        request.requestedSpeakerId,
                        consumedTokens);
        if (decision.exhausted()) return Result.success(new GroupTurnRun(decision, null, null));

        String platform =
                request.platform == null || request.platform.isBlank()
                        ? conversation.platform()
                        : request.platform;
        String model =
                request.model == null || request.model.isBlank()
                        ? conversation.model()
                        : request.model;
        if (platform == null || platform.isBlank() || model == null || model.isBlank()) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                    "platform and model are required");
        }
        GenerationRun run;
        String previousLeaf = conversation.activeLeafMessageId();
        try {
            run =
                    conversationService.createMessageGeneration(
                            conversation,
                            request.content,
                            platform,
                            model,
                            null,
                            "group.turn:" + request.conversationId,
                            null,
                            null,
                            id(),
                            id(),
                            decision.participant().id());
        } catch (IllegalStateException ex) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, ex.getMessage(), ex);
        }
        try {
            generationRunner.start(run, new TenantId(tenant()), user());
        } catch (
                com.shiyu.ai.conversation.implementation.application.GenerationAdmissionException
                        denied) {
            conversationService.rollbackRejectedGeneration(
                    run, new TenantId(tenant()), user(), true, true, previousLeaf,
                    "group.turn:" + request.conversationId, null);
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,
                    denied.errorCode(),
                    denied);
        }
        return Result.success(new GroupTurnRun(decision, run.id(), run.speakerId()));
    }

    /**
     * 创建群聊时提交的名称、参与者、发言策略和轮次及 token 预算。
     */
    @lombok.Getter
    @lombok.Setter
    public static class GroupRequest {
        public String name;
        public List<GroupChat.Participant> participants;
        public SpeakerPolicy speakerPolicy = SpeakerPolicy.MANUAL;
        public int maxTurns = 20;
        public int tokenBudget = 4000;
    }

    /**
     * 规划下一位发言者时提交的已完成发言、指定发言者和已消耗 token。
     */
    @lombok.Getter
    @lombok.Setter
    public static class TurnRequest {
        public List<String> completedSpeakerIds = List.of();
        public String requestedSpeakerId;
        public int consumedTokens;
    }

    /**
     * 运行群聊一轮时提交的会话、内容、可选模型平台和发言规划输入。
     */
    @lombok.Getter
    @lombok.Setter
    public static class TurnRunRequest {
        public String conversationId;
        public String content;
        public String platform;
        public String model;
        public List<String> completedSpeakerIds = List.of();
        public String requestedSpeakerId;
        public int consumedTokens;
    }

    /**
     * 群聊一轮的发言决策，以及已启动生成的标识和发言者标识。
     */
    public record GroupTurnRun(
            GroupTurnPlanner.TurnDecision decision, String generationId, String speakerId) {}
}
