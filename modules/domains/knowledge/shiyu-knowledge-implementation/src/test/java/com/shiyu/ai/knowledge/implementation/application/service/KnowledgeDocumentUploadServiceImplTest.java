package com.shiyu.ai.knowledge.implementation.application.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.security.SsrfGuard;
import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentIngestionService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.URI;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.net.http.HttpRequest;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 覆盖 URL 导入的流式大小上限与超限取消、内网地址校验、文件安全上传判重清理，以及存储与登记失败的转译。
 */
@SuppressWarnings({"rawtypes", "unchecked"})
class KnowledgeDocumentUploadServiceImplTest {
    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(7L), new UserId(9L), false);

    @Test
    void boundsARealChunkedHttpResponseWithoutContentLength() throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/body", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (var output = exchange.getResponseBody()) {
                output.write(new byte[] {1, 2, 3});
            }
        });
        server.start();
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder(
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/body"))
                    .timeout(java.time.Duration.ofSeconds(5)).build();
            HttpResponse<byte[]> response = client.send(request,
                    ignored -> new KnowledgeDocumentUploadServiceImpl.LimitedBodySubscriber(3));
            assertTrue(response.headers().firstValue("Content-Length").isEmpty());
            assertArrayEquals(new byte[] {1, 2, 3}, response.body());
            assertThrows(IOException.class, () -> client.send(request,
                    ignored -> new KnowledgeDocumentUploadServiceImpl.LimitedBodySubscriber(2)));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void acceptsExactlyTheLimitAcrossChunksAndPropagatesTransportFailure() {
        var subscriber = new KnowledgeDocumentUploadServiceImpl.LimitedBodySubscriber(5);
        Flow.Subscription subscription = mock(Flow.Subscription.class);
        subscriber.onSubscribe(subscription);
        subscriber.onNext(List.of(ByteBuffer.wrap(new byte[] {1, 2})));
        subscriber.onNext(List.of(ByteBuffer.wrap(new byte[] {3, 4, 5})));
        subscriber.onComplete();
        assertArrayEquals(new byte[] {1, 2, 3, 4, 5},
                subscriber.getBody().toCompletableFuture().join());
        verify(subscription, never()).cancel();

        var failed = new KnowledgeDocumentUploadServiceImpl.LimitedBodySubscriber(5);
        failed.onSubscribe(mock(Flow.Subscription.class));
        IOException failure = new IOException("connection closed");
        failed.onError(failure);
        assertSame(failure, assertThrows(CompletionException.class,
                () -> failed.getBody().toCompletableFuture().join()).getCause());
    }

    @Test
    void rejectsTheFirstByteBeyondTheLimitAndIgnoresLateSignals() {
        var subscriber = new KnowledgeDocumentUploadServiceImpl.LimitedBodySubscriber(2);
        Flow.Subscription subscription = mock(Flow.Subscription.class);
        subscriber.onSubscribe(subscription);
        subscriber.onNext(List.of(ByteBuffer.wrap(new byte[] {1, 2})));
        subscriber.onNext(List.of(ByteBuffer.wrap(new byte[] {3})));
        subscriber.onNext(List.of(ByteBuffer.wrap(new byte[] {4})));
        subscriber.onComplete();
        subscriber.onError(new IOException("late failure"));
        verify(subscription).cancel();
        assertInstanceOf(IOException.class, assertThrows(CompletionException.class,
                () -> subscriber.getBody().toCompletableFuture().join()).getCause());
    }

    @Test
    void cancelsOversizedDownloadBeforeCompletingOrStoringItsBody() throws Exception {
        ObjectStorage storage = mock(ObjectStorage.class);
        ContentSecurityScanner scanner = mock(ContentSecurityScanner.class);
        EnterpriseDocumentIngestionService documents = mock(EnterpriseDocumentIngestionService.class);
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        var service = new KnowledgeDocumentUploadServiceImpl(storage, scanner, documents, spaces);
        HttpClient client = mock(HttpClient.class);
        Field clientField = KnowledgeDocumentUploadServiceImpl.class.getDeclaredField("httpClient");
        clientField.setAccessible(true);
        clientField.set(service, client);
        Flow.Subscription subscription = mock(Flow.Subscription.class);
        doAnswer(call -> {
            HttpResponse.BodyHandler<byte[]> handler = call.getArgument(1);
            var subscriber = handler.apply(mock(HttpResponse.ResponseInfo.class));
            subscriber.onSubscribe(subscription);
            // 同一缓冲区的视图模拟无 Content-Length 的超限批次，不分配 201 MB 测试数据。
            ByteBuffer chunk = ByteBuffer.allocate(1024 * 1024);
            subscriber.onNext(java.util.stream.IntStream.range(0, 201)
                    .mapToObj(ignored -> chunk.duplicate()).toList());
            verify(subscription).cancel();
            try {
                subscriber.getBody().toCompletableFuture().join();
                fail("超限响应不应成功完成");
            } catch (CompletionException exception) {
                throw new IOException(exception.getCause());
            }
            return null;
        }).when(client).send(any(), any());

        assertThrows(ServiceException.class,
                () -> service.importUrl(ACTOR, 10L, "t", "http://93.184.216.34/large"));
        verifyNoInteractions(storage, scanner, documents);
    }

    @Test
    void uploadsSecureFilesWithFallbackTitleAndDeletesDuplicateObjects() throws Exception {
        ObjectStorage storage = mock(ObjectStorage.class);
        ContentSecurityScanner scanner = mock(ContentSecurityScanner.class);
        EnterpriseDocumentIngestionService documents = mock(EnterpriseDocumentIngestionService.class);
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        ObjectStorage.StoredObject stored =
                new ObjectStorage.StoredObject("obj/1", "a.txt", "text/plain", 3, "local");
        EnterpriseDocumentIngestionService.UploadResult result =
                new EnterpriseDocumentIngestionService.UploadResult(null, 1L, 2L, false);
        when(storage.put(anyString(), eq("a.txt"), eq("text/plain"), eq(3L), any()))
                .thenReturn(stored);
        when(documents.registerStoredFile(eq(ACTOR), any())).thenReturn(result);
        KnowledgeDocumentUploadServiceImpl service =
                new KnowledgeDocumentUploadServiceImpl(storage, scanner, documents, spaces);

        assertSame(
                result,
                service.upload(ACTOR, 10L, "  ", "a.txt", "text/plain", new byte[] {1, 2, 3}));
        verify(spaces)
                .requireAccess(eq(10L), eq(KnowledgeSpaceService.SpaceRole.EDITOR), eq(ACTOR));
        verify(scanner).validate("a.txt", "text/plain", new byte[] {1, 2, 3});
        verify(documents)
                .registerStoredFile(
                        eq(ACTOR),
                        argThat(
                                request ->
                                        "a.txt".equals(request.title())
                                                && "obj/1".equals(request.objectKey())
                                                && "a.txt".equals(request.originalName())));

        when(documents.registerStoredFile(eq(ACTOR), any()))
                .thenReturn(new EnterpriseDocumentIngestionService.UploadResult(null, 1L, 2L, true));
        service.upload(ACTOR, 10L, "Title", "a.txt", "text/plain", new byte[] {1, 2, 3});
        verify(storage).delete("obj/1");
    }

    @Test
    void translatesStorageAndRegistrationFailuresAndRejectsMissingActor() throws Exception {
        ObjectStorage storage = mock(ObjectStorage.class);
        ContentSecurityScanner scanner = mock(ContentSecurityScanner.class);
        EnterpriseDocumentIngestionService documents = mock(EnterpriseDocumentIngestionService.class);
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        KnowledgeDocumentUploadServiceImpl service =
                new KnowledgeDocumentUploadServiceImpl(storage, scanner, documents, spaces);
        assertThrows(
                ServiceException.class,
                () -> service.upload(null, 10L, "t", "a.txt", "text/plain", new byte[] {1}));

        when(storage.put(anyString(), anyString(), anyString(), anyLong(), any()))
                .thenThrow(new IOException("disk"));
        ServiceException storageFailure =
                assertThrows(
                        ServiceException.class,
                        () ->
                                service.upload(
                                        ACTOR, 10L, "t", "a.txt", "text/plain", new byte[] {1}));
        assertEquals("文件存储失败: spaceId=10", storageFailure.getMessage());
        assertEquals("disk", storageFailure.getCause().getMessage());

        ObjectStorage.StoredObject stored =
                new ObjectStorage.StoredObject("obj/2", "a.txt", "text/plain", 1, "local");
        doReturn(stored).when(storage).put(anyString(), anyString(), anyString(), anyLong(), any());
        when(documents.registerStoredFile(eq(ACTOR), any()))
                .thenThrow(new IllegalStateException("db"));
        assertThrows(
                IllegalStateException.class,
                () -> service.upload(ACTOR, 10L, "t", "a.txt", "text/plain", new byte[] {1}));
        verify(storage).delete("obj/2");
        doThrow(new IOException("cleanup")).when(storage).delete("obj/2");
        assertThrows(
                IllegalStateException.class,
                () -> service.upload(ACTOR, 10L, "t", "a.txt", "text/plain", new byte[] {1}));
    }

    @Test
    void validatesImportedUrlBeforeNetworkAccess() {
        ObjectStorage storage = mock(ObjectStorage.class);
        ContentSecurityScanner scanner = mock(ContentSecurityScanner.class);
        EnterpriseDocumentIngestionService documents = mock(EnterpriseDocumentIngestionService.class);
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        KnowledgeDocumentUploadServiceImpl service =
                new KnowledgeDocumentUploadServiceImpl(storage, scanner, documents, spaces);
        assertThrows(ServiceException.class, () -> service.importUrl(ACTOR, 10L, "t", "not a url"));
        assertThrows(
                ServiceException.class,
                () -> service.importUrl(ACTOR, 10L, "t", "ftp://example.com/a"));
        assertThrows(
                ServiceException.class,
                () -> service.importUrl(ACTOR, 10L, "t", "http://127.0.0.1/a"));
        assertThrows(ServiceException.class,
                () -> service.importUrl(ACTOR, 10L, "t", "http://0.0.0.0/a"));
        assertThrows(ServiceException.class,
                () -> service.importUrl(ACTOR, 10L, "t", "http://169.254.1.1/a"));
        assertThrows(ServiceException.class,
                () -> service.importUrl(ACTOR, 10L, "t", "http://10.0.0.1/a"));
        assertThrows(ServiceException.class,
                () -> service.importUrl(ACTOR, 10L, "t", "http://224.0.0.1/a"));
        assertThrows(ServiceException.class,
                () -> service.importUrl(ACTOR, 10L, "t", "http:///missing-host"));
        assertThrows(ServiceException.class, () -> service.importUrl(ACTOR, 10L, "t", null));
    }

    @Test
    void coversImportTransportFailuresAndPrivateUrlHelpers() throws Exception {
        ObjectStorage storage = mock(ObjectStorage.class);
        ContentSecurityScanner scanner = mock(ContentSecurityScanner.class);
        EnterpriseDocumentIngestionService documents = mock(EnterpriseDocumentIngestionService.class);
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        KnowledgeDocumentUploadServiceImpl service =
                new KnowledgeDocumentUploadServiceImpl(storage, scanner, documents, spaces);
        HttpClient client = mock(HttpClient.class);
        Field clientField = KnowledgeDocumentUploadServiceImpl.class.getDeclaredField("httpClient");
        clientField.setAccessible(true);
        clientField.set(service, client);

        HttpResponse<byte[]> response = mock(HttpResponse.class);
        HttpHeaders headers =
                HttpHeaders.of(
                        Map.of("Content-Type", List.of("text/plain; charset=utf-8")),
                        (name, value) -> true);
        when(response.headers()).thenReturn(headers);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn("hello".getBytes());
        ObjectStorage.StoredObject stored =
                new ObjectStorage.StoredObject("obj/url", "path.txt", "text/plain", 5, "local");
        when(storage.put(anyString(), eq("path.txt"), eq("text/plain"), eq(5L), any()))
                .thenReturn(stored);
        when(documents.registerStoredFile(eq(ACTOR), any()))
                .thenReturn(new EnterpriseDocumentIngestionService.UploadResult(null, 1L, 2L, false));
        doReturn(response).when(client).send(any(), any());
        assertNotNull(service.importUrl(ACTOR, 10L, " ", "http://93.184.216.34/path.txt"));
        verify(scanner).validate(eq("path.txt"), eq("text/plain"), any());

        when(response.statusCode()).thenReturn(503);
        assertThrows(
                ServiceException.class,
                () -> service.importUrl(ACTOR, 10L, "t", "http://93.184.216.34/error"));
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(new byte[0]);
        assertThrows(
                ServiceException.class,
                () -> service.importUrl(ACTOR, 10L, "t", "http://93.184.216.34/empty"));
        doThrow(new IOException("network")).when(client).send(any(), any());
        ServiceException importFailure =
                assertThrows(
                        ServiceException.class,
                        () -> service.importUrl(ACTOR, 10L, "t", "http://93.184.216.34/io"));
        assertEquals("网页内容获取失败: spaceId=10", importFailure.getMessage());
        assertEquals("network", importFailure.getCause().getMessage());
        doThrow(new InterruptedException("cancelled")).when(client).send(any(), any());
        assertThrows(
                ServiceException.class,
                () -> service.importUrl(ACTOR, 10L, "t", "http://93.184.216.34/interrupted"));
        assertTrue(Thread.interrupted());

        assertEquals(
                "web-page.html", invoke(service, "fileName", URI.create("http://example.test")));
        assertEquals(
                "web-page.html", invoke(service, "fileName", URI.create("http://example.test/")));
        assertEquals(
                "web-page.html", invoke(service, "fileName", URI.create("http://example.test")));
        assertEquals(
                "doc.pdf",
                invoke(service, "fileName", URI.create("http://example.test/a/doc.pdf")));
        assertThrows(
                ServiceException.class,
                () -> invoke(service, "validateExternalUrl", URI.create("ftp://example.test/a")));
        assertThrows(
                ServiceException.class,
                () -> invoke(service, "validateExternalUrl", URI.create("http://127.0.0.1/a")));
        assertDoesNotThrow(
                () -> invoke(service, "validateExternalUrl", URI.create("http://93.184.216.34/a")));
        assertEquals(64, ((String) invoke(service, "sha256", "hello".getBytes())).length());
        try (var mockedDigest = mockStatic(MessageDigest.class)) {
            mockedDigest
                    .when(() -> MessageDigest.getInstance("SHA-256"))
                    .thenThrow(new NoSuchAlgorithmException("missing"));
            assertThrows(
                    IllegalStateException.class,
                    () -> invoke(service, "sha256", "hello".getBytes()));
        }
    }

    @Test
    void followsRedirectAndConvertsHtmlToText() throws Exception {
        ObjectStorage storage = mock(ObjectStorage.class);
        ContentSecurityScanner scanner = mock(ContentSecurityScanner.class);
        EnterpriseDocumentIngestionService documents = mock(EnterpriseDocumentIngestionService.class);
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        var service = new KnowledgeDocumentUploadServiceImpl(storage, scanner, documents, spaces);
        HttpClient client = mock(HttpClient.class);
        Field clientField = KnowledgeDocumentUploadServiceImpl.class.getDeclaredField("httpClient");
        clientField.setAccessible(true);
        clientField.set(service, client);

        HttpResponse<byte[]> redirect = mock(HttpResponse.class);
        when(redirect.statusCode()).thenReturn(301);
        when(redirect.headers()).thenReturn(HttpHeaders.of(
                Map.of("Location", List.of("https://93.184.216.34/")), (n, v) -> true));
        HttpResponse<byte[]> page = mock(HttpResponse.class);
        when(page.statusCode()).thenReturn(200);
        when(page.uri()).thenReturn(URI.create("https://93.184.216.34/"));
        when(page.headers()).thenReturn(HttpHeaders.of(
                Map.of("Content-Type", List.of("text/html; charset=utf-8")), (n, v) -> true));
        when(page.body()).thenReturn(
                "<html><head><title>T</title></head><body><p>hello web</p></body></html>"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        doReturn(redirect, page).when(client).send(any(), any());
        when(storage.put(anyString(), eq("web-page.txt"), eq("text/plain"), anyLong(), any()))
                .thenReturn(new ObjectStorage.StoredObject(
                        "obj/web", "web-page.txt", "text/plain", 9, "local"));
        when(documents.registerStoredFile(eq(ACTOR), any()))
                .thenReturn(new EnterpriseDocumentIngestionService.UploadResult(null, 1L, 2L, false));

        assertNotNull(service.importUrl(ACTOR, 10L, "t", "http://93.184.216.34"));
        verify(scanner).validate(eq("web-page.txt"), eq("text/plain"), any());
    }

    @Test
    void rejectsCgnatUlaMetadataMappedUserinfoAndNonWebPorts() {
        ObjectStorage storage = mock(ObjectStorage.class);
        ContentSecurityScanner scanner = mock(ContentSecurityScanner.class);
        EnterpriseDocumentIngestionService documents = mock(EnterpriseDocumentIngestionService.class);
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        var service = new KnowledgeDocumentUploadServiceImpl(storage, scanner, documents, spaces);
        for (String url : List.of(
                "http://100.64.0.1/a",
                "http://[fd00::1]/a",
                "http://[fe80::1]/a",
                "http://169.254.169.254/latest/meta-data",
                "http://[::ffff:127.0.0.1]/a",
                "http://user:secret@93.184.216.34/a",
                "http://93.184.216.34:8080/a",
                "https://93.184.216.34:8443/a")) {
            assertThrows(ServiceException.class,
                    () -> service.importUrl(ACTOR, 10L, "t", url), url);
        }
        verifyNoInteractions(storage, scanner, documents);
    }

    @Test
    void rejectsDnsRebindingBetweenFirstAndSecondCheck() throws Exception {
        ObjectStorage storage = mock(ObjectStorage.class);
        ContentSecurityScanner scanner = mock(ContentSecurityScanner.class);
        EnterpriseDocumentIngestionService documents = mock(EnterpriseDocumentIngestionService.class);
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        var service = new KnowledgeDocumentUploadServiceImpl(storage, scanner, documents, spaces);
        HttpClient client = mock(HttpClient.class);
        Field clientField = KnowledgeDocumentUploadServiceImpl.class.getDeclaredField("httpClient");
        clientField.setAccessible(true);
        clientField.set(service, client);
        // 首检解析到公网、发送前二次解析改指回环，模拟 DNS rebinding。
        AtomicInteger resolutions = new AtomicInteger();
        SsrfGuard.HostResolver rebinding = host -> new InetAddress[] {
            InetAddress.getByAddress(resolutions.incrementAndGet() == 1
                    ? new byte[] {93, (byte) 184, (byte) 216, 34}
                    : new byte[] {127, 0, 0, 1})};
        Field resolverField =
                KnowledgeDocumentUploadServiceImpl.class.getDeclaredField("hostResolver");
        resolverField.setAccessible(true);
        resolverField.set(service, rebinding);

        assertThrows(ServiceException.class,
                () -> service.importUrl(ACTOR, 10L, "t", "http://rebinding.test/a.txt"));
        verify(client, never()).send(any(), any());
        verifyNoInteractions(storage, scanner, documents);
    }

    @Test
    void rejectsRedirectToPrivateAddress() throws Exception {
        ObjectStorage storage = mock(ObjectStorage.class);
        ContentSecurityScanner scanner = mock(ContentSecurityScanner.class);
        EnterpriseDocumentIngestionService documents = mock(EnterpriseDocumentIngestionService.class);
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        var service = new KnowledgeDocumentUploadServiceImpl(storage, scanner, documents, spaces);
        HttpClient client = mock(HttpClient.class);
        Field clientField = KnowledgeDocumentUploadServiceImpl.class.getDeclaredField("httpClient");
        clientField.setAccessible(true);
        clientField.set(service, client);
        HttpResponse<byte[]> redirect = mock(HttpResponse.class);
        when(redirect.statusCode()).thenReturn(302);
        when(redirect.headers()).thenReturn(HttpHeaders.of(
                Map.of("Location", List.of("http://10.0.0.1/secret")), (n, v) -> true));
        doReturn(redirect).when(client).send(any(), any());

        assertThrows(ServiceException.class,
                () -> service.importUrl(ACTOR, 10L, "t", "http://93.184.216.34/a.txt"));
        verify(client, times(1)).send(any(), any());
        verifyNoInteractions(storage, scanner, documents);
    }

    private static Object invoke(
            KnowledgeDocumentUploadServiceImpl service, String name, Object... args)
            throws Exception {
        for (var method : KnowledgeDocumentUploadServiceImpl.class.getDeclaredMethods()) {
            if (!method.getName().equals(name) || method.getParameterCount() != args.length)
                continue;
            method.setAccessible(true);
            try {
                return method.invoke(service, args);
            } catch (java.lang.reflect.InvocationTargetException exception) {
                Throwable cause = exception.getCause();
                if (cause instanceof Exception checked) throw checked;
                if (cause instanceof Error error) throw error;
                throw exception;
            }
        }
        throw new NoSuchMethodException(name);
    }
}
