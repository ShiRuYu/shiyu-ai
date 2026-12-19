package com.shiyu.ai.conversation.implementation.web.controller;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.conversation.implementation.domain.chat.model.Persona;
import com.shiyu.ai.conversation.implementation.domain.chat.model.PersonaAsset;
import com.shiyu.ai.conversation.implementation.domain.port.ChatProductRepository;

import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

/**
 * 提供 persona 资产的创建、列表、详情和删除端点。
 */
@Tag(name = "Chat Product Assets")
@RestController
@RequestMapping("/api/conversation/chat-products")
public class ChatProductPersonaController extends ChatProductControllerSupport {
    /**
     * 注入 persona 资产仓储。
     */
    public ChatProductPersonaController(ChatProductRepository repository) {
        super(repository);
    }

    /**
     * 为当前租户和用户创建 persona 资产。
     */
    @PostMapping("/personas")
    public Result<PersonaAsset> createPersona(@RequestBody Persona persona) {
        Instant now = Instant.now();
        return Result.success(
                repository.savePersona(
                        new PersonaAsset(id(), tenant(), user(), persona, now, now)));
    }

    /**
     * 列出当前用户的 persona 资产。
     */
    @GetMapping("/personas")
    public Result<List<PersonaAsset>> personas() {
        return Result.success(repository.listPersonas(tenantId(), user()));
    }

    /**
     * 按标识读取当前用户的 persona 资产，不存在时拒绝请求。
     */
    @GetMapping("/personas/{id}")
    public Result<PersonaAsset> persona(@PathVariable String id) {
        return Result.success(
                repository
                        .findPersona(tenantId(), user(), id)
                        .orElseThrow(() -> new IllegalArgumentException("persona not found")));
    }

    /**
     * 删除当前用户的指定 persona 资产。
     */
    @DeleteMapping("/personas/{id}")
    public Result<Void> deletePersona(@PathVariable String id) {
        repository.deletePersona(tenantId(), user(), id);
        return Result.success();
    }
}
