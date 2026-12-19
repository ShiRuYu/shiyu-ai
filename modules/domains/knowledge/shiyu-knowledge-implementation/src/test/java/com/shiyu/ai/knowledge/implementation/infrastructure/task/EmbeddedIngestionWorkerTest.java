package com.shiyu.ai.knowledge.implementation.infrastructure.task;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;
import com.shiyu.ai.common.thread.api.ThreadPoolManager;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.knowledge.implementation.application.port.document.DocumentParser;
import com.shiyu.ai.knowledge.implementation.application.port.document.DocumentParserRegistry;
import com.shiyu.ai.knowledge.implementation.application.service.rag.DocumentIngestionService;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentVersionBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeIngestionJobBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentVersionRepository;
import com.shiyu.ai.knowledge.implementation.domain.DocumentParseStatus;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStage;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStatus;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeIngestionJobRepository;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;

/**
 * 验证 Embedded Ingestion Worker 相关功能、边界条件、异常路径和协作行为。
 */
class EmbeddedIngestionWorkerTest {
    @Test
    void bindsJobTenantAndReleasesCapacityWhenClaimFails() throws Exception {
        KnowledgeIngestionJobRepository enterprise = mock(KnowledgeIngestionJobRepository.class);
        KnowledgeDocumentVersionRepository versions = mock(KnowledgeDocumentVersionRepository.class);
        EmbeddedIngestionWorker worker =
                worker(
                        enterprise,
                        versions,
                        mock(KnowledgeDocumentRepository.class),
                        mock(DocumentIngestionService.class),
                        mock(ObjectStorage.class),
                        mock(ContentSecurityScanner.class),
                        List.of(),
                        mock(ScheduledExecutorService.class),
                        mock(ThreadPoolManager.class));
        Set<Long> inFlight = new java.util.HashSet<>(Set.of(17L));
        set(worker, "inFlight", inFlight);
        doAnswer(
                        invocation -> {
                            assertEquals(new TenantId(10L), TenantScope.require());
                            throw new IllegalStateException("database unavailable");
                        })
                .when(enterprise)
                .claimIngestionJob(new TenantId(10L), 17L);
        TenantScope.set(new TenantId(99L));
        try {
            Exception failure =
                    assertThrows(
                            Exception.class, () -> invokeExecute(worker, new TenantId(10L), 17L));
            assertEquals("database unavailable", failure.getCause().getMessage());
            assertEquals(new TenantId(99L), TenantScope.require());
            assertFalse(inFlight.contains(17L));
        } finally {
            TenantScope.clear();
        }
        when(enterprise.claimIngestionJob(new TenantId(10L), 18L))
                .thenAnswer(
                        invocation -> {
                            assertEquals(new TenantId(10L), TenantScope.require());
                            return null;
                        });
        invokeExecute(worker, new TenantId(10L), 18L);
        assertTrue(TenantScope.current().isEmpty());
    }

    @Test
    void initializesRecoversStaleJobsAndPollsPendingJobs() throws Exception {
        KnowledgeIngestionJobRepository enterprise = mock(KnowledgeIngestionJobRepository.class);
        KnowledgeDocumentVersionRepository versions = mock(KnowledgeDocumentVersionRepository.class);
        KnowledgeDocumentRepository documents = mock(KnowledgeDocumentRepository.class);
        ThreadPoolManager pools = mock(ThreadPoolManager.class);
        ScheduledExecutorService scheduler = mock(ScheduledExecutorService.class);
        ExecutorService executor = mock(ExecutorService.class);
        KnowledgeIngestionJobBO stale = job(1L, 7L, 8L, 9L, IngestionJobStatus.RUNNING, 10, 3);
        stale.setLockVersion(1L);
        when(enterprise.findStaleJobs(any())).thenReturn(List.of(stale));
        when(enterprise.recoverStaleIngestionJob(eq(new TenantId(10L)), eq(stale), any()))
                .thenAnswer(
                        invocation -> {
                            assertEquals(new TenantId(10L), TenantScope.require());
                            return true;
                        });
        when(pools.getExecutor("knowledge-ingestion")).thenReturn(executor);
        when(scheduler.scheduleWithFixedDelay(any(Runnable.class), anyLong(), anyLong(), any()))
                .thenReturn(null);
        EmbeddedIngestionWorker worker =
                worker(
                        enterprise,
                        versions,
                        documents,
                        mock(DocumentIngestionService.class),
                        mock(ObjectStorage.class),
                        mock(ContentSecurityScanner.class),
                        List.of(),
                        scheduler,
                        pools);
        set(worker, "concurrency", 2);
        set(worker, "pollDelayMs", 0L);
        worker.initialize();
        assertTrue(TenantScope.current().isEmpty());
        verify(enterprise).recoverStaleIngestionJob(eq(new TenantId(10L)), eq(stale), any());
        worker.initialize();
        verify(pools, times(1)).getExecutor("knowledge-ingestion");
    }

    @Test
    void pollHonorsCapacityAndClaimsOnlyJobsWithValidTenant() throws Exception {
        KnowledgeIngestionJobRepository enterprise = mock(KnowledgeIngestionJobRepository.class);
        KnowledgeDocumentVersionRepository versions = mock(KnowledgeDocumentVersionRepository.class);
        ExecutorService executor = mock(ExecutorService.class);
        KnowledgeIngestionJobBO pending = job(5L, 7L, 8L, 9L, IngestionJobStatus.PENDING, 0, 2);
        when(enterprise.pollPendingJobs(2)).thenReturn(List.of(pending));
        EmbeddedIngestionWorker worker =
                worker(
                        enterprise,
                        versions,
                        mock(KnowledgeDocumentRepository.class),
                        mock(DocumentIngestionService.class),
                        mock(ObjectStorage.class),
                        mock(ContentSecurityScanner.class),
                        List.of(),
                        mock(ScheduledExecutorService.class),
                        mock(ThreadPoolManager.class));
        set(worker, "executor", executor);
        set(worker, "concurrency", 2);
        Method poll = EmbeddedIngestionWorker.class.getDeclaredMethod("poll");
        poll.setAccessible(true);
        poll.invoke(worker);
        verify(enterprise).pollPendingJobs(2);
        verify(executor).submit(any(Runnable.class));
        set(worker, "concurrency", 0);
        poll.invoke(worker);
        verify(enterprise, times(1)).pollPendingJobs(2);
    }

    @Test
    void executesSuccessfulJobWithTenantScopedDependencies() throws Exception {
        KnowledgeIngestionJobRepository enterprise = mock(KnowledgeIngestionJobRepository.class);
        KnowledgeDocumentVersionRepository versions = mock(KnowledgeDocumentVersionRepository.class);
        KnowledgeDocumentRepository documents = mock(KnowledgeDocumentRepository.class);
        DocumentIngestionService ingestion = mock(DocumentIngestionService.class);
        ObjectStorage storage = mock(ObjectStorage.class);
        ContentSecurityScanner scanner = mock(ContentSecurityScanner.class);
        DocumentParser parser = mock(DocumentParser.class);
        KnowledgeIngestionJobBO job = job(2L, 7L, 8L, 9L, IngestionJobStatus.PENDING, 0, 3);
        KnowledgeDocumentBO document = document(8L, "TXT");
        KnowledgeDocumentVersionBO version = version(9L, "obj");
        stubClaim(enterprise, job);
        when(documents.selectById(new TenantId(10L), 8L)).thenReturn(document);
        when(versions.findVersion(new TenantId(10L), 9L)).thenReturn(version);
        when(parser.getSupportedFormat()).thenReturn("txt");
        when(parser.parse(any(byte[].class)))
                .thenReturn(new DocumentParser.ParseResult("parsed", "hello", ""));
        when(storage.open("obj"))
                .thenReturn(
                        new ObjectStorage.ReadableObject(
                                new ByteArrayInputStream("hello".getBytes()),
                                "a.txt",
                                "text/plain",
                                5));
        EmbeddedIngestionWorker worker =
                worker(
                        enterprise,
                        versions,
                        documents,
                        ingestion,
                        storage,
                        scanner,
                        List.of(parser),
                        mock(ScheduledExecutorService.class),
                        mock(ThreadPoolManager.class));

        invokeExecute(worker, new TenantId(10L), 2L);
        assertEquals(IngestionJobStatus.SUCCEEDED, job.getJobStatus());
        assertEquals(DocumentParseStatus.READY, document.getParseStatus());
        assertEquals(DocumentParseStatus.READY, version.getParseStatus());
        verify(ingestion)
                .ingestIfClaimed(
                        any(com.shiyu.ai.kernel.context.ActorContext.class),
                        eq(7L),
                        eq(document),
                        eq(version),
                        eq(job),
                        eq("hello"),
                        eq("parsed"),
                        eq(List.of()));
        verify(documents).selectById(new TenantId(10L), 8L);
    }

    @Test
    void reusesStoredContentWhenObjectIsMissingAndFallsBackToTextParser() throws Exception {
        KnowledgeIngestionJobRepository enterprise = mock(KnowledgeIngestionJobRepository.class);
        KnowledgeDocumentVersionRepository versions = mock(KnowledgeDocumentVersionRepository.class);
        KnowledgeDocumentRepository documents = mock(KnowledgeDocumentRepository.class);
        DocumentIngestionService ingestion = mock(DocumentIngestionService.class);
        ObjectStorage storage = mock(ObjectStorage.class);
        DocumentParser textParser = mock(DocumentParser.class);
        KnowledgeIngestionJobBO job = job(6L, 7L, 8L, 9L, IngestionJobStatus.PENDING, 0, 1);
        KnowledgeDocumentBO document = document(8L, "REFERENCE");
        KnowledgeDocumentVersionBO version = version(9L, "missing");
        version.setContent("stored text");
        stubClaim(enterprise, job);
        when(documents.selectById(new TenantId(10L), 8L)).thenReturn(document);
        when(versions.findVersion(new TenantId(10L), 9L)).thenReturn(version);
        when(textParser.getSupportedFormat()).thenReturn("txt");
        when(storage.open("missing")).thenThrow(new java.io.IOException("gone"));
        EmbeddedIngestionWorker worker =
                worker(
                        enterprise,
                        versions,
                        documents,
                        ingestion,
                        storage,
                        mock(ContentSecurityScanner.class),
                        List.of(textParser),
                        mock(ScheduledExecutorService.class),
                        mock(ThreadPoolManager.class));
        invokeExecute(worker, new TenantId(10L), 6L);
        assertEquals(IngestionJobStatus.SUCCEEDED, job.getJobStatus());
        verify(textParser, never()).parse(any(byte[].class));
        verify(ingestion)
                .ingestIfClaimed(
                        any(com.shiyu.ai.kernel.context.ActorContext.class),
                        eq(7L),
                        eq(document),
                        eq(version),
                        eq(job),
                        eq("stored text"),
                        eq(null),
                        eq(List.of()));
    }

    @Test
    void retriesStorageFailureThenMarksFinalFailureAndHonorsCancellation() throws Exception {
        KnowledgeIngestionJobRepository enterprise = mock(KnowledgeIngestionJobRepository.class);
        KnowledgeDocumentVersionRepository versions = mock(KnowledgeDocumentVersionRepository.class);
        KnowledgeDocumentRepository documents = mock(KnowledgeDocumentRepository.class);
        ObjectStorage storage = mock(ObjectStorage.class);
        DocumentParser parser = mock(DocumentParser.class);
        KnowledgeDocumentBO document = document(8L, "TXT");
        KnowledgeDocumentVersionBO version = version(9L, "missing");
        KnowledgeIngestionJobBO retry = job(3L, 7L, 8L, 9L, IngestionJobStatus.PENDING, 1, 3);
        stubClaim(enterprise, retry);
        when(documents.selectById(new TenantId(10L), 8L)).thenReturn(document);
        when(versions.findVersion(new TenantId(10L), 9L)).thenReturn(version);
        when(parser.getSupportedFormat()).thenReturn("txt");
        when(storage.open("missing")).thenThrow(new java.io.IOException("gone"));
        EmbeddedIngestionWorker worker =
                worker(
                        enterprise,
                        versions,
                        documents,
                        mock(DocumentIngestionService.class),
                        storage,
                        mock(ContentSecurityScanner.class),
                        List.of(parser),
                        mock(ScheduledExecutorService.class),
                        mock(ThreadPoolManager.class));
        invokeExecute(worker, new TenantId(10L), 3L);
        assertEquals(IngestionJobStatus.PENDING, retry.getJobStatus());
        assertEquals(IngestionJobStage.RETRY_WAIT, retry.getStage());
        assertEquals("文档处理失败，请稍后重试", retry.getErrorMessage());
        assertFalse(retry.getErrorMessage().contains("gone"));
        retry.setAttempts(3);
        retry.setJobStatus(IngestionJobStatus.PENDING);
        invokeExecute(worker, new TenantId(10L), 3L);
        assertEquals(IngestionJobStatus.FAILED, retry.getJobStatus());
        assertEquals(IngestionJobStage.FAILED, retry.getStage());
        assertEquals("文档处理失败，请稍后重试", retry.getErrorMessage());
        verify(enterprise).failClaimedIngestion(eq(new TenantId(10L)), eq(retry), eq(DocumentParseStatus.PENDING));
        verify(enterprise).failClaimedIngestion(eq(new TenantId(10L)), eq(retry), eq(DocumentParseStatus.FAILED));

        clearInvocations(storage);
        when(enterprise.claimIngestionJob(new TenantId(10L), 4L)).thenReturn(null);
        invokeExecute(worker, new TenantId(10L), 4L);
        verify(storage, never()).open(anyString());
    }

    @Test
    void skipsMissingOrAlreadyRunningJobsAndMarksMissingDocumentsFailed() throws Exception {
        KnowledgeIngestionJobRepository enterprise = mock(KnowledgeIngestionJobRepository.class);
        KnowledgeDocumentVersionRepository versions = mock(KnowledgeDocumentVersionRepository.class);
        KnowledgeDocumentRepository documents = mock(KnowledgeDocumentRepository.class);
        EmbeddedIngestionWorker worker =
                worker(
                        enterprise,
                        versions,
                        documents,
                        mock(DocumentIngestionService.class),
                        mock(ObjectStorage.class),
                        mock(ContentSecurityScanner.class),
                        List.of(),
                        mock(ScheduledExecutorService.class),
                        mock(ThreadPoolManager.class));

        when(enterprise.claimIngestionJob(new TenantId(10L), 99L)).thenReturn(null);
        invokeExecute(worker, new TenantId(10L), 99L);

        KnowledgeIngestionJobBO running = job(100L, 7L, 8L, 9L, IngestionJobStatus.RUNNING, 1, 2);
        when(enterprise.claimIngestionJob(new TenantId(10L), 100L)).thenReturn(null);
        invokeExecute(worker, new TenantId(10L), 100L);
        verify(documents, never()).selectById(any(TenantId.class), anyLong());

        KnowledgeIngestionJobBO missing = job(101L, 7L, 8L, 9L, IngestionJobStatus.PENDING, 2, 2);
        stubClaim(enterprise, missing);
        when(documents.selectById(new TenantId(10L), 8L)).thenReturn(null);
        invokeExecute(worker, new TenantId(10L), 101L);
        assertEquals(IngestionJobStatus.FAILED, missing.getJobStatus());
        assertEquals(IngestionJobStage.FAILED, missing.getStage());
        verify(enterprise)
                .failClaimedIngestion(eq(new TenantId(10L)), eq(missing), eq(DocumentParseStatus.FAILED));
    }

    @Test
    void handlesBlankParserOutputAndRejectsAStalePublication() throws Exception {
        KnowledgeIngestionJobRepository enterprise = mock(KnowledgeIngestionJobRepository.class);
        KnowledgeDocumentVersionRepository versions = mock(KnowledgeDocumentVersionRepository.class);
        KnowledgeDocumentRepository documents = mock(KnowledgeDocumentRepository.class);
        DocumentIngestionService ingestion = mock(DocumentIngestionService.class);
        ObjectStorage storage = mock(ObjectStorage.class);
        DocumentParser parser = mock(DocumentParser.class);
        KnowledgeIngestionJobBO blank = job(102L, 7L, 8L, 9L, IngestionJobStatus.PENDING, 0, 1);
        KnowledgeDocumentBO document = document(8L, "markdown");
        KnowledgeDocumentVersionBO version = version(9L, "obj");
        stubClaim(enterprise, blank);
        when(documents.selectById(new TenantId(10L), 8L)).thenReturn(document);
        when(versions.findVersion(new TenantId(10L), 9L)).thenReturn(version);
        when(parser.getSupportedFormat()).thenReturn("md");
        when(parser.parse(any(byte[].class)))
                .thenReturn(new DocumentParser.ParseResult(null, "  ", ""));
        when(storage.open("obj"))
                .thenReturn(
                        new ObjectStorage.ReadableObject(
                                new ByteArrayInputStream("raw".getBytes()),
                                "a.md",
                                "text/markdown",
                                3));
        EmbeddedIngestionWorker worker =
                worker(
                        enterprise,
                        versions,
                        documents,
                        ingestion,
                        storage,
                        mock(ContentSecurityScanner.class),
                        List.of(parser),
                        mock(ScheduledExecutorService.class),
                        mock(ThreadPoolManager.class));
        invokeExecute(worker, new TenantId(10L), 102L);
        assertEquals(IngestionJobStatus.FAILED, blank.getJobStatus());
        assertEquals(IngestionJobStage.FAILED, blank.getStage());
        verify(enterprise)
                .failClaimedIngestion(eq(new TenantId(10L)), eq(blank), eq(DocumentParseStatus.FAILED));
        verify(ingestion, never())
                .ingestIfClaimed(
                        any(com.shiyu.ai.kernel.context.ActorContext.class),
                        anyLong(),
                        any(KnowledgeDocumentBO.class),
                        any(KnowledgeDocumentVersionBO.class),
                        any(KnowledgeIngestionJobBO.class),
                        anyString(),
                        nullable(String.class),
                        anyList());

        KnowledgeIngestionJobBO staleClaim = job(103L, 7L, 8L, 9L, IngestionJobStatus.PENDING, 0, 3);
        stubClaim(enterprise, staleClaim);
        when(ingestion.ingestIfClaimed(
                        any(), anyLong(), any(), any(), eq(staleClaim), anyString(), nullable(String.class), anyList()))
                .thenReturn(false);
        when(parser.parse(any(byte[].class)))
                .thenReturn(new DocumentParser.ParseResult("title", "text", ""));
        invokeExecute(worker, new TenantId(10L), 103L);
        assertEquals(IngestionJobStatus.PENDING, staleClaim.getJobStatus());
        assertEquals(IngestionJobStage.RETRY_WAIT, staleClaim.getStage());
        verify(enterprise)
                .failClaimedIngestion(eq(new TenantId(10L)), eq(staleClaim), eq(DocumentParseStatus.PENDING));
        verify(ingestion, never()).delete(any(TenantId.class), anyLong());
    }

    @Test
    void coversPollingAndExecutionBoundaryBranches() throws Exception {
        KnowledgeIngestionJobRepository enterprise = mock(KnowledgeIngestionJobRepository.class);
        KnowledgeDocumentVersionRepository versions = mock(KnowledgeDocumentVersionRepository.class);
        KnowledgeDocumentRepository documents = mock(KnowledgeDocumentRepository.class);
        DocumentIngestionService ingestion = mock(DocumentIngestionService.class);
        ObjectStorage storage = mock(ObjectStorage.class);
        ContentSecurityScanner scanner = mock(ContentSecurityScanner.class);
        ScheduledExecutorService scheduler = mock(ScheduledExecutorService.class);
        ExecutorService executor = mock(ExecutorService.class);
        ThreadPoolManager pools = mock(ThreadPoolManager.class);
        EmbeddedIngestionWorker worker =
                worker(
                        enterprise,
                        versions,
                        documents,
                        ingestion,
                        storage,
                        scanner,
                        List.of(),
                        scheduler,
                        pools);

        set(worker, "executor", executor);
        set(worker, "concurrency", 1);
        Field inFlight = EmbeddedIngestionWorker.class.getDeclaredField("inFlight");
        inFlight.setAccessible(true);
        @SuppressWarnings("unchecked")
        Set<Long> ids = (Set<Long>) inFlight.get(worker);
        ids.add(500L);
        worker.poll();
        verify(enterprise, never()).pollPendingJobs(anyInt());
        ids.clear();
        when(enterprise.pollPendingJobs(1)).thenReturn(List.of());
        worker.poll();
        verify(enterprise).pollPendingJobs(1);

        when(enterprise.claimIngestionJob(new TenantId(10L), 110L)).thenReturn(null);
        invokeExecute(worker, new TenantId(10L), 110L);
        verify(storage, never()).open(anyString());

        KnowledgeIngestionJobBO noContent = job(111L, 7L, 8L, 9L, IngestionJobStatus.PENDING, 0, 1);
        KnowledgeDocumentBO document = document(8L, "UNKNOWN");
        KnowledgeDocumentVersionBO version = version(9L, "missing");
        KnowledgeDocumentVersionBO readable = version(9L, "obj");
        KnowledgeDocumentVersionBO untitled = version(9L, "obj");
        stubClaim(enterprise, noContent);
        when(documents.selectById(new TenantId(10L), 8L)).thenReturn(document);
        when(versions.findVersion(new TenantId(10L), 9L))
                .thenReturn(version, readable, readable, untitled);
        when(storage.open("missing")).thenThrow(new java.io.IOException("gone"));
        invokeExecute(worker, new TenantId(10L), 111L);
        assertEquals(IngestionJobStatus.FAILED, noContent.getJobStatus());

        KnowledgeIngestionJobBO unknown = job(112L, 7L, 8L, 9L, IngestionJobStatus.PENDING, 0, 1);
        stubClaim(enterprise, unknown);
        when(storage.open("obj"))
                .thenReturn(
                        new ObjectStorage.ReadableObject(
                                new ByteArrayInputStream("raw".getBytes()),
                                "a.bin",
                                "application/octet-stream",
                                3));
        invokeExecute(worker, new TenantId(10L), 112L);
        assertEquals(IngestionJobStatus.FAILED, unknown.getJobStatus());

        DocumentParser parser = mock(DocumentParser.class);
        when(parser.getSupportedFormat()).thenReturn("txt");
        when(parser.parse(any(byte[].class)))
                .thenReturn(new DocumentParser.ParseResult("title", "text", ""));
        KnowledgeIngestionJobBO noActor = job(113L, 7L, 8L, 9L, IngestionJobStatus.PENDING, 0, 1);
        noActor.setActorUserId(0L);
        stubClaim(enterprise, noActor);
        when(storage.open("obj"))
                .thenReturn(
                        new ObjectStorage.ReadableObject(
                                new ByteArrayInputStream("raw".getBytes()),
                                "a.txt",
                                "text/plain",
                                3));
        EmbeddedIngestionWorker actorWorker =
                worker(
                        enterprise,
                        versions,
                        documents,
                        ingestion,
                        storage,
                        scanner,
                        List.of(parser),
                        scheduler,
                        pools);
        invokeExecute(actorWorker, new TenantId(10L), 113L);
        assertEquals(IngestionJobStatus.FAILED, noActor.getJobStatus());
        verify(ingestion, never())
                .ingestIfClaimed(
                        any(com.shiyu.ai.kernel.context.ActorContext.class),
                        anyLong(),
                        any(KnowledgeDocumentBO.class),
                        any(KnowledgeDocumentVersionBO.class),
                        any(KnowledgeIngestionJobBO.class),
                        anyString(),
                        nullable(String.class),
                        anyList());

        KnowledgeIngestionJobBO titled = job(114L, 7L, 8L, 9L, IngestionJobStatus.PENDING, 0, 1);
        stubClaim(enterprise, titled);
        when(versions.findVersion(new TenantId(10L), 9L)).thenReturn(untitled);
        when(parser.parse(any(byte[].class)))
                .thenReturn(new DocumentParser.ParseResult("Parsed title", "text", ""));
        invokeExecute(actorWorker, new TenantId(10L), 114L);
        assertEquals("Parsed title", untitled.getTitle());
        worker.shutdown();
        worker.shutdown();
    }

    @Test
    void coversWorkerUtilityAndDuplicateClaimBranches() throws Exception {
        KnowledgeIngestionJobRepository enterprise = mock(KnowledgeIngestionJobRepository.class);
        KnowledgeDocumentVersionRepository versions = mock(KnowledgeDocumentVersionRepository.class);
        ExecutorService executor = mock(ExecutorService.class);
        KnowledgeIngestionJobBO duplicate = job(200L, 7L, 8L, 9L, IngestionJobStatus.PENDING, 0, 1);
        when(enterprise.pollPendingJobs(3)).thenReturn(List.of(duplicate, duplicate));
        EmbeddedIngestionWorker worker =
                worker(
                        enterprise,
                        versions,
                        mock(KnowledgeDocumentRepository.class),
                        mock(DocumentIngestionService.class),
                        mock(ObjectStorage.class),
                        mock(ContentSecurityScanner.class),
                        List.of(),
                        mock(ScheduledExecutorService.class),
                        mock(ThreadPoolManager.class));
        set(worker, "executor", executor);
        set(worker, "concurrency", 3);
        invoke(worker, "poll", new Class<?>[0]);
        verify(executor, times(1)).submit(any(Runnable.class));

        Method jobTenant =
                EmbeddedIngestionWorker.class.getDeclaredMethod(
                        "jobTenant", KnowledgeIngestionJobBO.class);
        jobTenant.setAccessible(true);
        assertThrows(Exception.class, () -> jobTenant.invoke(worker, new Object[] {null}));
        KnowledgeIngestionJobBO invalidTenant = job(201L, 7L, 8L, 9L, IngestionJobStatus.PENDING, 0, 1);
        invalidTenant.setTenantId(0L);
        assertThrows(Exception.class, () -> jobTenant.invoke(worker, invalidTenant));

        assertTrue(
                new DocumentParserRegistry(List.of())
                        .select(
                                null,
                                DocumentParserRegistry.FallbackPolicy.NORMALIZE_AND_TEXT)
                        .isEmpty());
        when(enterprise.claimIngestionJob(new TenantId(10L), 202L)).thenReturn(null);
        invokeExecute(worker, new TenantId(10L), 202L);
        verify(enterprise).claimIngestionJob(new TenantId(10L), 202L);
    }

    private static EmbeddedIngestionWorker worker(
            KnowledgeIngestionJobRepository enterprise,
            KnowledgeDocumentVersionRepository versions,
            KnowledgeDocumentRepository documents,
            DocumentIngestionService ingestion,
            ObjectStorage storage,
            ContentSecurityScanner scanner,
            List<DocumentParser> parsers,
            ScheduledExecutorService scheduler,
            ThreadPoolManager pools) {
        when(enterprise.updateClaimedIngestionJob(any(TenantId.class), any())).thenReturn(true);
        when(enterprise.failClaimedIngestion(
                        any(TenantId.class), any(), any(DocumentParseStatus.class)))
                .thenReturn(true);
        when(enterprise.cancelIngestionJob(any(TenantId.class), any())).thenReturn(true);
        when(ingestion.ingestIfClaimed(
                        any(), anyLong(), any(), any(), any(KnowledgeIngestionJobBO.class),
                        anyString(), nullable(String.class), anyList()))
                .thenAnswer(
                        invocation -> {
                            KnowledgeDocumentVersionBO version = invocation.getArgument(3);
                            String parsedTitle = invocation.getArgument(6);
                            if (parsedTitle != null
                                    && !parsedTitle.isBlank()
                                    && (version.getTitle() == null || version.getTitle().isBlank())) {
                                version.setTitle(parsedTitle);
                            }
                            KnowledgeIngestionJobBO job = invocation.getArgument(4);
                            job.setJobStatus(IngestionJobStatus.SUCCEEDED);
                            job.setStage(IngestionJobStage.COMPLETED);
                            job.setProgress(100);
                            return true;
                        });
        return new EmbeddedIngestionWorker(
                enterprise,
                versions,
                documents,
                ingestion,
                storage,
                scanner,
                new DocumentParserRegistry(parsers),
                scheduler,
                pools);
    }

    private static void stubClaim(
            KnowledgeIngestionJobRepository enterprise, KnowledgeIngestionJobBO job) {
        when(enterprise.claimIngestionJob(new TenantId(10L), job.getId()))
                .thenAnswer(
                        invocation -> {
                            if (job.getJobStatus() != IngestionJobStatus.PENDING) return null;
                            job.setJobType("INGEST");
                            job.setJobStatus(IngestionJobStatus.RUNNING);
                            job.setStage(IngestionJobStage.STARTING);
                            job.setProgress(1);
                            job.setAttempts((job.getAttempts() == null ? 0 : job.getAttempts()) + 1);
                            job.setLockVersion((job.getLockVersion() == null ? 0L : job.getLockVersion()) + 1);
                            return job;
                        });
    }

    private static void invokeExecute(EmbeddedIngestionWorker worker, TenantId tenant, Long id)
            throws Exception {
        Method method =
                EmbeddedIngestionWorker.class.getDeclaredMethod(
                        "execute", TenantId.class, Long.class);
        method.setAccessible(true);
        method.invoke(worker, tenant, id);
    }

    private static Object invoke(
            EmbeddedIngestionWorker worker, String name, Class<?>[] types, Object... args)
            throws Exception {
        Method method = EmbeddedIngestionWorker.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(worker, args);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static KnowledgeIngestionJobBO job(
            Long id,
            Long space,
            Long document,
            Long version,
            IngestionJobStatus status,
            int attempts,
            int max) {
        KnowledgeIngestionJobBO value = new KnowledgeIngestionJobBO();
        value.setId(id);
        value.setTenantId(10L);
        value.setSpaceId(space);
        value.setDocumentId(document);
        value.setVersionId(version);
        value.setActorUserId(20L);
        value.setJobStatus(status);
        value.setAttempts(attempts);
        value.setMaxAttempts(max);
        return value;
    }

    private static KnowledgeDocumentBO document(Long id, String type) {
        KnowledgeDocumentBO value = new KnowledgeDocumentBO();
        value.setId(id);
        value.setTenantId(10L);
        value.setSpaceId(7L);
        value.setCurrentVersionId(9L);
        value.setDocType(type);
        return value;
    }

    private static KnowledgeDocumentVersionBO version(Long id, String key) {
        KnowledgeDocumentVersionBO value = new KnowledgeDocumentVersionBO();
        value.setId(id);
        value.setTenantId(10L);
        value.setObjectKey(key);
        return value;
    }
}
