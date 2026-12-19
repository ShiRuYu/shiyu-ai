package com.shiyu.ai.conversation.implementation.web.controller;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.conversation.implementation.domain.chat.model.LorebookAsset;
import com.shiyu.ai.conversation.implementation.domain.chat.model.LorebookEntry;
import com.shiyu.ai.conversation.implementation.domain.port.ChatProductRepository;

import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

/**
 * 提供 lorebook 条目资产的创建、列表、详情和删除端点。
 */
@Tag(name = "Chat Product Assets")
@RestController
@RequestMapping("/api/conversation/chat-products")
public class ChatProductLorebookController extends ChatProductControllerSupport {
    /**
     * 注入 lorebook 条目资产仓储。
     */
    public ChatProductLorebookController(ChatProductRepository repository) {
        super(repository);
    }

    /**
     * 为当前租户和用户创建 lorebook 条目资产。
     */
    @PostMapping("/lorebooks")
    public Result<LorebookAsset> createLorebook(@RequestBody LorebookEntry entry) {
        Instant now = Instant.now();
        return Result.success(
                repository.saveLorebook(
                        new LorebookAsset(id(), tenant(), user(), entry, now, now)));
    }

    /**
     * 列出当前用户的 lorebook 条目资产。
     */
    @GetMapping("/lorebooks")
    public Result<List<LorebookAsset>> lorebooks() {
        return Result.success(repository.listLorebooks(tenantId(), user()));
    }

    /**
     * 按标识读取当前用户的 lorebook 条目资产，不存在时拒绝请求。
     */
    @GetMapping("/lorebooks/{id}")
    public Result<LorebookAsset> lorebook(@PathVariable String id) {
        return Result.success(
                repository
                        .findLorebook(tenantId(), user(), id)
                        .orElseThrow(
                                () -> new IllegalArgumentException("lorebook entry not found")));
    }

    /**
     * 删除当前用户的指定 lorebook 条目资产。
     */
    @DeleteMapping("/lorebooks/{id}")
    public Result<Void> deleteLorebook(@PathVariable String id) {
        repository.deleteLorebook(tenantId(), user(), id);
        return Result.success();
    }
}
