package com.shiyu.ai.agent.implementation.node;
import com.shiyu.ai.agent.implementation.runtime.model.ToolApproval;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.agent.contract.node.NodeApprovalRequiredException;
import com.shiyu.ai.agent.contract.runtime.AiRun;
import com.shiyu.ai.agent.contract.runtime.AiRunContext;
import com.shiyu.ai.agent.contract.runtime.AiRunSource;
import com.shiyu.ai.agent.implementation.domain.model.IntentDefBO;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.agent.implementation.node.agent.AgentCallConfig;
import com.shiyu.ai.agent.implementation.node.agent.AgentCallNode;
import com.shiyu.ai.agent.implementation.node.condition.ConditionConfig;
import com.shiyu.ai.agent.implementation.node.condition.ConditionNode;
import com.shiyu.ai.agent.implementation.node.intent.IntentConfig;
import com.shiyu.ai.agent.implementation.node.intent.IntentDefinitionFactory;
import com.shiyu.ai.agent.implementation.node.intent.IntentNode;
import com.shiyu.ai.agent.implementation.node.llm.LlmCallConfig;
import com.shiyu.ai.agent.implementation.node.llm.LlmCallNode;
import com.shiyu.ai.agent.implementation.node.memory.LongTermMemoryNode;
import com.shiyu.ai.agent.implementation.node.memory.ShortTermMemoryConfig;
import com.shiyu.ai.agent.implementation.node.memory.ShortTermMemoryNode;
import com.shiyu.ai.agent.implementation.node.output.OutputFormatConfig;
import com.shiyu.ai.agent.implementation.node.output.OutputFormatNode;
import com.shiyu.ai.agent.implementation.node.rag.RagEnhancementConfig;
import com.shiyu.ai.agent.implementation.node.rag.RagEnhancementNode;
import com.shiyu.ai.agent.implementation.node.rag.RagRetrievalConfig;
import com.shiyu.ai.agent.implementation.node.rag.RagRetrievalNode;
import com.shiyu.ai.agent.implementation.node.tool.ToolCallConfig;
import com.shiyu.ai.agent.implementation.node.tool.ToolCallNode;
import com.shiyu.ai.agent.implementation.node.transform.TransformConfig;
import com.shiyu.ai.agent.implementation.node.transform.TransformNode;
import com.shiyu.ai.agent.implementation.runtime.model.AgentExecutionContext;
import com.shiyu.ai.agent.implementation.runtime.model.ToolApprovalStatus;
import com.shiyu.ai.agent.implementation.runtime.port.AgentRuntime;
import com.shiyu.ai.agent.implementation.runtime.service.AiAppService;
import com.shiyu.ai.agent.implementation.runtime.service.AiRuntimeService;
import com.shiyu.ai.agent.implementation.runtime.service.ToolApprovalService;
import com.shiyu.ai.agent.implementation.runtime.service.ToolExecutionPipeline;
import com.shiyu.ai.agent.implementation.runtime.adapter.inmemory.InMemoryAiRunRepository;
import com.shiyu.ai.agent.implementation.runtime.adapter.inmemory.InMemoryToolApprovalRepository;
import com.shiyu.ai.agent.implementation.service.IntentService;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.knowledge.contract.api.KnowledgeRetrievalService;
import com.shiyu.ai.knowledge.contract.model.KnowledgeCitation;
import com.shiyu.ai.knowledge.contract.model.KnowledgeRetrievalHit;
import com.shiyu.ai.knowledge.contract.model.KnowledgeRetrievalRequest;
import com.shiyu.ai.knowledge.contract.model.KnowledgeRetrievalResult;
import com.shiyu.ai.memory.contract.api.MemoryIngestionPort;
import com.shiyu.ai.memory.contract.api.MemoryQueryPort;
import com.shiyu.ai.memory.contract.model.ConfirmationPolicy;
import com.shiyu.ai.memory.contract.model.MemoryEvent;
import com.shiyu.ai.memory.contract.model.MemoryEventStatus;
import com.shiyu.ai.memory.contract.model.MemoryPath;
import com.shiyu.ai.model.contract.api.ChatEngine;
import com.shiyu.ai.model.contract.model.ChatResponse;
import com.shiyu.ai.model.contract.model.ChatType;
import com.shiyu.ai.tooling.contract.api.ToolService;
import com.shiyu.ai.tooling.contract.api.ToolService.ToolExecutionContext;

import org.junit.jupiter.api.Test;

import reactor.core.publisher.Flux;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证各内置节点执行：LLM/工具/条件/RAG/转换/记忆/AgentCall/意图节点的输入映射与失败路径，高风险工具审批 fail-closed 且身份不可伪造。
 */
class AgentNodeExecutionTest {

    private static final ActorContext TRUSTED_ACTOR =
            new ActorContext(new TenantId(1L), new UserId(2L), false);

    @Test
    void missingToolConfigurationCannotBeReplacedByUntrustedStateToolName() throws Exception {
        ToolService tools = mock(ToolService.class);
        ToolCallNode node = ToolCallNode.builder().toolService(tools).build();
        NodeOutput result = invoke(node, trustedInput(Map.of(FieldKey.TOOL_NAME.key(), "external.write")));
        assertFalse(result.isSuccess());
        assertEquals("工具名称不能为空", result.getMsg());
        verifyNoInteractions(tools);
    }

    @Test
    void successfulToolMayReturnNoPayloadWithoutBecomingAnUncertainFailure() throws Exception {
        ToolService tools = mock(ToolService.class);
        when(tools.execute(any(), any())).thenReturn(new ToolService.ToolExecutionResult(true, null, null));
        ToolCallNode node = ToolCallNode.builder().toolService(tools)
                .config(ToolCallConfig.builder().toolName("empty.result").build()).build();
        NodeOutput result = invoke(node, trustedInput(Map.of()));
        assertTrue(result.isSuccess());
        assertNull(result.getData(FieldKey.TOOL_RESULT.key(), null));
    }

    @Test
    void configuredHighRiskToolNeverRunsWhenApprovalInfrastructureIsMissing() throws Exception {
        for (String classification : List.of("HIGH", "HIGH_RISK")) {
            ToolService tools = mock(ToolService.class);
            ToolCallNode node = ToolCallNode.builder().toolService(tools)
                    .config(ToolCallConfig.builder().toolName("external.write").toolType(classification).build()).build();
            NodeOutput result = invoke(node, trustedInput(Map.of()));
            assertFalse(result.isSuccess());
            assertEquals("高风险工具审批不可用", result.getMsg());
            verify(tools, never()).execute(any(), any());
        }
    }

    @Test
    void llmRequestUsesTrustedActorAfterEarlierNodeChangesScalarIdentity() throws Exception {
        ChatEngine engine = mock(ChatEngine.class);
        when(engine.chat(any())).thenReturn(ChatResponse.builder().success(true)
                .content("ok").platform("p").model("m").build());
        LlmCallNode node = LlmCallNode.builder().chatEngine(engine).build();
        Map<String, Object> forged = Map.of(
                NodeActorContext.KEY, TRUSTED_ACTOR,
                "tenantId", 99L, "userId", 88L, "query", "hello");

        assertTrue(invoke(node, NodeInput.fromMap(forged)).isSuccess());

        // 未配置平台/模型时走租户默认平台与平台默认模型，不写死供应商。
        verify(engine).chat(argThat(request -> request.getTenantId() == 1L
                && request.getUserId() == 2L
                && "default".equals(request.getPlatform())
                && request.getModel() == null));
    }

    @Test
    void toolPipelineUsesTrustedActorAndRejectsForgedRunOwner() throws Exception {
        ToolService tools = mock(ToolService.class);
        ToolExecutionPipeline pipeline = mock(ToolExecutionPipeline.class);
        ToolCallNode node = ToolCallNode.builder().toolService(tools)
                .executionPipeline(pipeline)
                .config(ToolCallConfig.builder().toolName("search").build()).build();
        when(pipeline.executeByIdWithContext(any(), any(), anyLong(), any(), any()))
                .thenReturn(new ToolExecutionPipeline.Result(
                        ToolExecutionPipeline.Result.Status.COMPLETED, "ok", null));
        Map<String, Object> forged = Map.of(
                "tenantId", 99L, "userId", 88L, "__aiRunId", "run-1");

        assertTrue(invoke(node, trustedInput(forged)).isSuccess());
        verify(pipeline).executeByIdWithContext(
                eq("run-1"), eq(new TenantId(1L)), eq(2L), any(), any());

        assertThrows(IllegalStateException.class, () -> invoke(node, NodeInput.fromMap(Map.of(
                "tenantId", 1L, "userId", 2L, "__aiRunId", "run-2"))));
        verify(pipeline, never()).executeById(eq("run-2"), any(), anyLong(), any(), any());

        AiRun foreign = new AiRuntimeService().startRun(
                new AiRunContext(new TenantId(99L), 88L, null, null, null, null, null, null, Map.of()),
                AiRunSource.AGENT, "agent", "model", "prompt");
        assertThrows(IllegalStateException.class, () -> invoke(node, trustedInput(Map.of(
                "_aiRun", foreign))));
        verify(pipeline, never()).execute(eq(foreign), any(), any());
    }

    @Test
    void approvedToolCallPassesApprovalIdToContextAwareAdapter() throws Exception {
        AtomicReference<ToolExecutionContext> received = new AtomicReference<>();
        ToolService tools = new ToolService() {
            @Override
            public ToolExecutionResult execute(String toolName, Map<String, Object> parameters) {
                return new ToolExecutionResult(false, null, "execution context was not passed");
            }

            @Override
            public ToolExecutionResult execute(
                    String toolName,
                    Map<String, Object> parameters,
                    ToolExecutionContext context) {
                received.set(context);
                return new ToolExecutionResult(true, "done", null);
            }

            @Override
            public boolean requiresApproval(String toolName) {
                return true;
            }
        };
        AiRuntimeService runtime = new AiRuntimeService(
                new InMemoryAiRunRepository(), new AiAppService());
        InMemoryToolApprovalRepository approvalRepository = new InMemoryToolApprovalRepository();
        ToolApprovalService approvals = new ToolApprovalService(approvalRepository);
        ToolExecutionPipeline pipeline = new ToolExecutionPipeline(runtime, approvals);
        AiRun run = runtime.startRun(
                new AiRunContext(new TenantId(1), 2, null, null, null, null, null, null, Map.of()),
                AiRunSource.AGENT, "agent-1", "model", "write");
        ToolCallNode node = ToolCallNode.builder()
                .toolService(tools)
                .executionPipeline(pipeline)
                .config(ToolCallConfig.builder().toolName("external.write").build())
                .build();

        Map<String, Object> actionArguments = Map.of(
                "path", "a",
                "apiKey", "test-secret-value",
                "headers", Map.of(
                        "Cookie", "cookie-test-secret",
                        "sessionId", "session-test-secret",
                        "jwt", "jwt-test.secret.token"),
                "url", "https://user:url-password@api.example/action?access_token=url-test-secret&x_sig=url-sig-secret&assignment_id=123&mode=read",
                "content", "Authorization: Bearer text-bearer-test-secret",
                "basicAuthText", "Authorization: Basic dXNlcjpwYXNz",
                "digestAuthText", "Authorization: Digest username=alice, realm=api, nonce=digest-nonce-secret, response=digest-response-secret",
                "auth", "Basic auth-field-test-secret",
                "headerText", "Cookie: sid=cookie-sid-secret; csrf=cookie-csrf-secret",
                "nested", List.of(Map.ofEntries(
                        Map.entry("password", "nested-password-value"),
                        Map.entry("passwd", "nested-passwd-value"),
                        Map.entry("passphrase", "nested-passphrase-value"),
                        Map.entry("secret", "nested-secret-value"),
                        Map.entry("refreshToken", "nested-refresh-token-value"),
                        Map.entry("accessKey", "nested-access-key-value"),
                        Map.entry("authorization", "nested-authorization-value"),
                        Map.entry("credential", "nested-credential-value"),
                        Map.entry("privateKey", "nested-private-key-value"),
                        Map.entry("bearer", "nested-bearer-value"),
                        Map.entry("signature", "nested-signature-value"),
                        Map.entry("customSig", "nested-custom-sig-value"),
                        Map.entry("count", 17))));
        Map<String, Object> firstCall = new java.util.HashMap<>(actionArguments);
        firstCall.put("_aiRun", run);
        NodeApprovalRequiredException pending = assertThrows(NodeApprovalRequiredException.class,
                () -> invoke(node, trustedInput(firstCall)));
        ToolApproval requested = approvalRepository.find(
                pending.approvalId(), new TenantId(1), 2).orElseThrow();
        Map<String, Object> envelope = com.shiyu.ai.common.foundation.utils.JSONUtils
                .parseMap(requested.argumentsRedacted());
        Map<String, Object> summary = com.shiyu.ai.common.foundation.utils.JSONUtils
                .parseMap(String.valueOf(envelope.get("summary")));
        assertEquals("a", summary.get("path"));
        assertEquals("[redacted]", summary.get("apiKey"));
        Map<?, ?> redactedHeaders = (Map<?, ?>) summary.get("headers");
        assertEquals("[redacted]", redactedHeaders.get("Cookie"));
        assertEquals("[redacted]", redactedHeaders.get("sessionId"));
        assertEquals("[redacted]", redactedHeaders.get("jwt"));
        String redactedUrl = String.valueOf(summary.get("url"));
        assertTrue(redactedUrl.contains("mode=read"));
        assertTrue(redactedUrl.contains("assignment_id=123"));
        assertFalse(requested.argumentsRedacted().contains("url-password"));
        assertFalse(requested.argumentsRedacted().contains("url-test-secret"));
        assertFalse(requested.argumentsRedacted().contains("url-sig-secret"));
        assertFalse(requested.argumentsRedacted().contains("text-bearer-test-secret"));
        assertFalse(requested.argumentsRedacted().contains("dXNlcjpwYXNz"));
        assertFalse(requested.argumentsRedacted().contains("digest-nonce-secret"));
        assertFalse(requested.argumentsRedacted().contains("digest-response-secret"));
        assertFalse(requested.argumentsRedacted().contains("cookie-csrf-secret"));
        assertEquals("[redacted]", summary.get("auth"));
        assertFalse(requested.argumentsRedacted().contains("auth-field-test-secret"));
        assertFalse(requested.argumentsRedacted().contains("cookie-test-secret"));
        assertFalse(requested.argumentsRedacted().contains("session-test-secret"));
        assertFalse(requested.argumentsRedacted().contains("jwt-test.secret.token"));
        assertFalse(requested.argumentsRedacted().contains("test-secret-value"));
        List<?> nestedSummary = (List<?>) summary.get("nested");
        Map<?, ?> nestedSecrets = (Map<?, ?>) nestedSummary.getFirst();
        for (String field : List.of("password", "passwd", "passphrase", "secret", "refreshToken", "accessKey",
                "authorization", "credential", "privateKey", "bearer", "signature", "customSig")) {
            assertEquals("[redacted]", nestedSecrets.get(field));
        }
        assertEquals(17, nestedSecrets.get("count"));
        approvals.decide(pending.approvalId(), new TenantId(1), 2, ToolApprovalStatus.APPROVED);

        Map<String, Object> approvedCall = new java.util.HashMap<>(actionArguments);
        approvedCall.put("_aiRun", run);
        approvedCall.put("_toolApprovalId", pending.approvalId());
        NodeOutput output = invoke(node, trustedInput(approvedCall));

        assertTrue(output.isSuccess());
        assertNotNull(received.get());
        assertEquals(pending.approvalId(), received.get().operationId());
    }

    @Test
    void llmNodeHandlesSyncStreamTemplatesMessagesAndInvalidContext() throws Exception {
        ChatEngine engine = mock(ChatEngine.class);
        LlmCallNode sync =
                LlmCallNode.builder()
                        .chatEngine(engine)
                        .config(
                                LlmCallConfig.builder()
                                        .nodeName("sync")
                                        .promptTemplate("hello {name}")
                                        .build())
                        .build();
        when(engine.chat(any()))
                .thenReturn(
                        ChatResponse.builder()
                                .success(true)
                                .content("answer")
                                .platform("p")
                                .model("m")
                                .build());
        NodeOutput result =
                invoke(
                        sync,
                        trustedInput(Map.of("name", "world")));
        assertTrue(result.isSuccess());
        assertEquals("answer", result.getData("content", null));
        verify(engine).chat(any());

        when(engine.chat(any()))
                .thenReturn(ChatResponse.builder().success(false).errorMessage("down").build());
        NodeOutput failed =
                invoke(sync, trustedInput(Map.of("query", "q")));
        assertFalse(failed.isSuccess());
        assertEquals("LLM 调用失败，请稍后重试（原因：down）", failed.getMsg());

        LlmCallNode stream =
                LlmCallNode.builder()
                        .chatEngine(engine)
                        .config(LlmCallConfig.builder().nodeName("stream").stream(true).build())
                        .build();
        when(engine.stream(any()))
                .thenReturn(
                        Flux.just(
                                ChatResponse.builder()
                                        .eventType("REASONING_DELTA")
                                        .reasoningContent("think")
                                        .build(),
                                ChatResponse.builder()
                                        .eventType("DELTA")
                                        .content("hello")
                                        .build()));
        NodeOutput streamed =
                invoke(
                        stream,
                        trustedInput(Map.of(FieldKey.CHAT_TYPE.key(), ChatType.STREAM)));
        assertTrue(streamed.isSuccess());
        assertTrue(streamed.getData(FieldKey.STREAM.key(), false));
        // 流式节点等流结束才返回：CONTENT 是组装好的完整答案，不再返回活生成器。
        assertEquals("hello", streamed.getData("content", null));
        assertNull(streamed.getData("_streaming_generator", null));

        NodeOutput invalid = invoke(sync, NodeInput.fromMap(Map.of("query", "q")));
        assertFalse(invalid.isSuccess());
        assertEquals("LLM 调用节点执行失败，请稍后重试", invalid.getMsg());
        verify(engine, times(2)).chat(any());
    }

    @Test
    void conditionNodeEvaluatesExpressionScriptIntentAndFallback() throws Exception {
        ConditionNode node =
                ConditionNode.builder()
                        .config(
                                ConditionConfig.builder()
                                        .conditionExpression("enabled")
                                        .trueBranch("yes")
                                        .defaultBranch("no")
                                        .build())
                        .build();
        NodeOutput expression = invoke(node, NodeInput.fromMap(Map.of("enabled", true)));
        assertTrue(expression.isSuccess());
        assertEquals("yes", expression.getData("nextNode", null));

        NodeOutput comparison =
                invoke(
                        node,
                        NodeInput.fromMap(
                                Map.of(FieldKey.CONDITION_EXPRESSION.key(), "score == 10", "score", 10)));
        assertTrue(comparison.getData(FieldKey.CONDITION_RESULT.key(), false));

        NodeOutput script =
                invoke(
                        node,
                        NodeInput.fromMap(
                                Map.of(
                                        FieldKey.CONDITION_TYPE.key(),
                                        "SCRIPT",
                                        FieldKey.CONDITION_EXPRESSION.key(),
                                        "#score > 0.5",
                                        "score",
                                        0.8)));
        assertTrue(script.getData(FieldKey.CONDITION_RESULT.key(), false));

        NodeOutput intent =
                invoke(
                        node,
                        NodeInput.fromMap(
                                Map.of(
                                        FieldKey.CONDITION_TYPE.key(),
                                        "INTENT",
                                        FieldKey.CONDITION_EXPRESSION.key(),
                                        "weather",
                                        FieldKey.INTENT_CODE.key(),
                                        "weather")));
        assertTrue(intent.getData(FieldKey.CONDITION_RESULT.key(), false));

        NodeOutput fallback =
                invoke(
                        node,
                        NodeInput.fromMap(
                                Map.of(
                                        FieldKey.CONDITION_TYPE.key(),
                                        "SCRIPT",
                                        FieldKey.CONDITION_EXPRESSION.key(),
                                        "#broken[",
                                        FieldKey.DEFAULT_BRANCH.key(),
                                        "fallback")));
        assertTrue(fallback.isSuccess());
        assertEquals("fallback", fallback.getData("nextNode", null));
    }

    /** SpEL 攻击面探针：touch() 被调用即说明表达式逃逸了受限上下文。 */
    public static final class SpelProbe {
        static final java.util.concurrent.atomic.AtomicBoolean TOUCHED =
                new java.util.concurrent.atomic.AtomicBoolean();

        public static boolean touch() {
            TOUCHED.set(true);
            return true;
        }
    }

    /** SpEL 合法属性读取的探针 Bean：只读 getter，无方法调用。 */
    public static final class UserProbe {
        private final int age;

        UserProbe(int age) {
            this.age = age;
        }

        public int getAge() {
            return age;
        }
    }

    @Test
    void conditionScriptRejectsDangerousExpressionsButKeepsReadOnlyChecks() throws Exception {
        ConditionNode node =
                ConditionNode.builder()
                        .config(
                                ConditionConfig.builder()
                                        .conditionType("SCRIPT")
                                        .trueBranch("yes")
                                        .defaultBranch("no")
                                        .build())
                        .build();
        // 正常只读判断仍可用：变量比较、字符串比较、Map 属性读取。
        assertTrue(invoke(
                        node,
                        NodeInput.fromMap(Map.of(
                                FieldKey.CONDITION_EXPRESSION.key(), "#score > 0.5", "score", 0.8)))
                .getData(FieldKey.CONDITION_RESULT.key(), false));
        assertTrue(invoke(
                        node,
                        NodeInput.fromMap(Map.of(
                                FieldKey.CONDITION_EXPRESSION.key(), "#name == 'Ada'", "name", "Ada")))
                .getData(FieldKey.CONDITION_RESULT.key(), false));
        assertTrue(invoke(
                        node,
                        NodeInput.fromMap(Map.of(
                                FieldKey.CONDITION_EXPRESSION.key(),
                                "#user.age > 18",
                                "user",
                                new UserProbe(20))))
                .getData(FieldKey.CONDITION_RESULT.key(), false));
        assertTrue(invoke(
                        node,
                        NodeInput.fromMap(Map.of(
                                FieldKey.CONDITION_EXPRESSION.key(),
                                "#user.age > 18",
                                "user",
                                Map.of("age", 20))))
                .getData(FieldKey.CONDITION_RESULT.key(), false));

        // 类型引用、构造器、方法调用一律被拒：走默认分支，不产生副作用。
        SpelProbe.TOUCHED.set(false);
        for (String dangerous : List.of(
                "T(java.lang.Runtime).getRuntime().exec('id')",
                "T(com.shiyu.ai.agent.implementation.node.AgentNodeExecutionTest$SpelProbe).touch()",
                "new java.util.ArrayList()",
                "#score.toString() == '0.8'")) {
            NodeOutput rejected = invoke(
                    node,
                    NodeInput.fromMap(Map.of(
                            FieldKey.CONDITION_EXPRESSION.key(), dangerous, "score", 0.8)));
            assertTrue(rejected.isSuccess());
            assertFalse(rejected.getData(FieldKey.CONDITION_RESULT.key(), true));
            assertEquals("no", rejected.getData("nextNode", null));
        }
        assertFalse(SpelProbe.TOUCHED.get(), "malicious SpEL must not execute probe code");
    }

    @Test
    void toolNodeMapsSlotsDefaultsAndPropagatesToolFailures() throws Exception {
        ToolService tools = mock(ToolService.class);
        ToolCallNode node =
                ToolCallNode.builder()
                        .toolService(tools)
                        .config(
                                ToolCallConfig.builder()
                                        .toolName("search")
                                        .toolType("NORMAL")
                                        .build())
                        .build();
        when(tools.execute(eq("search"), any()))
                .thenReturn(new ToolService.ToolExecutionResult(true, "ok", null));
        NodeOutput result =
                invoke(
                        node,
                        trustedInput(Map.of(
                                FieldKey.SLOTS.key(), Map.of("q", "java"),
                                FieldKey.PARAMETER_MAPPING.key(), Map.of("q", "query"),
                                FieldKey.SLOT_DEFAULTS.key(), Map.of("limit", "5"),
                                FieldKey.SLOT_DEFINITIONS.key(), Map.of("q", "string", "limit", "number"),
                                "_internal", "ignored")));
        assertTrue(result.isSuccess());
        assertEquals("ok", result.getData(FieldKey.TOOL_RESULT.key(), null));
        verify(tools)
                .execute(
                        eq("search"),
                        argThat(m -> "java".equals(m.get("query")) && "5".equals(m.get("limit"))));

        when(tools.execute(eq("search"), any()))
                .thenReturn(new ToolService.ToolExecutionResult(false, null, "denied"));
        IllegalStateException failed = assertThrows(IllegalStateException.class,
                () -> invoke(node, trustedInput(Map.of("q", "x"))));
        assertEquals(
                "tool execution failed; side effect outcome=UNCERTAIN; automatic replay disabled",
                failed.getMessage());
        assertFalse(failed.getMessage().contains("denied"));

        ToolCallNode unnamed =
                ToolCallNode.builder()
                        .toolService(tools)
                        .config(ToolCallConfig.builder().toolName(" ").build())
                        .build();
        NodeOutput missing = invoke(unnamed, NodeInput.fromMap(Map.of()));
        assertFalse(missing.isSuccess());
        assertTrue(missing.getMsg().contains("工具名称"));

        Map<String, Object> edgeInput = new LinkedHashMap<>();
        edgeInput.put(FieldKey.SLOTS.key(), "not-a-map");
        edgeInput.put("q", "");
        edgeInput.put(FieldKey.PARAMETER_MAPPING.key(), Map.of("q", "q"));
        edgeInput.put(FieldKey.SLOT_DEFAULTS.key(), Map.of("q", "fallback", "limit", "10"));
        edgeInput.put(FieldKey.SLOT_DEFINITIONS.key(), Map.of("q", "string", "missing", "string"));
        edgeInput.put(FieldKey.TOOL_NAME.key(), "metadata");
        edgeInput.put(FieldKey.TOOL_TYPE.key(), "metadata");
        edgeInput.put(FieldKey.INTENT_CODE.key(), "metadata");
        when(tools.execute(eq("search"), any()))
                .thenReturn(new ToolService.ToolExecutionResult(true, "edge", null));
        NodeOutput edge = invoke(node, NodeInput.fromMap(edgeInput));
        assertTrue(edge.isSuccess());
        verify(tools)
                .execute(
                        eq("search"),
                        argThat(
                                m ->
                                        "".equals(m.get("q"))
                                                && "10".equals(m.get("limit"))
                                                && "not-a-map".equals(m.get("slots"))));

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put(FieldKey.TOOL_NAME.key(), "ignored");
        metadata.put(FieldKey.TOOL_TYPE.key(), "ignored");
        metadata.put(FieldKey.INTENT_CODE.key(), "ignored");
        metadata.put(FieldKey.INTENT_NAME.key(), "ignored");
        metadata.put(FieldKey.CONFIDENCE.key(), "ignored");
        metadata.put(FieldKey.PARAMETER_MAPPING.key(), Map.of());
        metadata.put(FieldKey.SLOT_DEFAULTS.key(), Map.of("limit", "25"));
        metadata.put(FieldKey.SLOT_DEFINITIONS.key(), Map.of("query", "string", "empty", "string"));
        metadata.put("query", null);
        metadata.put("empty", " ");
        when(tools.execute(eq("search"), any()))
                .thenReturn(new ToolService.ToolExecutionResult(true, "metadata-edge", null));
        NodeOutput metadataEdge = invoke(node, NodeInput.fromMap(metadata));
        assertTrue(metadataEdge.isSuccess());
        verify(tools)
                .execute(
                        eq("search"),
                        argThat(
                                m ->
                                        m.containsKey("query")
                                                && " ".equals(m.get("empty"))
                                                && "25".equals(m.get("limit"))
                                                && !m.containsKey("intentName")
                                                && !m.containsKey("confidence")));
    }

    @Test
    void ragNodesEnforceAccessContextAndCoverEnhancementStrategies() throws Exception {
        ActorContext actor = new ActorContext(new TenantId(1L), new UserId(2L), false);
        KnowledgeRetrievalService retrieval = mock(KnowledgeRetrievalService.class);
        RagRetrievalNode retrievalNode =
                RagRetrievalNode.builder().retrievalService(retrieval).build();
        NodeOutput blank = invoke(retrievalNode, NodeInput.fromMap(Map.of("query", " ")));
        assertFalse(blank.isSuccess());
        assertThrows(
                IllegalStateException.class,
                () -> invoke(retrievalNode, NodeInput.fromMap(Map.of("query", "q"))));

        KnowledgeRetrievalHit hit =
                new KnowledgeRetrievalHit(
                        3L,
                        4L,
                        5L,
                        6L,
                        7L,
                        "Doc",
                        "content",
                        "highlight",
                        8,
                        "§1",
                        0.4,
                        0.6,
                        0.7,
                        0.8);
        KnowledgeCitation citation =
                new KnowledgeCitation("c1", 3L, 4L, 5L, 6L, 7L, "Doc", 8, "§1", "excerpt");
        when(retrieval.retrieve(any()))
                .thenReturn(
                        new KnowledgeRetrievalResult(
                                true, List.of(hit), List.of(citation), "context", null));
        NodeOutput retrieved =
                invoke(
                        retrievalNode,
                        NodeInput.fromMap(Map.of("query", "q", "__knowledgeAccessContext", actor)));
        assertTrue(retrieved.isSuccess());
        assertEquals(1, retrieved.getData(FieldKey.DOCUMENT_COUNT.key(), 0));
        List<?> documentOutput = retrieved.getData(FieldKey.DOCUMENTS.key(), List.of());
        assertEquals("Doc", ((Map<?, ?>) documentOutput.get(0)).get("title"));

        when(retrieval.retrieve(any()))
                .thenReturn(KnowledgeRetrievalResult.failure("index unavailable"));
        NodeOutput retrievalFailed =
                invoke(
                        retrievalNode,
                        NodeInput.fromMap(Map.of("query", "q", "__knowledgeAccessContext", actor)));
        assertFalse(retrievalFailed.isSuccess());
        assertEquals("知识检索失败，请稍后重试（原因：index unavailable）", retrievalFailed.getMsg());

        RagEnhancementNode enhancement =
                RagEnhancementNode.builder()
                        .config(
                                RagEnhancementConfig.builder()
                                        .contextWindowSize(1)
                                        .maxLength(100)
                                        .similarityThreshold(0.5)
                                        .build())
                        .build();
        List<Map<String, Object>> docs =
                List.of(
                        Map.of("content", "low", "score", 0.2),
                        Map.of("content", "high", "score", 0.9));
        NodeOutput summary =
                invoke(enhancement, NodeInput.fromMap(Map.of(FieldKey.DOCUMENTS.key(), docs, "context", "old")));
        assertTrue(summary.isSuccess());
        assertEquals(1, summary.getData(FieldKey.ENHANCED_COUNT.key(), 0));
        assertTrue(summary.getData("context", "").contains("high"));

        NodeOutput filtered =
                invoke(
                        enhancement,
                        NodeInput.fromMap(
                                Map.of(
                                        FieldKey.DOCUMENTS.key(),
                                        docs,
                                        FieldKey.ENHANCEMENT_STRATEGY.key(),
                                        "FILTER",
                                        FieldKey.SIMILARITY_THRESHOLD.key(),
                                        0.8)));
        assertEquals(1, filtered.getData(FieldKey.ENHANCED_COUNT.key(), 0));
        NodeOutput reranked =
                invoke(
                        enhancement,
                        NodeInput.fromMap(
                                Map.of(
                                        FieldKey.DOCUMENTS.key(),
                                        docs,
                                        FieldKey.ENHANCEMENT_STRATEGY.key(),
                                        "RE_RANK",
                                        FieldKey.CONTEXT_WINDOW_SIZE.key(),
                                        2)));
        assertEquals("RE_RANK", reranked.getData(FieldKey.ENHANCEMENT_STRATEGY.key(), null));
        NodeOutput empty = invoke(enhancement, NodeInput.fromMap(Map.of("context", "original")));
        assertTrue(empty.isSuccess());
        assertEquals("original", empty.getData("context", null));
        RagEnhancementNode noContextOnEmpty =
                RagEnhancementNode.builder()
                        .config(RagEnhancementConfig.builder().addContext(false).build())
                        .build();
        NodeOutput skippedWithoutContext =
                invoke(
                        noContextOnEmpty,
                        NodeInput.fromMap(Map.of(FieldKey.DOCUMENTS.key(), List.of(), "context", "ignored")));
        assertTrue(skippedWithoutContext.isSuccess());
        assertNull(skippedWithoutContext.getData("context", null));
        Map<String, Object> nullDocuments = new LinkedHashMap<>();
        nullDocuments.put(FieldKey.DOCUMENTS.key(), null);
        nullDocuments.put(FieldKey.ADD_CONTEXT.key(), null);
        nullDocuments.put("context", "kept");
        NodeOutput nullDocs = invoke(enhancement, NodeInput.fromMap(nullDocuments));
        assertTrue(nullDocs.isSuccess());
        assertEquals("kept", nullDocs.getData("context", null));

        Map<String, Object> sparseDoc = new LinkedHashMap<>();
        sparseDoc.put("content", null);
        sparseDoc.put("score", "not-a-number");
        Map<String, Object> sparseInput = new LinkedHashMap<>();
        sparseInput.put(FieldKey.DOCUMENTS.key(), List.of(sparseDoc));
        sparseInput.put(FieldKey.ENHANCEMENT_STRATEGY.key(), null);
        sparseInput.put(FieldKey.CONTEXT_WINDOW_SIZE.key(), 0);
        sparseInput.put(FieldKey.MAX_LENGTH.key(), 10);
        sparseInput.put(FieldKey.ADD_CONTEXT.key(), false);
        NodeOutput sparse =
                invoke(
                        RagEnhancementNode.builder()
                                .config(
                                        RagEnhancementConfig.builder()
                                                .enhancementStrategy(null)
                                                .addContext(true)
                                                .build())
                                .build(),
                        NodeInput.fromMap(sparseInput));
        assertTrue(sparse.isSuccess());
        assertFalse(sparse.getData("context", null) != null);

        NodeOutput noContext =
                invoke(
                        enhancement,
                        NodeInput.fromMap(
                                Map.of(FieldKey.DOCUMENTS.key(), docs, FieldKey.ADD_CONTEXT.key(), false, FieldKey.MAX_LENGTH.key(), 10)));
        assertTrue(noContext.isSuccess());
        assertNull(noContext.getData("context", null));

        Map<String, Object> longDoc = new LinkedHashMap<>();
        longDoc.put("content", "012345678901234567890123456789");
        longDoc.put("score", "0.75");
        NodeOutput truncated =
                invoke(
                        RagEnhancementNode.builder()
                                .config(
                                        RagEnhancementConfig.builder()
                                                .enhancementStrategy("FILTER")
                                                .maxLength(20)
                                                .similarityThreshold(0.5)
                                                .build())
                                .build(),
                        NodeInput.fromMap(
                                Map.of(
                                        FieldKey.DOCUMENTS.key(),
                                        List.of(longDoc),
                                        FieldKey.ENHANCEMENT_STRATEGY.key(),
                                        "FILTER")));
        assertTrue(truncated.isSuccess());
        assertTrue(truncated.getData("context", "").contains("截断"));

        Map<String, Object> summaryLongDoc = new LinkedHashMap<>();
        summaryLongDoc.put("content", "abcdefghijklmnopqrstuvwxyz");
        summaryLongDoc.put("score", 0.9);
        NodeOutput summaryTruncated =
                invoke(
                        RagEnhancementNode.builder()
                                .config(
                                        RagEnhancementConfig.builder()
                                                .enhancementStrategy("SUMMARIZATION")
                                                .maxLength(20)
                                                .contextWindowSize(1)
                                                .build())
                                .build(),
                        NodeInput.fromMap(
                                Map.of(
                                        FieldKey.DOCUMENTS.key(),
                                        List.of(summaryLongDoc),
                                        FieldKey.ENHANCEMENT_STRATEGY.key(),
                                        "SUMMARIZATION")));
        assertTrue(summaryTruncated.isSuccess());
        assertTrue(summaryTruncated.getData("context", "").contains("截断"));

        NodeOutput malformed =
                invoke(
                        enhancement,
                        NodeInput.fromMap(
                                Map.of(FieldKey.DOCUMENTS.key(), java.util.Collections.singletonList(null))));
        assertFalse(malformed.isSuccess());

        RagEnhancementConfig nullConfig =
                RagEnhancementConfig.builder()
                        .enhancementStrategy(null)
                        .addContext(null)
                        .contextWindowSize(null)
                        .maxLength(null)
                        .similarityThreshold(null)
                        .build();
        NodeOutput fallbackConfig =
                invoke(
                        RagEnhancementNode.builder().config(nullConfig).build(),
                        NodeInput.fromMap(Map.of(FieldKey.DOCUMENTS.key(), docs)));
        assertTrue(fallbackConfig.isSuccess());
    }

    @Test
    void transformAndOutputNodesCoverFormatBranchesAndFallbacks() throws Exception {
        TransformNode upper =
                TransformNode.builder()
                        .config(TransformConfig.builder().transformType("UPPERCASE").build())
                        .build();
        assertEquals(
                "HELLO",
                invoke(upper, NodeInput.fromMap(Map.of("input", "hello")))
                        .getData(FieldKey.TRANSFORMED_DATA.key(), null));
        TransformNode json =
                TransformNode.builder()
                        .config(TransformConfig.builder().transformType("JSON_TO_MAP").build())
                        .build();
        assertEquals(
                "1",
                String.valueOf(
                        ((Map<?, ?>)
                                        invoke(json, NodeInput.fromMap(Map.of("data", "{\"a\":1}")))
                                                .getData(FieldKey.TRANSFORMED_DATA.key(), Map.of()))
                                .get("a")));
        TransformNode template =
                TransformNode.builder()
                        .config(
                                TransformConfig.builder()
                                        .transformType("TEMPLATE")
                                        .template("value={input}")
                                        .build())
                        .build();
        assertEquals(
                "value=x",
                invoke(template, NodeInput.fromMap(Map.of("text", "x")))
                        .getData(FieldKey.TRANSFORMED_DATA.key(), null));
        TransformNode unknown =
                TransformNode.builder()
                        .config(TransformConfig.builder().transformType("UNKNOWN").build())
                        .build();
        assertEquals(
                "raw",
                invoke(unknown, NodeInput.fromMap(Map.of("query", "raw")))
                        .getData(FieldKey.TRANSFORMED_DATA.key(), null));

        OutputFormatNode markdown =
                OutputFormatNode.builder()
                        .config(OutputFormatConfig.builder().outputFormat("MARKDOWN").build())
                        .build();
        assertTrue(
                invoke(markdown, NodeInput.fromMap(Map.of("content", "answer")))
                        .getData(FieldKey.FORMATTED_CONTENT.key(), "")
                        .startsWith("## 回复"));
        OutputFormatNode jsonOutput =
                OutputFormatNode.builder()
                        .config(
                                OutputFormatConfig.builder()
                                        .outputFormat("JSON")
                                        .prettyPrint(true)
                                        .build())
                        .build();
        assertTrue(
                invoke(jsonOutput, NodeInput.fromMap(Map.of("response", "{\"ok\":true}")))
                        .getData(FieldKey.FORMATTED_CONTENT.key(), "")
                        .contains("ok"));
        OutputFormatNode xml =
                OutputFormatNode.builder()
                        .config(OutputFormatConfig.builder().outputFormat("XML").build())
                        .build();
        assertTrue(
                invoke(xml, NodeInput.fromMap(Map.of("result", "r")))
                        .getData(FieldKey.FORMATTED_CONTENT.key(), "")
                        .contains("<response>"));
        OutputFormatNode templateOutput =
                OutputFormatNode.builder()
                        .config(OutputFormatConfig.builder().template("Result: {content}").build())
                        .build();
        assertEquals(
                "Result: done",
                invoke(templateOutput, NodeInput.fromMap(Map.of("answer", "done")))
                        .getData(FieldKey.FORMATTED_CONTENT.key(), null));
    }

    @Test
    void transformAndOutputNodesRejectMalformedDataAndUseAllFallbackFormats() throws Exception {
        TransformNode lower =
                TransformNode.builder()
                        .config(TransformConfig.builder().transformType("LOWERCASE").build())
                        .build();
        assertEquals(
                "hello",
                invoke(lower, NodeInput.fromMap(Map.of("data", "HELLO")))
                        .getData(FieldKey.TRANSFORMED_DATA.key(), null));
        TransformNode trim =
                TransformNode.builder()
                        .config(TransformConfig.builder().transformType("TRIM").build())
                        .build();
        assertEquals(
                "value",
                invoke(trim, NodeInput.fromMap(Map.of("content", "  value  ")))
                        .getData(FieldKey.TRANSFORMED_DATA.key(), null));
        TransformNode mapJson =
                TransformNode.builder()
                        .config(TransformConfig.builder().transformType("MAP_TO_JSON").build())
                        .build();
        assertTrue(
                String.valueOf(
                                invoke(mapJson, NodeInput.fromMap(Map.of("query", "{bad")))
                                        .getData(FieldKey.TRANSFORMED_DATA.key(), ""))
                        .contains("data"));
        TransformNode invalidJson =
                TransformNode.builder()
                        .config(TransformConfig.builder().transformType("JSON_TO_MAP").build())
                        .build();
        assertTrue(
                ((Map<?, ?>)
                                invoke(invalidJson, NodeInput.fromMap(Map.of("input", "{bad")))
                                        .getData(FieldKey.TRANSFORMED_DATA.key(), Map.of()))
                        .isEmpty());
        TransformNode defaultType =
                TransformNode.builder()
                        .config(TransformConfig.builder().transformType(null).build())
                        .build();
        assertEquals(
                "raw",
                invoke(defaultType, NodeInput.fromMap(Map.of("query", "raw")))
                        .getData(FieldKey.TRANSFORMED_DATA.key(), null));

        for (String format : List.of("HTML", "PLAIN_TEXT", "UNKNOWN")) {
            OutputFormatNode node =
                    OutputFormatNode.builder()
                            .config(OutputFormatConfig.builder().outputFormat(format).build())
                            .build();
            String output =
                    invoke(node, NodeInput.fromMap(Map.of("messages", "  hello   world ")))
                            .getData(FieldKey.FORMATTED_CONTENT.key(), "");
            assertFalse(output.isEmpty());
        }
        OutputFormatNode invalidJsonOutput =
                OutputFormatNode.builder()
                        .config(OutputFormatConfig.builder().outputFormat("JSON").build())
                        .build();
        assertTrue(
                invoke(invalidJsonOutput, NodeInput.fromMap(Map.of("content", "\"bad")))
                        .getData(FieldKey.FORMATTED_CONTENT.key(), "")
                        .contains("result"));
        OutputFormatNode pretty =
                OutputFormatNode.builder()
                        .config(OutputFormatConfig.builder().prettyPrint(true).build())
                        .build();
        assertEquals(
                "hello world",
                invoke(pretty, NodeInput.fromMap(Map.of("content", " hello   world ")))
                        .getData(FieldKey.FORMATTED_CONTENT.key(), null));
    }

    @Test
    void memoryNodesStoreConversationAndRetrieveDurableEvents() throws Exception {
        AgentExecutionContext context = new AgentExecutionContext();
        ShortTermMemoryNode shortTerm =
                ShortTermMemoryNode.builder().memoryService(context).build();
        assertTrue(
                shortTerm.getRequiredInputs().stream().anyMatch(p -> p.name().equals("tenantId")));
        assertTrue(shortTerm.getRequiredInputs().stream().anyMatch(p -> p.name().equals("userId")));
        NodeOutput skipped = invoke(shortTerm, NodeInput.fromMap(Map.of("sessionId", "")));
        assertFalse(skipped.isSuccess());
        assertFalse(invoke(shortTerm, NodeInput.fromMap(Map.of("sessionId", "s1"))).isSuccess());
        assertFalse(
                invoke(shortTerm, NodeInput.fromMap(Map.of("sessionId", "s1", "userId", 0L)))
                        .isSuccess());
        assertFalse(
                invoke(
                                shortTerm,
                                NodeInput.fromMap(
                                        Map.of(
                                                "sessionId",
                                                "s1",
                                                "userId",
                                                2L,
                                                "query",
                                                "hello",
                                                "content",
                                                "hi")))
                        .isSuccess());
        NodeOutput stored =
                invoke(
                        shortTerm,
                        NodeInput.fromMap(
                                Map.of(
                                        "sessionId",
                                        "s1",
                                        "tenantId",
                                        1L,
                                        "userId",
                                        2L,
                                        "query",
                                        "hello",
                                        "content",
                                        "hi")));
        assertTrue(stored.isSuccess());
        assertTrue(stored.getData(FieldKey.CONVERSATION_HISTORY.key(), "").contains("user: hello"));
        NodeOutput otherTenant =
                invoke(
                        shortTerm,
                        NodeInput.fromMap(
                                Map.of(
                                        "sessionId",
                                        "s1",
                                        "tenantId",
                                        2L,
                                        "userId",
                                        2L,
                                        "query",
                                        "other",
                                        "content",
                                        "tenant response")));
        assertTrue(otherTenant.isSuccess());
        assertTrue(otherTenant.getData(FieldKey.CONVERSATION_HISTORY.key(), "").contains("user: other"));
        assertFalse(otherTenant.getData(FieldKey.CONVERSATION_HISTORY.key(), "").contains("user: hello"));

        MemoryIngestionPort ingestion = mock(MemoryIngestionPort.class);
        LongTermMemoryNode longTerm = LongTermMemoryNode.builder().memoryService(ingestion).build();
        assertTrue(invoke(longTerm, NodeInput.fromMap(Map.of(FieldKey.MEMORY_CONTENT.key(), ""))).isSuccess());
        assertFalse(
                invoke(
                                longTerm,
                                NodeInput.fromMap(
                                        Map.of(
                                                "userId",
                                                2L,
                                                "sessionId",
                                                "s1",
                                                FieldKey.MEMORY_KEY.key(),
                                                "preference",
                                                FieldKey.MEMORY_CONTENT.key(),
                                                "likes math",
                                                FieldKey.IMPORTANCE.key(),
                                                0.9)))
                        .isSuccess());
        assertTrue(
                invoke(
                                longTerm,
                                NodeInput.fromMap(
                                        Map.of(
                                                "tenantId",
                                                1L,
                                                "userId",
                                                2L,
                                                "sessionId",
                                                "s1",
                                                FieldKey.MEMORY_KEY.key(),
                                                "preference",
                                                FieldKey.MEMORY_CONTENT.key(),
                                                "likes math",
                                                FieldKey.IMPORTANCE.key(),
                                                0.9)))
                        .isSuccess());
        verify(ingestion).ingest(any());

        MemoryQueryPort query = mock(MemoryQueryPort.class);
        MemoryEvent event =
                new MemoryEvent(
                        "e1",
                        new com.shiyu.ai.kernel.context.TenantId(1L),
                        "agent",
                        "USER",
                        "2",
                        "FACT",
                        "likes math",
                        java.time.Instant.now(),
                        "AGENT",
                        "s1",
                        Map.of(),
                        0.8,
                        0.9,
                        MemoryEventStatus.ACTIVE,
                        ConfirmationPolicy.REQUIRED,
                        java.time.Instant.now(),
                        java.time.Instant.now());
        when(query.retrieve(any())).thenReturn(List.of(new MemoryPath(event, 0.95, List.of())));
        com.shiyu.ai.agent.implementation.node.memory.MemoryRetrievalNode retrieval =
                com.shiyu.ai.agent.implementation.node.memory.MemoryRetrievalNode.builder()
                        .memoryService(query)
                        .build();
        assertFalse(
                invoke(retrieval, NodeInput.fromMap(Map.of("query", "math", "userId", 2L)))
                        .isSuccess());
        NodeOutput memories =
                invoke(
                        retrieval,
                        NodeInput.fromMap(Map.of("query", "math", "tenantId", 1L, "userId", 2L)));
        assertTrue(memories.isSuccess());
        assertEquals(1, memories.getData(FieldKey.MEMORY_COUNT.key(), 0));
        assertEquals("likes math", memories.getData(FieldKey.MEMORY_CONTEXT.key(), null));
    }

    @Test
    void agentCallAndIntentNodesMapInputsAndHandleRecognitionBranches() throws Exception {
        AgentRuntime runtime = mock(AgentRuntime.class);
        ActorContext authenticated =
                new ActorContext(new TenantId(1L), new UserId(2L), false);
        AgentCallConfig config = new AgentCallConfig();
        config.setTargetAgentId("child");
        config.setTargetVersion("v1");
        config.setInputMapping(Map.of("query", "prompt"));
        config.setOutputKey("childOutput");
        AgentCallNode call = AgentCallNode.builder().config(config).agentRuntime(runtime).build();
        Execution execution = new Execution("child", "v1", Map.of());
        execution.start();
        execution.complete(Map.of("answer", "ok"));
        when(runtime.execute(any(), eq("child"), eq("v1"), any())).thenReturn(execution);
        NodeOutput called =
                invoke(
                        call,
                        NodeInput.fromMap(Map.of("query", "hello", "tenantId", 1L, "userId", 2L,
                                "__knowledgeAccessContext", authenticated)));
        assertTrue(called.isSuccess());
        assertEquals(Map.of("answer", "ok"), called.getData("childOutput", Map.of()));
        verify(runtime)
                .execute(
                        any(),
                        eq("child"),
                        eq("v1"),
                        argThat(m -> "hello".equals(m.get("prompt"))));
        assertFalse(
                invoke(call, NodeInput.fromMap(Map.of("query", "hello", "tenantId", 1L)))
                        .isSuccess());
        assertFalse(
                invoke(call, NodeInput.fromMap(Map.of("query", "hello", "tenantId", 1L,
                        "userId", 2L))).isSuccess());

        AgentCallConfig passthroughConfig = new AgentCallConfig();
        passthroughConfig.setTargetAgentId("child");
        passthroughConfig.setTargetVersion(" ");
        AgentCallNode passthrough =
                AgentCallNode.builder().agentRuntime(runtime).config(passthroughConfig).build();
        when(runtime.execute(any(), eq("child"), any())).thenReturn(execution);
        Map<String, Object> passthroughInput = new LinkedHashMap<>();
        passthroughInput.put(FieldKey.TARGET_AGENT_ID.key(), "child");
        passthroughInput.put(FieldKey.TARGET_VERSION.key(), " ");
        passthroughInput.put("query", "hello");
        passthroughInput.put("tenantId", 1L);
        passthroughInput.put("userId", 2L);
        passthroughInput.put("__knowledgeAccessContext", authenticated);
        AgentCallConfig sparseConfig = new AgentCallConfig();
        sparseConfig.setTargetAgentId("child");
        sparseConfig.setInputMapping(Map.of("missing", "childMissing", "query", "prompt"));
        AgentCallNode sparseCall =
                AgentCallNode.builder().config(sparseConfig).agentRuntime(runtime).build();
        NodeOutput sparseCalled = invoke(sparseCall, NodeInput.fromMap(passthroughInput));
        assertTrue(sparseCalled.isSuccess());
        verify(runtime)
                .execute(
                        any(),
                        eq("child"),
                        argThat(
                                m ->
                                        "hello".equals(m.get("prompt"))
                                                && !m.containsKey("childMissing")));
        assertTrue(invoke(passthrough, NodeInput.fromMap(passthroughInput)).isSuccess());

        IntentService intents = mock(IntentService.class);
        IntentNode intent =
                IntentNode.builder()
                        .intentService(intents)
                        .config(IntentConfig.builder().category("support").build())
                        .build();
        assertDoesNotThrow(() -> IntentDefinitionFactory.getAll("missing-agent"));
        assertFalse(invoke(intent, NodeInput.fromMap(Map.of())).isSuccess());
        when(intents.recognize(eq("default"), eq("support"), eq("help"), any(), any(), eq(1L), eq(2L)))
                .thenReturn(
                        new IntentService.IntentRecognitionResult(
                                true, "HELP", "Help", 0.95, Map.of("topic", "login"), null));
        IntentDefBO helpDefinition = new IntentDefBO();
        helpDefinition.setAgentId("default");
        helpDefinition.setCategory("support");
        helpDefinition.setCode("HELP");
        helpDefinition.setName("Help");
        helpDefinition.setParameterMapping(Map.of("topic", "query"));
        helpDefinition.setSlotDefaults(Map.of("language", "zh"));
        helpDefinition.setSlots(Map.of("topic", "topic text"));
        helpDefinition.setEnabled(true);
        IntentDefinitionFactory.reloadFromDb(List.of(helpDefinition));
        NodeOutput recognized = invoke(intent, NodeInput.fromMap(Map.of("query", "help", NodeActorContext.KEY, TRUSTED_ACTOR)));
        assertTrue(recognized.isSuccess());
        assertEquals("HELP", recognized.getData(FieldKey.INTENT_CODE.key(), null));
        assertEquals(Map.of("topic", "query"), recognized.getData(FieldKey.PARAMETER_MAPPING.key(), Map.of()));
        assertEquals(Map.of("language", "zh"), recognized.getData(FieldKey.SLOT_DEFAULTS.key(), Map.of()));
        assertEquals(
                Map.of("topic", "topic text"), recognized.getData(FieldKey.SLOT_DEFINITIONS.key(), Map.of()));
        when(intents.recognize(any(), any(), any(), any(), any(), anyLong(), anyLong()))
                .thenReturn(
                        new IntentService.IntentRecognitionResult(
                                false, "UNKNOWN", null, 0.1, Map.of(), "no match"));
        NodeOutput noMatch = invoke(intent, NodeInput.fromMap(Map.of("query", "???", NodeActorContext.KEY, TRUSTED_ACTOR)));
        assertFalse(noMatch.isSuccess());
        assertEquals("意图识别失败，请稍后重试（原因：no match）", noMatch.getMsg());
        when(intents.recognize(any(), any(), any(), any(), any(), anyLong(), anyLong()))
                .thenThrow(new IllegalStateException("recognizer down"));
        NodeOutput recognitionError = invoke(intent, NodeInput.fromMap(Map.of("query", "error", NodeActorContext.KEY, TRUSTED_ACTOR)));
        assertFalse(recognitionError.isSuccess());
        assertEquals("ERROR", recognitionError.getData(FieldKey.INTENT_CODE.key(), null));
        assertEquals("意图识别失败，请稍后重试", recognitionError.getMsg());
        assertFalse(recognitionError.getMsg().contains("recognizer down"));

        IntentService noCodeService = mock(IntentService.class);
        IntentNode defaultConfigIntent = IntentNode.builder().intentService(noCodeService).build();
        when(noCodeService.recognize(any(), any(), any(), any(), any(), anyLong(), anyLong()))
                .thenReturn(
                        new IntentService.IntentRecognitionResult(
                                true, null, null, null, null, null));
        NodeOutput noCode =
                invoke(defaultConfigIntent, NodeInput.fromMap(Map.of("query", "hello", NodeActorContext.KEY, TRUSTED_ACTOR)));
        assertTrue(noCode.isSuccess());
        assertNull(noCode.getData(FieldKey.INTENT_CODE.key(), null));

        IntentDefBO emptyDefinition = new IntentDefBO();
        emptyDefinition.setAgentId("default");
        emptyDefinition.setCode("EMPTY");
        emptyDefinition.setName("");
        emptyDefinition.setEnabled(true);
        IntentDefinitionFactory.reloadFromDb(List.of(emptyDefinition));
        when(noCodeService.recognize(any(), any(), any(), any(), any(), anyLong(), anyLong()))
                .thenReturn(
                        new IntentService.IntentRecognitionResult(
                                true, "EMPTY", "", 0.5, Map.of(), null));
        NodeOutput emptyDefinitionOutput =
                invoke(
                        defaultConfigIntent,
                        NodeInput.fromMap(Map.of("query", "empty", "agentId", "default", NodeActorContext.KEY, TRUSTED_ACTOR)));
        assertTrue(emptyDefinitionOutput.isSuccess());
        assertEquals("EMPTY", emptyDefinitionOutput.getData(FieldKey.INTENT_CODE.key(), null));
        IntentDefinitionFactory.reloadFromDb(List.of());
    }

    @Test
    void toolNodeCoversPipelineApprovalCompletionAndBuilderValidation() throws Exception {
        ToolService tools = mock(ToolService.class);
        assertThrows(IllegalStateException.class, () -> ToolCallNode.builder().build());
        AiRuntimeService runtime = new AiRuntimeService();
        AiRun run =
                runtime.startRun(
                        new AiRunContext(
                                new TenantId(1), 2, null, null, null, null, null, null, Map.of()),
                        AiRunSource.AGENT,
                        "agent",
                        "model",
                        "prompt");
        ToolExecutionPipeline pipeline = mock(ToolExecutionPipeline.class);
        com.shiyu.ai.agent.implementation.runtime.model.ToolApproval approval =
                mock(com.shiyu.ai.agent.implementation.runtime.model.ToolApproval.class);
        when(approval.id()).thenReturn("approval-1");
        when(pipeline.executeWithContext(eq(run), any(), any()))
                .thenReturn(
                        new ToolExecutionPipeline.Result(
                                ToolExecutionPipeline.Result.Status.APPROVAL_REQUIRED,
                                null,
                                approval));
        ToolCallNode node =
                ToolCallNode.builder()
                        .toolService(tools)
                        .executionPipeline(pipeline)
                        .config(
                                ToolCallConfig.builder()
                                        .toolName("search")
                                        .toolType("HIGH")
                                        .build())
                        .build();
        NodeApprovalRequiredException pending = assertThrows(NodeApprovalRequiredException.class,
                () -> invoke(node, trustedInput(Map.of("_aiRun", run, "q", "x"))));
        assertEquals("approval-1", pending.approvalId());

        when(pipeline.executeWithContext(eq(run), any(), any()))
                .thenReturn(
                        new ToolExecutionPipeline.Result(
                                ToolExecutionPipeline.Result.Status.COMPLETED, "answer", approval));
        NodeOutput completed = invoke(node, trustedInput(Map.of("_aiRun", run, "q", "x")));
        assertTrue(completed.isSuccess());
        assertEquals("answer", completed.getData(FieldKey.TOOL_RESULT.key(), null));

        when(pipeline.executeByIdWithContext(
                eq(run.id()), eq(new TenantId(1L)), eq(2L), any(), any()))
                .thenReturn(
                        new ToolExecutionPipeline.Result(
                                ToolExecutionPipeline.Result.Status.COMPLETED, "by-id", approval));
        NodeOutput byId =
                invoke(
                        node,
                        trustedInput(Map.of("__aiRunId", run.id())));
        assertTrue(byId.isSuccess());
        assertEquals("by-id", byId.getData(FieldKey.TOOL_RESULT.key(), null));
    }

    @Test
    void highRiskToolFailsClosedWithoutTrackedRuntimeOrApprovalPipeline() throws Exception {
        ToolService tools = mock(ToolService.class);
        ToolCallNode withoutRun = ToolCallNode.builder()
                .toolService(tools)
                .executionPipeline(mock(ToolExecutionPipeline.class))
                .config(ToolCallConfig.builder().toolName("filesystem.write")
                        .toolType("HIGH").build())
                .build();
        ToolCallNode withoutPipeline = ToolCallNode.builder()
                .toolService(tools)
                .config(ToolCallConfig.builder().toolName("filesystem.write")
                        .toolType("HIGH_RISK").build())
                .build();

        assertFalse(invoke(withoutRun, NodeInput.fromMap(Map.of("path", "a"))).isSuccess());
        assertFalse(invoke(withoutPipeline,
                trustedInput(Map.of("__aiRunId", "run-1", "path", "a"))).isSuccess());
        verifyNoInteractions(tools);
    }

    @Test
    void externalToolCannotBypassApprovalByDeclaringNormalNodeType() throws Exception {
        ToolService tools = mock(ToolService.class);
        when(tools.requiresApproval("external.write")).thenReturn(true);
        when(tools.execute(eq("external.write"), any()))
                .thenReturn(new ToolService.ToolExecutionResult(true, "written", null));
        ToolCallNode node = ToolCallNode.builder()
                .toolService(tools)
                .config(ToolCallConfig.builder().toolName("external.write")
                        .toolType("NORMAL").build())
                .build();

        assertFalse(invoke(node, trustedInput(Map.of("path", "a"))).isSuccess());
        verify(tools, never()).execute(eq("external.write"), any());

        AiRun run = new AiRuntimeService().startRun(
                new AiRunContext(new TenantId(1), 2, null, null, null, null, null, null, Map.of()),
                AiRunSource.AGENT, "agent", "model", "prompt");
        ToolExecutionPipeline pipeline = mock(ToolExecutionPipeline.class);
        var approval = mock(com.shiyu.ai.agent.implementation.runtime.model.ToolApproval.class);
        when(approval.id()).thenReturn("approval-1");
        when(pipeline.executeWithContext(
                eq(run), argThat(request -> request.highRisk()), any()))
                .thenReturn(new ToolExecutionPipeline.Result(
                        ToolExecutionPipeline.Result.Status.APPROVAL_REQUIRED,
                        null, approval));
        ToolCallNode tracked = ToolCallNode.builder()
                .toolService(tools).executionPipeline(pipeline)
                .config(ToolCallConfig.builder().toolName("external.write")
                        .toolType("NORMAL").build())
                .build();

        assertThrows(NodeApprovalRequiredException.class,
                () -> invoke(tracked, trustedInput(Map.of("_aiRun", run, "path", "a"))));
        verify(tools, never()).execute(eq("external.write"), any());
    }

    @Test
    void requireApprovalConfigTriggersApprovalForBuiltinTool() throws Exception {
        // 前端审批开关写入 config.requireApproval=true，内置工具也须先审批。
        ToolService tools = mock(ToolService.class);
        when(tools.requiresApproval("CALCULATOR")).thenReturn(false);
        AiRun run = new AiRuntimeService().startRun(
                new AiRunContext(new TenantId(1), 2, null, null, null, null, null, null, Map.of()),
                AiRunSource.AGENT, "agent", "model", "prompt");
        ToolExecutionPipeline pipeline = mock(ToolExecutionPipeline.class);
        var approval = mock(com.shiyu.ai.agent.implementation.runtime.model.ToolApproval.class);
        when(approval.id()).thenReturn("approval-2");
        when(pipeline.executeWithContext(
                eq(run), argThat(request -> request.highRisk()), any()))
                .thenReturn(new ToolExecutionPipeline.Result(
                        ToolExecutionPipeline.Result.Status.APPROVAL_REQUIRED,
                        null, approval));
        ToolCallNode node = ToolCallNode.builder()
                .toolService(tools).executionPipeline(pipeline)
                .config(ToolCallConfig.builder().toolName("CALCULATOR")
                        .toolType("NORMAL").requireApproval(true).build())
                .build();

        assertThrows(NodeApprovalRequiredException.class,
                () -> invoke(node, trustedInput(Map.of("_aiRun", run, "expression", "1+1"))));
        verify(tools, never()).execute(eq("CALCULATOR"), any());
    }

    @Test
    void approvedBuiltinToolResumesWithQueryAliasAndCompletesApproval() throws Exception {
        // 部署复现：入口只传 query，CALCULATOR 要求 expression。审批拦截正常，
        // 批准续跑时工具因缺必填参数失败，审批停在 CLAIMED、运行 RUN_FAILED。
        ToolService tools = mock(ToolService.class);
        when(tools.requiresApproval("CALCULATOR")).thenReturn(false);
        AtomicReference<Map<String, Object>> received = new AtomicReference<>();
        when(tools.execute(eq("CALCULATOR"), any(), any())).thenAnswer(invocation -> {
            received.set(invocation.getArgument(1));
            return new ToolService.ToolExecutionResult(true, Map.of("result", 3), null);
        });
        AiRuntimeService runtime = new AiRuntimeService(
                new InMemoryAiRunRepository(), new AiAppService());
        ToolApprovalService approvals =
                new ToolApprovalService(new InMemoryToolApprovalRepository());
        ToolCallNode node = ToolCallNode.builder()
                .toolService(tools)
                .executionPipeline(new ToolExecutionPipeline(runtime, approvals))
                .config(ToolCallConfig.builder().toolName("CALCULATOR")
                        .toolType("NORMAL").requireApproval(true).build())
                .build();
        AiRun run = runtime.startRun(
                new AiRunContext(new TenantId(1), 2, null, null, null, null, null, null, Map.of()),
                AiRunSource.AGENT, "agent", "model", "prompt");
        Map<String, Object> state = new java.util.HashMap<>(Map.of(
                "_aiRun", run, "query", "1+2",
                "tenantId", 1L, "userId", 2L, "agentId", "agent", "version", "1.0.0"));

        NodeApprovalRequiredException pending = assertThrows(
                NodeApprovalRequiredException.class,
                () -> invoke(node, trustedInput(state)));
        approvals.decide(pending.approvalId(), new TenantId(1), 2, ToolApprovalStatus.APPROVED);

        // 检查点恢复状态携带 agentApprovalId，与部署续跑一致。
        state.put("agentApprovalId", pending.approvalId());
        NodeOutput output = invoke(node, trustedInput(state));

        assertTrue(output.isSuccess());
        assertEquals(ToolApprovalStatus.COMPLETED,
                approvals.require(pending.approvalId(), new TenantId(1), 2).status());
        assertEquals("1+2", received.get().get("expression"));
        assertFalse(received.get().containsKey("tenantId"));
        assertFalse(received.get().containsKey("userId"));
        assertFalse(received.get().containsKey("agentId"));
    }

    @Test
    void llmNodeUsesConfigFallbacksAndMapsMessageVariants() throws Exception {
        ChatEngine engine = mock(ChatEngine.class);
        LlmCallNode node =
                LlmCallNode.builder()
                        .chatEngine(engine)
                        .config(
                                LlmCallConfig.builder()
                                        .platform("OPENAI")
                                        .modelName("gpt")
                                        .defaultPrompt("default")
                                        .build())
                        .build();
        when(engine.chat(any()))
                .thenReturn(
                        ChatResponse.builder()
                                .success(true)
                                .content("ok")
                                .platform("OPENAI")
                                .model("gpt")
                                .build());
        NodeOutput result =
                invoke(
                        node,
                        trustedInput(
                                Map.of(
                                        FieldKey.CHAT_TYPE.key(),
                                        "unknown",
                                        "tenantId",
                                        "1",
                                        "userId",
                                        2L,
                                        "messages",
                                        List.of(Map.of("role", "system", "content", "rules")),
                                        "query",
                                        "ignored")));
        assertTrue(result.isSuccess());
        verify(engine)
                .chat(
                        argThat(
                                request ->
                                        "OPENAI".equals(request.getPlatform())
                                                && "gpt".equals(request.getModel())));

        LlmCallNode template =
                LlmCallNode.builder()
                        .chatEngine(engine)
                        .config(LlmCallConfig.builder().promptTemplate("hello {name}").build())
                        .build();
        invoke(template, trustedInput(Map.of("name", "Ada")));
        LlmCallNode.builder()
                .chatEngine(engine)
                .config(LlmCallConfig.builder().stream(true).build())
                .build();
        when(engine.stream(any())).thenReturn(Flux.error(new IllegalStateException("stream down")));
        NodeOutput streamFailure =
                invoke(
                        LlmCallNode.builder()
                                .chatEngine(engine)
                                .config(LlmCallConfig.builder().stream(true).build())
                                .build(),
                        trustedInput(Map.of()));
        // 流出错时节点现在等流结束再返回失败输出，而不是旧实现那样先报成功、错误随后静默丢掉。
        assertFalse(streamFailure.isSuccess());
        assertEquals("LLM 调用失败，请稍后重试（原因：stream down）", streamFailure.getMsg());
    }

    @Test
    void llmNodeCoversSyncFailureValidationAndStructuredStreamEvents() throws Exception {
        ChatEngine engine = mock(ChatEngine.class);
        assertThrows(IllegalStateException.class, () -> LlmCallNode.builder().build());
        LlmCallNode node =
                LlmCallNode.builder().chatEngine(engine).config(new LlmCallConfig()).build();
        when(engine.chat(any()))
                .thenReturn(
                        ChatResponse.builder()
                                .success(false)
                                .errorMessage("provider rejected")
                                .build());
        NodeOutput failure = invoke(node, trustedInput(Map.of()));
        assertFalse(failure.isSuccess());
        assertEquals("LLM 调用失败，请稍后重试（原因：provider rejected）", failure.getMsg());
        NodeOutput invalidTenant =
                invoke(node, NodeInput.fromMap(Map.of("tenantId", 0L, "userId", 2L)));
        assertFalse(invalidTenant.isSuccess());
        assertEquals("LLM 调用节点执行失败，请稍后重试", invalidTenant.getMsg());

        LlmCallNode stream =
                LlmCallNode.builder()
                        .chatEngine(engine)
                        .config(LlmCallConfig.builder().stream(true).build())
                        .build();
        when(engine.stream(any()))
                .thenReturn(
                        Flux.just(
                                ChatResponse.builder()
                                        .eventType("REASONING_DELTA")
                                        .reasoningContent("think")
                                        .build(),
                                ChatResponse.builder().eventType("DELTA").content("answer").build(),
                                ChatResponse.builder().eventType("DELTA").content(null).build(),
                                ChatResponse.builder()
                                        .eventType("OTHER")
                                        .content("ignored")
                                        .build()));
        NodeOutput streamed =
                invoke(
                        stream,
                        trustedInput(
                                Map.of(
                                        "tenantId",
                                        "1",
                                        "userId",
                                        "2",
                                        "query",
                                        "hello",
                                        "messages",
                                        List.of(
                                                com.shiyu.ai.model.contract.model.ChatMessage.text(
                                                        "user", "hi"),
                                                "ignored"))));
        assertTrue(streamed.isSuccess());
        assertEquals(Boolean.TRUE, streamed.getData(FieldKey.STREAM, null));
        // 流式节点必须等流结束才返回，返回时 CONTENT 已是完整答案；
        // 旧实现返回的活生成器无人消费，还会破坏检查点序列化。
        assertEquals("answer", streamed.getData(FieldKey.CONTENT, null));
        // STREAMING_GENERATOR 常量已删除：流式节点不再向 state 写活生成器，用旧字符串键断言其不存在。
        assertNull(streamed.getData("_streaming_generator", null));
    }

    private static NodeInput trustedInput(Map<String, Object> data) {
        return NodeInput.fromMap(NodeActorContext.bind(TRUSTED_ACTOR, data));
    }

    @Test
    void toolNodeNormalizesNonSerializableResultBeforeGraphCheckpoint() throws Exception {
        /** 模拟不实现序列化接口的工具返回值。 */
        record ToolPayload(String answer) {}
        ToolService tools = mock(ToolService.class);
        ToolCallNode node = ToolCallNode.builder().toolService(tools)
                .config(ToolCallConfig.builder().toolName("search").build()).build();
        when(tools.execute(eq("search"), any()))
                .thenReturn(new ToolService.ToolExecutionResult(
                        true, new ToolPayload("found"), null));

        NodeOutput output = invoke(node, NodeInput.fromMap(Map.of("query", "example")));

        assertTrue(output.isSuccess());
        assertEquals(Map.of("answer", "found"), output.getData(FieldKey.TOOL_RESULT.key(), null));
    }

    @Test
    void nestedAgentFailureAndCancellationDoNotBecomeSuccessfulNodeResults() throws Exception {
        AgentRuntime runtime = mock(AgentRuntime.class);
        AgentCallConfig config = new AgentCallConfig();
        config.setTargetAgentId("child");
        AgentCallNode node = AgentCallNode.builder().config(config).agentRuntime(runtime).build();
        Execution failed = new Execution("child", "v1", Map.of());
        failed.start();
        failed.fail("private child error");
        Execution cancelled = new Execution("child", "v1", Map.of());
        cancelled.start();
        cancelled.cancel();
        when(runtime.execute(eq(TRUSTED_ACTOR), eq("child"), any()))
                .thenReturn(failed, cancelled);

        NodeOutput failedOutput = invoke(node, trustedInput(Map.of()));
        NodeOutput cancelledOutput = invoke(node, trustedInput(Map.of()));

        assertFalse(failedOutput.isSuccess());
        assertFalse(cancelledOutput.isSuccess());
        assertNull(failedOutput.getData("agentResult", null));
        assertFalse(failedOutput.getMsg().contains("private child error"));
    }

    @Test
    void agentCallRejectsCyclesAndExcessiveNesting() throws Exception {
        AgentRuntime runtime = mock(AgentRuntime.class);
        Execution completed = new Execution("child", "v1", Map.of());
        completed.start();
        completed.complete(Map.of("answer", "ok"));
        when(runtime.execute(any(), anyString(), anyString(), any())).thenReturn(completed);

        // 自调用是环路：当前 Agent 就是目标 Agent。
        AgentCallConfig selfConfig = new AgentCallConfig();
        selfConfig.setTargetAgentId("child");
        AgentCallNode selfCall =
                AgentCallNode.builder().config(selfConfig).agentRuntime(runtime).build();
        NodeOutput selfResult = invoke(
                selfCall,
                trustedInput(Map.of("agentId", "child", "query", "hi")));
        assertFalse(selfResult.isSuccess());
        assertTrue(selfResult.getMsg().contains("环路"), "msg was: " + selfResult.getMsg());

        // A→B→A：目标已在调用链中。
        AgentCallConfig cycleConfig = new AgentCallConfig();
        cycleConfig.setTargetAgentId("a");
        AgentCallNode cycleCall =
                AgentCallNode.builder().config(cycleConfig).agentRuntime(runtime).build();
        NodeOutput cycleResult = invoke(
                cycleCall,
                trustedInput(Map.of(
                        "agentId", "b", "__agentCallChain", List.of("a", "b"), "query", "hi")));
        assertFalse(cycleResult.isSuccess());
        assertTrue(cycleResult.getMsg().contains("环路"), "msg was: " + cycleResult.getMsg());

        // 深度超限：链上已有 5 个 Agent，再嵌套一层被拒。
        AgentCallConfig deepConfig = new AgentCallConfig();
        deepConfig.setTargetAgentId("f");
        AgentCallNode deepCall =
                AgentCallNode.builder().config(deepConfig).agentRuntime(runtime).build();
        NodeOutput deepResult = invoke(
                deepCall,
                trustedInput(Map.of(
                        "agentId",
                        "e",
                        "__agentCallChain",
                        List.of("a", "b", "c", "d", "e"),
                        "query",
                        "hi")));
        assertFalse(deepResult.isSuccess());
        assertTrue(deepResult.getMsg().contains("深度超限"), "msg was: " + deepResult.getMsg());

        // 环路与超限都不触发 runtime 调用。
        verifyNoInteractions(runtime);

        // 4 层链 + 当前层调用第 5 层：放行，调用链透传给子 Agent。
        AgentCallConfig okConfig = new AgentCallConfig();
        okConfig.setTargetAgentId("e");
        okConfig.setTargetVersion("v1");
        AgentCallNode okCall =
                AgentCallNode.builder().config(okConfig).agentRuntime(runtime).build();
        NodeOutput okResult = invoke(
                okCall,
                trustedInput(Map.of(
                        "agentId",
                        "d",
                        "__agentCallChain",
                        List.of("a", "b", "c", "d"),
                        "query",
                        "hi")));
        assertTrue(okResult.isSuccess());
        verify(runtime).execute(
                any(),
                eq("e"),
                any(),
                argThat(childInput -> List.of("a", "b", "c", "d", "e")
                        .equals(childInput.get("__agentCallChain"))));
    }

    @Test
    void agentCallStripsCallChainFromChildResult() throws Exception {
        AgentRuntime runtime = mock(AgentRuntime.class);
        AgentCallConfig config = new AgentCallConfig();
        config.setTargetAgentId("child");
        config.setOutputKey("childOutput");
        AgentCallNode call = AgentCallNode.builder().config(config).agentRuntime(runtime).build();
        Execution completed = new Execution("child", "v1", Map.of());
        completed.start();
        Map<String, Object> childOutput = new java.util.HashMap<>();
        childOutput.put("answer", "ok");
        childOutput.put("__agentCallChain", List.of("parent", "child"));
        completed.complete(childOutput);
        when(runtime.execute(any(), eq("child"), any())).thenReturn(completed);

        NodeOutput output = invoke(call, trustedInput(Map.of("agentId", "parent", "query", "hi")));

        assertTrue(output.isSuccess());
        assertEquals(Map.of("answer", "ok"), output.getData("childOutput", Map.of()));
    }

    @Test
    void configuredChildAgentAndVersionCannotBeRedirectedByInput() throws Exception {
        AgentRuntime runtime = mock(AgentRuntime.class);
        AgentCallConfig config = new AgentCallConfig();
        config.setTargetAgentId("allowed-child");
        config.setTargetVersion("v1");
        AgentCallNode node = AgentCallNode.builder().config(config).agentRuntime(runtime).build();
        Execution completed = new Execution("allowed-child", "v1", Map.of());
        completed.start();
        completed.complete(Map.of("answer", "ok"));
        when(runtime.execute(eq(TRUSTED_ACTOR), eq("allowed-child"), eq("v1"), any()))
                .thenReturn(completed);

        NodeOutput output = invoke(node, trustedInput(Map.of(
                FieldKey.TARGET_AGENT_ID.key(), "unapproved-child",
                FieldKey.TARGET_VERSION.key(), "v99",
                "query", "hello")));

        assertTrue(output.isSuccess());
        assertEquals("allowed-child", output.getData(FieldKey.TARGET_AGENT_ID.key(), null));
        assertEquals("v1", output.getData(FieldKey.TARGET_VERSION.key(), null));
        verify(runtime).execute(eq(TRUSTED_ACTOR), eq("allowed-child"), eq("v1"), any());
        verify(runtime, never()).execute(eq(TRUSTED_ACTOR), eq("unapproved-child"),
                anyString(), any());
    }

    @Test
    void dynamicChildTargetIsAvailableOnlyWhenTheNodeDoesNotConfigureOne() throws Exception {
        AgentRuntime runtime = mock(AgentRuntime.class);
        AgentCallNode node = AgentCallNode.builder().config(new AgentCallConfig())
                .agentRuntime(runtime).build();
        Execution completed = new Execution("selected-child", "v1", Map.of());
        completed.start();
        completed.complete(Map.of("answer", "ok"));
        when(runtime.execute(eq(TRUSTED_ACTOR), eq("selected-child"), eq("v1"), any()))
                .thenReturn(completed);

        NodeOutput output = invoke(node, trustedInput(Map.of(
                FieldKey.TARGET_AGENT_ID.key(), "selected-child",
                FieldKey.TARGET_VERSION.key(), "v1", "query", "hello")));

        assertTrue(output.isSuccess());
        verify(runtime).execute(eq(TRUSTED_ACTOR), eq("selected-child"), eq("v1"),
                argThat(childInput -> "hello".equals(childInput.get("query"))
                        && !childInput.containsKey(FieldKey.TARGET_AGENT_ID.key())
                        && !childInput.containsKey(FieldKey.TARGET_VERSION.key())));
    }

    @Test
    void childCallWithoutATargetOrSuccessfulExecutionNeverReportsSuccess() throws Exception {
        assertThrows(IllegalStateException.class, () -> AgentCallNode.builder().build());
        AgentRuntime runtime = mock(AgentRuntime.class);
        AgentCallNode noTarget = AgentCallNode.builder().agentRuntime(runtime).build();
        NodeOutput missingTarget = invoke(noTarget, trustedInput(Map.of()));
        assertFalse(missingTarget.isSuccess());
        NodeOutput blankTarget = invoke(noTarget, trustedInput(Map.of(
                FieldKey.TARGET_AGENT_ID.key(), "   ")));
        assertFalse(blankTarget.isSuccess());
        verifyNoInteractions(runtime);

        AgentCallConfig config = new AgentCallConfig();
        config.setTargetAgentId("child");
        AgentCallNode call = AgentCallNode.builder().config(config).agentRuntime(runtime).build();
        when(runtime.execute(eq(TRUSTED_ACTOR), eq("child"), any()))
                .thenReturn(null)
                .thenThrow(new IllegalStateException("private child detail"));

        assertFalse(invoke(call, trustedInput(Map.of())).isSuccess());
        NodeOutput failed = invoke(call, trustedInput(Map.of()));
        assertFalse(failed.isSuccess());
        assertFalse(failed.getMsg().contains("private child detail"));
    }

    @Test
    void shortTermMemorySlidingWindowTruncatesAndScopesByAgent() throws Exception {
        AgentExecutionContext context = new AgentExecutionContext();
        ShortTermMemoryNode windowed =
                ShortTermMemoryNode.builder()
                        .config(
                                ShortTermMemoryConfig.builder()
                                        .maxMessages(3)
                                        .enableSlidingWindow(true)
                                        .build())
                        .memoryService(context)
                        .build();
        NodeOutput third = null;
        for (int round = 1; round <= 3; round++) {
            third =
                    invoke(
                            windowed,
                            NodeInput.fromMap(
                                    Map.of(
                                            "sessionId", "s1",
                                            "agentId", "agent-a",
                                            "tenantId", 1L,
                                            "userId", 2L,
                                            "query", "q" + round,
                                            "content", "a" + round)));
        }
        // 滑动窗口按条截取最近 3 条（提问与回复各计一条），不是最近 3 轮。
        assertEquals(
                "assistant: a2\nuser: q3\nassistant: a3",
                third.getData(FieldKey.CONVERSATION_HISTORY.key(), ""));

        // 同一会话换 Agent 不串扰历史。
        NodeOutput otherAgent =
                invoke(
                        windowed,
                        NodeInput.fromMap(
                                Map.of(
                                        "sessionId", "s1",
                                        "agentId", "agent-b",
                                        "tenantId", 1L,
                                        "userId", 2L,
                                        "query", "qb",
                                        "content", "ab")));
        assertEquals(
                "user: qb\nassistant: ab",
                otherAgent.getData(FieldKey.CONVERSATION_HISTORY.key(), ""));

        // 关闭滑动窗口后不截断，maxMessages 不再限制回读条数。
        ShortTermMemoryNode unwindowed =
                ShortTermMemoryNode.builder()
                        .config(
                                ShortTermMemoryConfig.builder()
                                        .maxMessages(2)
                                        .enableSlidingWindow(false)
                                        .build())
                        .memoryService(context)
                        .build();
        NodeOutput all =
                invoke(
                        unwindowed,
                        NodeInput.fromMap(
                                Map.of(
                                        "sessionId", "s1",
                                        "agentId", "agent-a",
                                        "tenantId", 1L,
                                        "userId", 2L,
                                        "query", "q4",
                                        "content", "a4")));
        assertEquals(
                "user: q1\nassistant: a1\nuser: q2\nassistant: a2\n"
                        + "user: q3\nassistant: a3\nuser: q4\nassistant: a4",
                all.getData(FieldKey.CONVERSATION_HISTORY.key(), ""));
    }

    @Test
    void shortTermMemoryExpiryFiltersAndPrunesOldMessages() throws Exception {
        java.util.concurrent.atomic.AtomicLong now = new java.util.concurrent.atomic.AtomicLong(1_000_000L);
        java.time.Clock clock =
                new java.time.Clock() {
                    @Override
                    public java.time.ZoneId getZone() {
                        return java.time.ZoneOffset.UTC;
                    }

                    @Override
                    public java.time.Clock withZone(java.time.ZoneId zone) {
                        return this;
                    }

                    @Override
                    public java.time.Instant instant() {
                        return java.time.Instant.ofEpochMilli(now.get());
                    }
                };
        AgentExecutionContext context = new AgentExecutionContext(clock);
        ShortTermMemoryNode node =
                ShortTermMemoryNode.builder()
                        .config(
                                ShortTermMemoryConfig.builder()
                                        .enableSlidingWindow(false)
                                        .messageExpiryTime(1000L)
                                        .build())
                        .memoryService(context)
                        .build();
        java.util.function.Function<String, NodeOutput> round =
                suffix -> {
                    try {
                        return invoke(
                                node,
                                NodeInput.fromMap(
                                        Map.of(
                                                "sessionId", "s1",
                                                "agentId", "agent-a",
                                                "tenantId", 1L,
                                                "userId", 2L,
                                                "query", "q" + suffix,
                                                "content", "a" + suffix)));
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                };

        assertEquals(
                "user: q1\nassistant: a1",
                round.apply("1").getData(FieldKey.CONVERSATION_HISTORY.key(), ""));
        // 存活时长内：旧消息保留。
        now.addAndGet(500L);
        assertEquals(
                "user: q1\nassistant: a1\nuser: q2\nassistant: a2",
                round.apply("2").getData(FieldKey.CONVERSATION_HISTORY.key(), ""));
        // 超过 messageExpiryTime：q1/a1 与 q2/a2 均过期被过滤，只剩本轮。
        now.addAndGet(1500L);
        assertEquals(
                "user: q3\nassistant: a3",
                round.apply("3").getData(FieldKey.CONVERSATION_HISTORY.key(), ""));
        // 过期消息已从存储清理：放宽过期配置回读也不再出现。
        ShortTermMemoryNode noExpiry =
                ShortTermMemoryNode.builder()
                        .config(
                                ShortTermMemoryConfig.builder()
                                        .enableSlidingWindow(false)
                                        .messageExpiryTime(0L)
                                        .build())
                        .memoryService(context)
                        .build();
        now.addAndGet(60_000L);
        NodeOutput kept =
                invoke(
                        noExpiry,
                        NodeInput.fromMap(
                                Map.of(
                                        "sessionId", "s1",
                                        "agentId", "agent-a",
                                        "tenantId", 1L,
                                        "userId", 2L,
                                        "query", "q4",
                                        "content", "a4")));
        assertEquals(
                "user: q3\nassistant: a3\nuser: q4\nassistant: a4",
                kept.getData(FieldKey.CONVERSATION_HISTORY.key(), ""));
    }

    @Test
    void ragRetrievalRerankTopKCapsRequestedTopK() throws Exception {
        ActorContext actor = new ActorContext(new TenantId(1L), new UserId(2L), false);
        AtomicReference<KnowledgeRetrievalRequest> captured = new AtomicReference<>();
        KnowledgeRetrievalService retrieval = mock(KnowledgeRetrievalService.class);
        when(retrieval.retrieve(any()))
                .thenAnswer(
                        invocation -> {
                            captured.set(invocation.getArgument(0));
                            return new KnowledgeRetrievalResult(
                                    true, List.of(), List.of(), "", null);
                        });

        // 启用重排且 rerankTopK 小于 topK：请求 topK 被截到 rerankTopK，候选池不缩小。
        invokeRag(retrieval, actor, 20, 5, true, 2);
        assertEquals(2, captured.get().topK());
        assertEquals(20, captured.get().candidateTopK());

        // rerankTopK 大于 topK 时最终数量仍由 topK 决定。
        invokeRag(retrieval, actor, 20, 5, true, 10);
        assertEquals(5, captured.get().topK());

        // 关闭重排时 rerankTopK 不生效。
        invokeRag(retrieval, actor, 20, 5, false, 2);
        assertEquals(5, captured.get().topK());

        // rerankTopK 为 null 时不截断。
        invokeRag(retrieval, actor, 20, 5, true, null);
        assertEquals(5, captured.get().topK());

        // topK 大于候选数时，截断后候选数仍抬到原 topK，保持重排前召回池。
        invokeRag(retrieval, actor, 20, 50, true, 5);
        assertEquals(5, captured.get().topK());
        assertEquals(50, captured.get().candidateTopK());
    }

    private static void invokeRag(
            KnowledgeRetrievalService retrieval,
            ActorContext actor,
            int candidateTopK,
            int topK,
            boolean enableRerank,
            Integer rerankTopK)
            throws Exception {
        RagRetrievalNode node =
                RagRetrievalNode.builder()
                        .config(
                                RagRetrievalConfig.builder()
                                        .candidateTopK(candidateTopK)
                                        .topK(topK)
                                        .enableRerank(enableRerank)
                                        .rerankTopK(rerankTopK)
                                        .build())
                        .retrievalService(retrieval)
                        .build();
        assertTrue(
                invoke(
                                node,
                                NodeInput.fromMap(
                                        Map.of(
                                                "query", "q",
                                                "__knowledgeAccessContext", actor)))
                        .isSuccess());
    }

    @Test
    void toolCallNodeDoesNotDeclareResultCache() {
        ToolCallNode node =
                ToolCallNode.builder()
                        .config(ToolCallConfig.builder().toolName("search").build())
                        .toolService(mock(ToolService.class))
                        .build();
        // 工具无只读/幂等标记，结果不缓存：节点声明与注册表字段均不再提供 enableCache。
        assertTrue(
                node.getRequiredInputs().stream().noneMatch(p -> p.name().equals("enableCache")));
        assertTrue(
                NodeTypeRegistry.fieldMetas(NodeType.TOOL_CALL).stream()
                        .noneMatch(field -> field.getKey().equals("enableCache")));
    }

    @Test
    void outputFormatTextAndPlainTextAreEquivalent() throws Exception {
        for (String format : List.of("TEXT", "PLAIN_TEXT")) {
            OutputFormatNode raw =
                    OutputFormatNode.builder()
                            .config(OutputFormatConfig.builder().outputFormat(format).build())
                            .build();
            assertEquals(
                    "  hello   world ",
                    invoke(raw, NodeInput.fromMap(Map.of("content", "  hello   world ")))
                            .getData(FieldKey.FORMATTED_CONTENT.key(), null),
                    format);

            OutputFormatNode pretty =
                    OutputFormatNode.builder()
                            .config(
                                    OutputFormatConfig.builder()
                                            .outputFormat(format)
                                            .prettyPrint(true)
                                            .build())
                            .build();
            assertEquals(
                    "hello world",
                    invoke(pretty, NodeInput.fromMap(Map.of("content", " hello   world ")))
                            .getData(FieldKey.FORMATTED_CONTENT.key(), null),
                    format);

            OutputFormatNode templated =
                    OutputFormatNode.builder()
                            .config(
                                    OutputFormatConfig.builder()
                                            .outputFormat(format)
                                            .template("Result: {content}")
                                            .build())
                            .build();
            assertEquals(
                    "Result: done",
                    invoke(templated, NodeInput.fromMap(Map.of("content", "done")))
                            .getData(FieldKey.FORMATTED_CONTENT.key(), null),
                    format);
        }
        String description =
                OutputFormatNode.builder().build().getRequiredInputs().stream()
                        .filter(p -> p.name().equals("outputFormat"))
                        .findFirst()
                        .orElseThrow()
                        .description();
        assertTrue(description.contains("TEXT"));
        assertTrue(description.contains("PLAIN_TEXT"));
    }

    private static NodeOutput invoke(Object node, NodeInput input) throws Exception {
        Method method = node.getClass().getDeclaredMethod("doExecute", NodeInput.class);
        method.setAccessible(true);
        try {
            return (NodeOutput) method.invoke(node, input);
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof Exception checked) throw checked;
            if (cause instanceof Error error) throw error;
            throw exception;
        }
    }
}
