package com.shiyu.ai.agent.implementation.web;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

import com.shiyu.ai.agent.implementation.request.IntentDefRequest;
import com.shiyu.ai.agent.implementation.service.IntentDefService;
import com.shiyu.ai.agent.implementation.vo.IntentDefVO;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 验证意图定义控制器 CRUD 与缺失详情映射。
 */
class IntentDefControllerCoverageTest {
    @Test
    void coversIntentCrudAndMissingDetail() {
        var service = mock(IntentDefService.class);
        var controller = new IntentDefController(service);
        var actor = new ActorContext(new TenantId(7L), new UserId(9L), false);
        var request = new IntentDefRequest();
        when(service.pageView(actor, 1, 10, "a", "n", "c", "cat"))
                .thenReturn(new PageData<>(List.of(new IntentDefVO()), 1L));
        when(service.detailView(actor, 1L)).thenReturn(new IntentDefVO()).thenReturn(null);
        when(service.create(actor, request)).thenReturn(new IntentDefVO());
        when(service.update(actor, 1L, request)).thenReturn(new IntentDefVO());
        when(service.listAllOptions(actor)).thenReturn(List.of());
        try (var mocked = mockStatic(ActorContextHttpAdapter.class)) {
            mocked.when(ActorContextHttpAdapter::currentActor).thenReturn(actor);
            assertTrue(controller.page("a", "n", "c", "cat", 1, 10).isSuccess());
            assertTrue(controller.detail(1L).isSuccess());
            assertFalse(controller.detail(1L).isSuccess());
            assertTrue(controller.create(request).isSuccess());
            assertTrue(controller.update(1L, request).isSuccess());
            assertTrue(controller.delete(1L).isSuccess());
            assertTrue(controller.deleteBatch(List.of(1L)).isSuccess());
            assertTrue(controller.options().isSuccess());
        }
        verify(service).deleteById(actor, 1L);
        verify(service).deleteByIds(actor, List.of(1L));
    }
}
