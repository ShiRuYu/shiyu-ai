package com.shiyu.ai.agent.implementation.web;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.agent.implementation.request.EdgeRequest;
import com.shiyu.ai.agent.implementation.request.GraphConfigRequest;
import com.shiyu.ai.agent.implementation.request.NodeConfigRequest;
import com.shiyu.ai.agent.implementation.request.VersionRequest;
import com.shiyu.ai.agent.implementation.service.AgentGraphEditService;
import com.shiyu.ai.agent.implementation.service.AgentVersionService;
import com.shiyu.ai.agent.implementation.vo.AgentVersionDetailVO;
import com.shiyu.ai.agent.implementation.vo.AgentVersionVO;
import com.shiyu.ai.agent.implementation.vo.GraphValidationVO;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;

/**
 * 验证 智能体 Version Controller Coverage 相关功能、边界条件、异常路径和协作行为。
 */
class AgentVersionControllerCoverageTest {
    @Test
    void coversVersionLifecycleGraphNodesEdgesAndCanvas() {
        AgentVersionService service = mock(AgentVersionService.class);
        AgentGraphEditService graphService = mock(AgentGraphEditService.class);
        AgentVersionController controller = new AgentVersionController(service, graphService);
        ActorContext actor = new ActorContext(new TenantId(7L), new UserId(9L), false);
        AgentVersionDetailVO detail = new AgentVersionDetailVO();
        when(service.copyVersion(eq(actor), eq("a1"), any())).thenReturn(new AgentVersionVO());
        when(graphService.getGraphConfig(actor, "a1", 1L)).thenReturn(detail);
        when(graphService.updateGraphConfig(eq(actor), eq("a1"), eq(1L), any())).thenReturn(detail);
        when(graphService.validateGraphConfig(any())).thenReturn(new GraphValidationVO());
        when(graphService.getCanvasConfig(actor, "a1", 1L)).thenReturn("{}");
        VersionRequest version = new VersionRequest();
        GraphConfigRequest graph = new GraphConfigRequest();
        NodeConfigRequest node = new NodeConfigRequest();
        EdgeRequest edge = new EdgeRequest();
        try (var ignored = mockStatic(ActorContextHttpAdapter.class)) {
            ignored.when(ActorContextHttpAdapter::currentActor).thenReturn(actor);
            assertTrue(controller.publish("a1", 1L).isSuccess());
            assertTrue(controller.archive("a1", 1L).isSuccess());
            assertTrue(controller.activate("a1", 1L).isSuccess());
            assertTrue(controller.copy("a1", version).isSuccess());
            assertTrue(controller.getGraph("a1", 1L).isSuccess());
            assertTrue(controller.updateGraph("a1", 1L, graph).isSuccess());
            assertTrue(controller.validate("a1", 1L, graph).isSuccess());
            assertTrue(controller.addNode("a1", 1L, node).isSuccess());
            assertTrue(controller.updateNode("a1", 1L, "n1", node).isSuccess());
            assertTrue(controller.deleteNode("a1", 1L, "n1").isSuccess());
            assertTrue(controller.addEdge("a1", 1L, edge).isSuccess());
            assertTrue(controller.deleteEdge("a1", 1L, "n1", "n2").isSuccess());
            assertTrue(controller.getCanvas("a1", 1L).isSuccess());
            assertTrue(controller.updateCanvas("a1", 1L, "{}").isSuccess());
        }
    }

    @Test
    void mapsMissingVersionsAndMutationFailures() {
        AgentVersionService service = mock(AgentVersionService.class);
        AgentGraphEditService graphService = mock(AgentGraphEditService.class);
        AgentVersionController controller = new AgentVersionController(service, graphService);
        ActorContext actor = new ActorContext(new TenantId(7L), new UserId(9L), false);
        when(graphService.getGraphConfig(any(), anyString(), anyLong())).thenReturn(null);
        doThrow(new IllegalStateException())
                .when(service)
                .publishVersion(any(), anyString(), anyLong());
        doThrow(new IllegalStateException())
                .when(service)
                .archiveVersion(any(), anyString(), anyLong());
        doThrow(new IllegalStateException())
                .when(service)
                .activateVersion(any(), anyString(), anyLong());
        when(service.copyVersion(any(), anyString(), any())).thenThrow(new IllegalStateException());
        when(graphService.updateGraphConfig(any(), anyString(), anyLong(), any()))
                .thenThrow(new IllegalStateException());
        doThrow(new IllegalStateException())
                .when(graphService)
                .addNode(any(), anyString(), anyLong(), any());
        doThrow(new IllegalStateException())
                .when(graphService)
                .updateNode(any(), anyString(), anyLong(), anyString(), any());
        doThrow(new IllegalStateException())
                .when(graphService)
                .deleteNode(any(), anyString(), anyLong(), anyString());
        doThrow(new IllegalStateException())
                .when(graphService)
                .addEdge(any(), anyString(), anyLong(), any());
        doThrow(new IllegalStateException())
                .when(graphService)
                .deleteEdge(any(), anyString(), anyLong(), anyString(), anyString());
        doThrow(new IllegalStateException())
                .when(graphService)
                .updateCanvasConfig(any(), anyString(), anyLong(), anyString());
        try (var ignored = mockStatic(ActorContextHttpAdapter.class)) {
            ignored.when(ActorContextHttpAdapter::currentActor).thenReturn(actor);
            assertFalse(controller.getGraph("a", 1L).isSuccess());
            assertFalse(controller.publish("a", 1L).isSuccess());
            assertFalse(controller.archive("a", 1L).isSuccess());
            assertFalse(controller.activate("a", 1L).isSuccess());
            assertFalse(controller.copy("a", new VersionRequest()).isSuccess());
            assertFalse(controller.updateGraph("a", 1L, new GraphConfigRequest()).isSuccess());
            assertFalse(controller.addNode("a", 1L, new NodeConfigRequest()).isSuccess());
            assertFalse(controller.updateNode("a", 1L, "n", new NodeConfigRequest()).isSuccess());
            assertFalse(controller.deleteNode("a", 1L, "n").isSuccess());
            assertFalse(controller.addEdge("a", 1L, new EdgeRequest()).isSuccess());
            assertFalse(controller.deleteEdge("a", 1L, "n1", "n2").isSuccess());
            assertFalse(controller.updateCanvas("a", 1L, "{}").isSuccess());
        }
    }
}
