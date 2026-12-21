package com.shiyu.ai.agent.implementation.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.agent.contract.runtime.AiRun;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.agent.implementation.runtime.model.AiAppVersion;
import com.shiyu.ai.agent.implementation.runtime.port.AgentRuntime;
import com.shiyu.ai.agent.implementation.runtime.service.AiAppService;
import com.shiyu.ai.agent.implementation.runtime.service.AiRuntimeService;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.Map;

/**
 * 验证已发布 App 同步执行把 prompt 同时写入 query（节点实际读取的键）、
 * 透传版本配置的 platform/model，并返回可读 content。
 */
class AiAppControllerExecuteTest {

    @Test
    void executeAppWritesQueryAndReturnsContent() {
        AiAppService apps = mock(AiAppService.class);
        AiRuntimeService runtime = mock(AiRuntimeService.class);
        AgentRuntime agents = mock(AgentRuntime.class);
        AiAppController controller = new AiAppController(apps, runtime, agents);
        ActorContext actor = new ActorContext(new TenantId(1L), new UserId(2L), true);
        AiAppVersion version =
                new AiAppVersion(
                        "knowledge-qa-v1",
                        "knowledge-qa-app",
                        new TenantId(1L),
                        "1.0.0",
                        "{\"platform\":\"default\",\"agentId\":\"rag-knowledge-agent\","
                                + "\"agentVersion\":\"v1.0.0\"}",
                        "PUBLISHED",
                        Instant.now(),
                        Instant.now());
        when(apps.requirePublishedVersion("knowledge-qa-app", new TenantId(1L), 2L))
                .thenReturn(version);
        Execution execution = new Execution("rag-knowledge-agent", "v1.0.0", Map.of());
        execution.start();
        execution.complete(Map.of("query", "什么是光合作用", "content", "光合作用是……"));
        when(agents.execute(eq(actor), eq("rag-knowledge-agent"), eq("v1.0.0"), anyMap()))
                .thenReturn(execution);
        AiRun run = mock(AiRun.class);
        when(run.id()).thenReturn("run-1");
        when(runtime.requireExecutionRun(execution.getExecutionId(), new TenantId(1L), 2L))
                .thenReturn(run);

        AiAppController.AppExecutionRequest request =
                new AiAppController.AppExecutionRequest();
        request.setPrompt("什么是光合作用");
        try (var ignored = mockStatic(ActorContextHttpAdapter.class)) {
            ignored.when(ActorContextHttpAdapter::currentActor).thenReturn(actor);
            ignored.when(ActorContextHttpAdapter::tenantId).thenReturn(1L);
            ignored.when(ActorContextHttpAdapter::userId).thenReturn(2L);
            var result = controller.executeApp("knowledge-qa-app", request);
            assertTrue(result.isSuccess());
            assertEquals("光合作用是……", result.getData().get("content"));
        }
        ArgumentCaptor<Map<String, Object>> input = ArgumentCaptor.forClass(Map.class);
        verify(agents).execute(eq(actor), eq("rag-knowledge-agent"), eq("v1.0.0"),
                input.capture());
        assertEquals("什么是光合作用", input.getValue().get("query"));
        assertEquals("什么是光合作用", input.getValue().get("prompt"));
        assertEquals("default", input.getValue().get("platform"));
        assertTrue(input.getValue().containsKey("sessionId"));
    }

    @Test
    void outputContentFallsBackToFormattedContent() {
        assertEquals("格式化", AiAppController.outputContent(
                Map.of("formattedContent", "格式化", "messages", "消息")));
        assertEquals(null, AiAppController.outputContent(Map.of("query", "x")));
    }
}
