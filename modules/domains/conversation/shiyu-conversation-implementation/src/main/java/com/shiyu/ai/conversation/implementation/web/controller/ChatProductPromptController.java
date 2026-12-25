package com.shiyu.ai.conversation.implementation.web.controller;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.utils.TokenEstimator;
import com.shiyu.ai.conversation.implementation.domain.chat.model.PromptTemplateVersion;
import com.shiyu.ai.conversation.implementation.domain.port.ChatProductRepository;

import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

/**
 * 提供提示词模板版本的创建、查询、发布、比较、预览和测试端点。
 */
@Tag(name = "Chat Product Assets")
@RestController
@RequestMapping("/api/conversation/chat-products")
public class ChatProductPromptController extends ChatProductControllerSupport {
    /**
     * 注入提示词模板版本仓储。
     */
    public ChatProductPromptController(ChatProductRepository repository) {
        super(repository);
    }

    /**
     * 校验模板标识、版本唯一性和变量声明后保存提示词版本。
     */
    @PostMapping("/prompt-studio/templates")
    public Result<PromptTemplateVersion> createPrompt(@RequestBody PromptRequest request) {
        if (request == null
                || request.templateId == null
                || request.templateId.isBlank()
                || request.body == null)
            throw new IllegalArgumentException("templateId and body are required");
        List<PromptTemplateVersion> revisions =
                repository.listPrompts(tenantId(), user(), request.templateId);
        if (revisions.stream().anyMatch(v -> v.version() == request.version))
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, "prompt version already exists");
        validateVariables(request.body, request.variableSchema);
        PromptTemplateVersion version =
                new PromptTemplateVersion(
                        id(),
                        request.templateId,
                        request.version,
                        request.status,
                        request.body,
                        request.variableSchema,
                        request.testCases,
                        Instant.now(),
                        "PUBLISHED".equals(request.status) ? Instant.now() : null);
        return Result.success(repository.savePrompt(version, tenantId(), user()));
    }

    /**
     * 按可选模板标识列出当前用户的提示词版本。
     */
    @GetMapping("/prompt-studio/templates")
    public Result<List<PromptTemplateVersion>> prompts(
            @RequestParam(required = false) String templateId) {
        return Result.success(repository.listPrompts(tenantId(), user(), templateId));
    }

    /**
     * 把指定草稿版本复制为新的已发布提示词版本。
     */
    @PostMapping("/prompt-studio/templates/{templateId}/publish")
    public Result<PromptTemplateVersion> publishPrompt(
            @PathVariable String templateId, @RequestBody PublishRequest request) {
        if (request == null || request.version < 1)
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                    "draft version is required");
        PromptTemplateVersion draft =
                repository.listPrompts(tenantId(), user(), templateId).stream()
                        .filter(v -> v.version() == request.version && "DRAFT".equals(v.status()))
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new IllegalArgumentException(
                                                "draft prompt version not found"));
        int nextVersion =
                repository.listPrompts(tenantId(), user(), templateId).stream()
                                .mapToInt(PromptTemplateVersion::version)
                                .max()
                                .orElse(0)
                        + 1;
        PromptTemplateVersion published =
                new PromptTemplateVersion(
                        id(),
                        templateId,
                        nextVersion,
                        "PUBLISHED",
                        draft.body(),
                        draft.variableSchema(),
                        draft.testCases(),
                        Instant.now(),
                        Instant.now());
        return Result.success(repository.savePrompt(published, tenantId(), user()));
    }

    /**
     * 逐行比较同一提示词模板的两个版本并返回增删行。
     */
    @PostMapping("/prompt-studio/templates/{templateId}/diff")
    public Result<PromptDiff> diffPrompt(
            @PathVariable String templateId, @RequestBody DiffRequest request) {
        if (request == null || request.fromVersion < 1 || request.toVersion < 1)
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                    "prompt versions are required");
        List<PromptTemplateVersion> revisions =
                repository.listPrompts(tenantId(), user(), templateId);
        PromptTemplateVersion from =
                revisions.stream()
                        .filter(v -> v.version() == request.fromVersion)
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new IllegalArgumentException(
                                                "source prompt version not found"));
        PromptTemplateVersion to =
                revisions.stream()
                        .filter(v -> v.version() == request.toVersion)
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new IllegalArgumentException(
                                                "target prompt version not found"));
        List<String> before = List.of(from.body().split("\\R", -1));
        List<String> after = List.of(to.body().split("\\R", -1));
        List<String> changes = new java.util.ArrayList<>();
        int max = Math.max(before.size(), after.size());
        for (int i = 0; i < max; i++) {
            String oldLine = i < before.size() ? before.get(i) : null;
            String newLine = i < after.size() ? after.get(i) : null;
            if (!java.util.Objects.equals(oldLine, newLine)) {
                if (oldLine != null) changes.add("- " + oldLine);
                if (newLine != null) changes.add("+ " + newLine);
            }
        }
        return Result.success(new PromptDiff(templateId, from.version(), to.version(), changes));
    }

    /**
     * 用请求变量渲染提示词正文，并返回变量名和粗略 token 数。
     */
    @PostMapping("/prompt-studio/preview")
    public Result<PromptPreview> preview(@RequestBody PromptPreviewRequest request) {
        String rendered = request.body == null ? "" : request.body;
        if (request.variables != null)
            for (var entry : request.variables.entrySet())
                rendered =
                        rendered.replace(
                                "{{" + entry.getKey() + "}}", String.valueOf(entry.getValue()));
        return Result.success(
                new PromptPreview(
                        rendered,
                        request.variables == null
                                ? List.of()
                                : request.variables.keySet().stream().sorted().toList(),
                        Math.max(1, TokenEstimator.estimateTokens(rendered))));
    }

    /**
     * 用请求变量渲染指定提示词版本的全部测试样例。
     */
    @PostMapping("/prompt-studio/templates/{templateId}/test")
    public Result<PromptTestRun> testPrompt(
            @PathVariable String templateId, @RequestBody PromptTestRequest request) {
        if (request == null || request.version < 1)
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                    "prompt version is required");
        PromptTemplateVersion version =
                repository.listPrompts(tenantId(), user(), templateId).stream()
                        .filter(item -> item.version() == request.version)
                        .findFirst()
                        .orElseThrow(
                                () -> new IllegalArgumentException("prompt version not found"));
        java.util.Map<String, Object> variables =
                request.variables == null ? java.util.Map.of() : request.variables;
        List<String> rendered =
                version.testCases().stream().map(sample -> render(sample, variables)).toList();
        return Result.success(
                new PromptTestRun(
                        templateId,
                        version.version(),
                        rendered,
                        Math.max(
                                1,
                                rendered.stream()
                                        .mapToInt(TokenEstimator::estimateTokens)
                                        .sum())));
    }

    /**
     * 创建提示词版本时提交的模板、版本、状态、正文、变量模式和测试样例。
     */
    @lombok.Getter
    @lombok.Setter
    public static class PromptRequest {
        public String templateId;
        public int version = 1;
        public String status = "DRAFT";
        public String body;
        public java.util.Map<String, String> variableSchema;
        public List<String> testCases;
    }

    /**
     * 发布提示词时指定要发布的草稿版本号。
     */
    @lombok.Getter
    @lombok.Setter
    public static class PublishRequest {
        public int version;
    }

    /**
     * 比较提示词版本时指定的起始与目标版本号。
     */
    @lombok.Getter
    @lombok.Setter
    public static class DiffRequest {
        public int fromVersion;
        public int toVersion;
    }

    /**
     * 预览提示词时提交的正文与变量值。
     */
    @lombok.Getter
    @lombok.Setter
    public static class PromptPreviewRequest {
        public String body;
        public java.util.Map<String, Object> variables;
    }

    /**
     * 测试提示词版本时指定的版本号与变量值。
     */
    @lombok.Getter
    @lombok.Setter
    public static class PromptTestRequest {
        public int version;
        public java.util.Map<String, Object> variables;
    }

    /**
     * 提示词预览的渲染文本、变量名和粗略 token 数。
     */
    public record PromptPreview(String rendered, List<String> variables, int estimatedTokens) {}

    /**
     * 提示词测试的模板、版本、逐样例渲染结果和粗略 token 数。
     */
    public record PromptTestRun(
            String templateId, int version, List<String> renderedCases, int estimatedTokens) {}

    /**
     * 提示词版本比较的模板、起止版本和逐行增删结果。
     */
    public record PromptDiff(
            String templateId, int fromVersion, int toVersion, List<String> changes) {}

    /**
     * 把正文中的双花括号变量替换为给定值，空正文按空字符串处理。
     */
    private static String render(String body, java.util.Map<String, Object> variables) {
        String rendered = body == null ? "" : body;
        for (var entry : variables.entrySet())
            rendered =
                    rendered.replace(
                            "{{" + entry.getKey() + "}}", String.valueOf(entry.getValue()));
        return rendered;
    }

    /**
     * 校验正文引用的每个变量都已在变量模式中声明。
     */
    private static void validateVariables(String body, java.util.Map<String, String> schema) {
        java.util.regex.Matcher matcher =
                java.util.regex.Pattern.compile("\\{\\{\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*}}")
                        .matcher(body == null ? "" : body);
        java.util.Set<String> declared = schema == null ? java.util.Set.of() : schema.keySet();
        while (matcher.find())
            if (!declared.contains(matcher.group(1)))
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                        "undeclared prompt variable: " + matcher.group(1));
    }
}
