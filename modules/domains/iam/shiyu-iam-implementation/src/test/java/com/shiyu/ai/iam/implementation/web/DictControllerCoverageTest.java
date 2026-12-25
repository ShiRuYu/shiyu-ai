package com.shiyu.ai.iam.implementation.web;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.iam.implementation.request.DictPageRequest;
import com.shiyu.ai.iam.implementation.request.DictRequest;
import com.shiyu.ai.iam.implementation.service.DictService;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 覆盖字典控制器查询、变更与删除端点的映射。
 */
class DictControllerCoverageTest {
    private final DictService service = mock(DictService.class);
    private final DictController controller = new DictController(service);

    @BeforeEach
    void actor() {
        UserContext context = new UserContext();
        context.setUserId(8L);
        context.setCurrentTenantId(7L);
        context.setHomeTenantId(7L);
        UserContextHolder.setContext(context);
    }

    @AfterEach
    void clear() {
        UserContextHolder.clearContext();
    }

    @Test
    void mapsDictionaryQueriesMutationsAndDeletes() {
        DictPageRequest page = new DictPageRequest();
        DictRequest request = new DictRequest();
        when(service.pageView(any(), any(), any())).thenReturn(new PageData<>(List.of(), 0L));
        when(service.byTypeView(any(), eq("theme"))).thenReturn(List.of());
        assertTrue(controller.getDictList(page).isSuccess());
        assertTrue(controller.getDictByType("theme").isSuccess());
        assertTrue(controller.createDict(request).isSuccess());
        assertTrue(controller.updateDict(1L, request).isSuccess());
        controller.deleteDict(1L);
        controller.deleteDicts(List.of(1L, 2L));
        verify(service).deleteByIds(any(), eq(List.of(1L, 2L)));
    }
}
