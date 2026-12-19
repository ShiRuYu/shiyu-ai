package com.shiyu.ai.conversation.implementation.web.controller;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.conversation.implementation.domain.chat.codec.CharacterCardCodec;
import com.shiyu.ai.conversation.implementation.domain.chat.model.CharacterAsset;
import com.shiyu.ai.conversation.implementation.domain.chat.model.CharacterCardV2;
import com.shiyu.ai.conversation.implementation.domain.port.ChatProductRepository;
import com.shiyu.ai.conversation.implementation.web.support.imports.CharacterImportPreviewStore;
import com.shiyu.ai.kernel.context.TenantId;

import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.List;

/**
 * 提供角色资产的创建、查询、删除、导入预览、导入和 PNG 导出端点。
 */
@Tag(name = "Chat Product Assets")
@RestController
@RequestMapping("/api/conversation/chat-products")
public class ChatProductCharacterController extends ChatProductControllerSupport {
    /** 角色卡导入预览令牌的签发与消费存储。 */
    private final CharacterImportPreviewStore characterImportPreviews;

    /**
     * 注入角色资产仓储和导入预览存储。
     */
    public ChatProductCharacterController(
            ChatProductRepository repository,
            CharacterImportPreviewStore characterImportPreviews) {
        super(repository);
        this.characterImportPreviews = characterImportPreviews;
    }

    /**
     * 校验角色卡名称后，为当前租户和用户创建角色资产。
     */
    @PostMapping("/characters")
    public Result<CharacterAsset> createCharacter(@RequestBody CharacterRequest request) {
        if (request == null
                || request.card == null
                || request.card.name() == null
                || request.card.name().isBlank())
            throw new IllegalArgumentException("character card name is required");
        Instant now = Instant.now();
        return Result.success(
                repository.saveCharacter(
                        new CharacterAsset(
                                id(),
                                tenant(),
                                user(),
                                request.card,
                                request.visibility,
                                now,
                                now)));
    }

    /**
     * 列出当前用户可访问的角色资产。
     */
    @GetMapping("/characters")
    public Result<List<CharacterAsset>> characters() {
        return Result.success(repository.listCharacters(tenantId(), user()));
    }

    /**
     * 按标识读取当前用户可访问的角色资产，不存在时拒绝请求。
     */
    @GetMapping("/characters/{id}")
    public Result<CharacterAsset> character(@PathVariable String id) {
        return Result.success(
                repository
                        .findCharacterForAccess(tenantId(), user(), id)
                        .orElseThrow(() -> new IllegalArgumentException("character not found")));
    }

    /**
     * 删除当前用户拥有的指定角色资产。
     */
    @DeleteMapping("/characters/{id}")
    public Result<Void> deleteCharacter(@PathVariable String id) {
        repository.deleteCharacter(tenantId(), user(), id);
        return Result.success();
    }

    /**
     * 解析上传的 JSON 或 PNG 角色卡并签发一次性导入预览令牌。
     */
    @PostMapping(
            value = "/characters/import/preview",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<CharacterImportPreviewStore.Preview> previewCharacterImport(
            @RequestPart("file") MultipartFile file) throws Exception {
        byte[] original = file.getBytes();
        CharacterCardV2 card =
                file.getOriginalFilename() != null
                                && file.getOriginalFilename().toLowerCase().endsWith(".png")
                        ? CharacterCardCodec.fromPng(original)
                        : CharacterCardCodec.fromJson(
                                new String(original, java.nio.charset.StandardCharsets.UTF_8));
        return Result.success(
                characterImportPreviews.issue(
                        new TenantId(tenant()),
                        user(),
                        original,
                        file.getOriginalFilename(),
                        card));
    }

    /**
     * 校验导入预览令牌后保存角色卡，PNG 原图随资产一并保留。
     */
    @PostMapping(value = "/characters/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<CharacterAsset> importCharacter(
            @RequestPart("file") MultipartFile file, @RequestParam String previewToken)
            throws Exception {
        byte[] original = file.getBytes();
        CharacterCardV2 card =
                characterImportPreviews.consume(
                        new TenantId(tenant()),
                        user(),
                        previewToken,
                        original,
                        file.getOriginalFilename());
        Instant now = Instant.now();
        return Result.success(
                repository.saveCharacter(
                        new CharacterAsset(
                                id(),
                                tenant(),
                                user(),
                                card,
                                "PRIVATE",
                                file.getOriginalFilename() != null
                                                && file.getOriginalFilename()
                                                        .toLowerCase()
                                                        .endsWith(".png")
                                        ? original
                                        : null,
                                now,
                                now)));
    }

    /**
     * 导出指定角色资产的 PNG；没有原图时用角色卡重新生成。
     */
    @GetMapping(value = "/characters/{id}/png", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> exportCharacter(@PathVariable String id) throws Exception {
        CharacterAsset asset =
                repository
                        .findCharacterForAccess(tenantId(), user(), id)
                        .orElseThrow(() -> new IllegalArgumentException("character not found"));
        byte[] png =
                asset.pngData() == null
                        ? CharacterCardCodec.toPng(
                                asset.card(),
                                new java.awt.image.BufferedImage(
                                        1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB))
                        : asset.pngData();
        return ResponseEntity.ok(png);
    }

    /**
     * 创建角色资产时提交的角色卡与可见性。
     */
    @lombok.Getter
    @lombok.Setter
    public static class CharacterRequest {
        public CharacterCardV2 card;
        public String visibility = "PRIVATE";
    }
}
