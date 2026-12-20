package com.shiyu.ai.knowledge.implementation.application.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeIngestionJobBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeIndexRebuildRepository;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStage;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStatus;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeIngestionJobRepository;

import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 覆盖摄取任务分页与未授权过滤、取消和重试状态流转，并拒绝状态已变更或任务缺失的取消。
 */
class KnowledgeJobServiceImplTest {
    @Test
    void pagesFiltersUnauthorizedJobsAndSupportsCancelRetryTransitions() {
        KnowledgeIngestionJobRepository repository = mock(KnowledgeIngestionJobRepository.class);
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        ActorContext actor = new ActorContext(new TenantId(3), new UserId(4), false);
        KnowledgeIngestionJobBO visible = job(1L, 7L, IngestionJobStatus.RUNNING);
        visible.setJobType("INGEST");
        visible.setLockVersion(4L);
        KnowledgeIngestionJobBO hidden = job(2L, 8L, IngestionJobStatus.RUNNING);
        KnowledgeIngestionJobBO cancelled = job(1L, 7L, IngestionJobStatus.CANCELLED);
        cancelled.setJobType("INGEST");
        cancelled.setLockVersion(5L);
        cancelled.setProgress(35);
        cancelled.setErrorMessage("previous attempt failed");
        cancelled.setFinishedTime(java.time.LocalDateTime.now());
        KnowledgeIngestionJobBO pending = job(1L, 7L, IngestionJobStatus.PENDING);
        pending.setJobType("INGEST");
        pending.setStage(IngestionJobStage.QUEUED);
        pending.setProgress(0);
        pending.setLockVersion(6L);
        KnowledgeIngestionJobBO succeeded = job(1L, 7L, IngestionJobStatus.SUCCEEDED);
        KnowledgeIngestionJobBO running = job(1L, 7L, IngestionJobStatus.RUNNING);
        when(spaces.visibleSpaceIds(actor)).thenReturn(List.of(7L));
        when(repository.pageJobsByVisibleSpaces(actor.tenantId(), 1, 10, List.of(7L), null))
                .thenReturn(new PageData<>(List.of(visible), 1));
        when(repository.findJob(actor.tenantId(), 1L))
                .thenReturn(visible, visible, cancelled, pending, succeeded, running);
        when(repository.cancelIngestionJob(actor.tenantId(), visible)).thenReturn(true);
        when(repository.cancelIngestionJob(actor.tenantId(), pending)).thenReturn(true);
        doNothing().when(spaces).requireAccess(eq(7L), any(), eq(actor));
        doThrow(new ServiceException("denied"))
                .when(spaces)
                .requireAccess(eq(8L), any(), eq(actor));
        KnowledgeJobServiceImpl service = new KnowledgeJobServiceImpl(
                        repository, mock(KnowledgeIndexRebuildRepository.class), spaces);
        var jobPage = service.page(actor, 1, 10, null, null);
        assertEquals(1, jobPage.getItems().size());
        assertEquals(1, jobPage.getTotal());
        assertNotNull(service.get(actor, 1L));
        service.cancel(actor, 1L);
        verify(repository).cancelIngestionJob(actor.tenantId(), visible);
        service.retry(actor, 1L);
        verify(repository)
                .updateJob(
                        eq(actor.tenantId()),
                        argThat(
                                retried ->
                                        retried.getJobStatus() == IngestionJobStatus.PENDING
                                                && retried.getStage() == IngestionJobStage.QUEUED
                                                && Integer.valueOf(0).equals(retried.getProgress())
                                                && retried.getErrorMessage() == null
                                                && retried.getFinishedTime() == null
                                                && retried.getLockVersion() == 6L));
        service.cancel(actor, 1L);
        verify(repository).cancelIngestionJob(actor.tenantId(), pending);
        assertThrows(ServiceException.class, () -> service.cancel(actor, 1L));
        assertThrows(ServiceException.class, () -> service.retry(actor, 1L));
        assertThrows(ServiceException.class, () -> service.page(null, 1, 10, null, null));
    }

    @Test
    void rejectsCancelWhenPersistedJobStateHasChanged() {
        KnowledgeIngestionJobRepository repository = mock(KnowledgeIngestionJobRepository.class);
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        ActorContext actor = new ActorContext(new TenantId(3), new UserId(4), false);
        KnowledgeIngestionJobBO stale = job(1L, 7L, IngestionJobStatus.RUNNING);
        stale.setJobType("INGEST");
        stale.setLockVersion(4L);
        when(repository.findJob(actor.tenantId(), 1L)).thenReturn(stale);
        when(repository.cancelIngestionJob(actor.tenantId(), stale)).thenReturn(false);
        KnowledgeJobServiceImpl service = new KnowledgeJobServiceImpl(
                        repository, mock(KnowledgeIndexRebuildRepository.class), spaces);

        ServiceException failure =
                assertThrows(ServiceException.class, () -> service.cancel(actor, 1L));

        assertEquals("任务状态已变化，请刷新后重试", failure.getMessage());
        verify(repository).cancelIngestionJob(actor.tenantId(), stale);
        verify(repository, never()).updateJob(any(), any());
    }

    @Test
    void missingJobsAndSpaceAccessFailuresAreRejected() {
        KnowledgeIngestionJobRepository repository = mock(KnowledgeIngestionJobRepository.class);
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        ActorContext actor = new ActorContext(new TenantId(3), new UserId(4), false);
        when(repository.findJob(actor.tenantId(), 9L)).thenReturn(null);
        KnowledgeJobServiceImpl service = new KnowledgeJobServiceImpl(
                        repository, mock(KnowledgeIndexRebuildRepository.class), spaces);
        assertThrows(ServiceException.class, () -> service.get(actor, 9L));
        assertThrows(ServiceException.class, () -> service.cancel(actor, 9L));
        assertThrows(ServiceException.class, () -> service.retry(actor, 9L));
    }

    private static KnowledgeIngestionJobBO job(Long id, Long space, IngestionJobStatus status) {
        KnowledgeIngestionJobBO job = new KnowledgeIngestionJobBO();
        job.setId(id);
        job.setSpaceId(space);
        job.setJobStatus(status);
        job.setStage(IngestionJobStage.QUEUED);
        job.setProgress(1);
        job.setAttempts(1);
        job.setMaxAttempts(3);
        return job;
    }
}
