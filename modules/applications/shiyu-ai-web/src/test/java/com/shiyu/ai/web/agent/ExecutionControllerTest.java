package com.shiyu.ai.web.agent;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cn.dev33.satoken.annotation.SaCheckPermission;

import com.shiyu.ai.agent.implementation.runtime.port.AgentRuntime;
import com.shiyu.ai.agent.implementation.web.ExecutionController;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.foundation.context.UserContextHolder;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import reactor.core.publisher.Flux;

import java.util.Map;

/**
 * 验证执行控制器：流式事件暴露真实 executionId，暂停/恢复/取消等变更操作要求执行权限。
 */
@Tag("dev")
class ExecutionControllerTest {

    @AfterEach
    void clearUserContext() {
        UserContextHolder.clearContext();
    }

    @Test
    void streamEventsExposeTheActualExecutionId() {
        UserContext context = new UserContext();
        context.setUserId(2L);
        context.setCurrentTenantId(1L);
        context.setCurrentRoleId(1L);
        context.setCurrentRoleCode("super");
        UserContextHolder.setContext(context);

        AgentRuntime runtime = mock(AgentRuntime.class);
        when(runtime.executeStream(any(), eq("agent-1"), any()))
                .thenReturn(Flux.just(Map.of("executionId", "execution-1", "node", "start")));
        ExecutionController controller = new ExecutionController(runtime);

        var result = controller.executeStream("agent-1", Map.of("message", "hello")).blockFirst();

        assertEquals(200, result.getCode());
        assertEquals("execution-1", result.getData().get("executionId"));
        assertEquals("execution-1", ((Map<?, ?>) result.getData().get("data")).get("executionId"));
    }

    @Test
    void lifecycleMutationsRequireExecutionPermission() throws NoSuchMethodException {
        for (String method : new String[] {"pause", "resume", "cancel"}) {
            SaCheckPermission permission =
                    ExecutionController.class
                            .getMethod(method, String.class)
                            .getAnnotation(SaCheckPermission.class);
            assertNotNull(permission, method);
            assertArrayEquals(new String[] {"agent:execute"}, permission.value(), method);
        }
    }
}
