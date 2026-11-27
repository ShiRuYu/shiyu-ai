package com.shiyu.ai.common.storage.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import cn.dev33.satoken.context.mock.SaTokenContextMockUtil;
import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.interceptor.SaInterceptor;

import com.shiyu.ai.common.storage.api.StorageObject;
import com.shiyu.ai.common.storage.api.StoredFile;
import com.shiyu.ai.common.storage.file.service.FileStorageManager;
import com.shiyu.ai.common.storage.security.EmbeddedContentSecurityScanner;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.unit.DataSize;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import jakarta.servlet.ServletException;

/**
 * 用真实 HTTP 请求（进程内 MockMvc，不起 socket 服务器）验证 FileController 的安全行为，
 * 替代之前只反射断言注解存在的测试：
 * <ul>
 *   <li>下载权限注解在请求链路里真实生效，未登录请求到不了 controller；</li>
 *   <li>上传先过真实扫描器，恶意文件到不了存储层；</li>
 *   <li>列表/上传返回的 URL 永远是带鉴权的 /download 接口，不暴露 S3 公开直链。</li>
 * </ul>
 */
@Tag("dev")
class FileControllerHttpSecurityTest {

    private FileStorageManager storage;
    private EmbeddedContentSecurityScanner scanner;
    private MockMvc mockMvc;
    private MockMvc securedMockMvc;

    @BeforeEach
    void setUp() {
        // Sa-Token 在 standalone MockMvc 里没有 Spring 注入的 servlet 上下文，
        // 用官方提供的 mock 上下文初始化，否则 StpUtil 直接报“上下文尚未初始化”。
        SaTokenContextMockUtil.setMockContext();
        storage = mock(FileStorageManager.class);
        scanner = new EmbeddedContentSecurityScanner();
        ReflectionTestUtils.setField(scanner, "maxFileSize", DataSize.ofMegabytes(200));
        FileController controller = new FileController(storage, scanner);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        securedMockMvc =
                MockMvcBuilders.standaloneSetup(controller)
                        .addInterceptors(new SaInterceptor())
                        .build();
    }

    @AfterEach
    void tearDown() {
        SaTokenContextMockUtil.clearContext();
    }

    @Test
    void unauthenticatedDownloadIsRejectedBeforeReachingController() throws Exception {
        // 未登录请求在 SaInterceptor 里即被 NotLoginException 拦下，
        // MockMvc 以 ServletException 形式抛出，controller 一次都没进。
        assertThatThrownBy(
                        () ->
                                securedMockMvc.perform(
                                        get("/api/iam/files/download")
                                                .param("key", "tenant/7/a.txt")))
                .isInstanceOf(ServletException.class)
                .hasRootCauseInstanceOf(NotLoginException.class);
        verify(storage, never()).open(anyString());
    }

    @Test
    void downloadRejectsKeysOutsideTenantNamespace() throws Exception {
        try (MockedStatic<ActorContextHttpAdapter> context =
                mockStatic(ActorContextHttpAdapter.class)) {
            context.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);

            mockMvc.perform(get("/api/iam/files/download").param("key", "tenant/8/secret.txt"))
                    .andExpect(status().isForbidden());
            verify(storage, never()).open(anyString());
        }
    }

    @Test
    void downloadServesOwnTenantFileAsAttachment() throws Exception {
        when(storage.open("tenant/7/a.txt"))
                .thenReturn(
                        new StorageObject(
                                new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)),
                                "a.txt",
                                "text/plain",
                                5L));
        try (MockedStatic<ActorContextHttpAdapter> context =
                mockStatic(ActorContextHttpAdapter.class)) {
            context.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);

            mockMvc.perform(get("/api/iam/files/download").param("key", "tenant/7/a.txt"))
                    .andExpect(status().isOk())
                    .andExpect(
                            result ->
                                    assertThat(
                                                    result.getResponse()
                                                            .getHeader("Content-Disposition"))
                                            .contains("attachment"));
        }
    }

    @Test
    void uploadRejectsHtmlFileBeforeReachingStorage() throws Exception {
        MockMultipartFile file =
                new MockMultipartFile(
                        "file",
                        "evil.html",
                        "text/html",
                        "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8));
        try (MockedStatic<ActorContextHttpAdapter> context =
                mockStatic(ActorContextHttpAdapter.class)) {
            context.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);

            mockMvc.perform(multipart("/api/iam/files/upload").file(file))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.message").value("不支持或存在风险的文件类型: html"));
            verify(storage, never())
                    .upload(anyString(), anyString(), anyString(), anyLong(), any());
        }
    }

    @Test
    void uploadRejectsExecutableBeforeReachingStorage() throws Exception {
        MockMultipartFile file =
                new MockMultipartFile(
                        "file",
                        "setup.exe",
                        "application/octet-stream",
                        "MZ".getBytes(StandardCharsets.UTF_8));
        try (MockedStatic<ActorContextHttpAdapter> context =
                mockStatic(ActorContextHttpAdapter.class)) {
            context.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);

            mockMvc.perform(multipart("/api/iam/files/upload").file(file))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.message").value("不支持或存在风险的文件类型: exe"));
            verify(storage, never())
                    .upload(anyString(), anyString(), anyString(), anyLong(), any());
        }
    }

    @Test
    void uploadRejectsPdfWithWrongSignature() throws Exception {
        MockMultipartFile file =
                new MockMultipartFile(
                        "file",
                        "fake.pdf",
                        "application/pdf",
                        "not a pdf at all".getBytes(StandardCharsets.UTF_8));
        try (MockedStatic<ActorContextHttpAdapter> context =
                mockStatic(ActorContextHttpAdapter.class)) {
            context.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);

            mockMvc.perform(multipart("/api/iam/files/upload").file(file))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.message").value("PDF 文件签名不正确"));
            verify(storage, never())
                    .upload(anyString(), anyString(), anyString(), anyLong(), any());
        }
    }

    @Test
    void uploadAcceptsPlainTextAndReturnsAuthenticatedDownloadUrl() throws Exception {
        when(storage.upload(eq("tenant/7"), eq("notes.txt"), eq("text/plain"), eq(5L), any()))
                .thenReturn(
                        new StoredFile(
                                "tenant/7/notes.txt",
                                "notes.txt",
                                5L,
                                "text/plain",
                                Instant.now(),
                                "https://s3.example.com/bucket/tenant/7/notes.txt",
                                "s3"));
        MockMultipartFile file =
                new MockMultipartFile(
                        "file",
                        "notes.txt",
                        "text/plain",
                        "hello".getBytes(StandardCharsets.UTF_8));
        try (MockedStatic<ActorContextHttpAdapter> context =
                mockStatic(ActorContextHttpAdapter.class)) {
            context.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);

            mockMvc.perform(multipart("/api/iam/files/upload").file(file))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true))
                    .andExpect(
                            jsonPath("$.data.url")
                                    .value("/api/iam/files/download?key=tenant%2F7%2Fnotes.txt"))
                    .andExpect(
                            result ->
                                    assertThat(result.getResponse().getContentAsString())
                                            .doesNotContain("s3.example.com"));
            verify(storage)
                    .upload(eq("tenant/7"), eq("notes.txt"), eq("text/plain"), eq(5L), any());
        }
    }

    @Test
    void listReturnsAuthenticatedDownloadUrlsOnly() throws Exception {
        when(storage.list("tenant/7"))
                .thenReturn(
                        List.of(
                                new StoredFile(
                                        "tenant/7/a.txt",
                                        "a.txt",
                                        5L,
                                        "text/plain",
                                        Instant.now(),
                                        "https://s3.example.com/bucket/tenant/7/a.txt",
                                        "s3")));
        try (MockedStatic<ActorContextHttpAdapter> context =
                mockStatic(ActorContextHttpAdapter.class)) {
            context.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);

            mockMvc.perform(get("/api/iam/files"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true))
                    .andExpect(
                            jsonPath("$.data[0].url")
                                    .value("/api/iam/files/download?key=tenant%2F7%2Fa.txt"))
                    .andExpect(
                            result ->
                                    assertThat(result.getResponse().getContentAsString())
                                            .doesNotContain("s3.example.com"));
        }
    }
}
