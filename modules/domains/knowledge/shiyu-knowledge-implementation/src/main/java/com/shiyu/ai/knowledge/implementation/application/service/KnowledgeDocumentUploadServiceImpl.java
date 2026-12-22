package com.shiyu.ai.knowledge.implementation.application.service;

import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.SpaceRole;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentIngestionService.StoredFileRequest;
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentIngestionService.UploadResult;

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
import com.shiyu.ai.knowledge.implementation.application.EnterpriseDocumentIngestionService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeDocumentUploadService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

/**
 * 上传摄取实现：校验空间 EDITOR 权限与文件安全性，内容写入对象存储（命名空间 knowledge/租户/空间）后
 * 登记文档与摄取任务；重复内容删除新写对象，失败时清理已写对象。URL 导入限 http/https、拒绝内网地址，
 * 重定向逐跳校验后跟随（上限 5 跳），HTML 转纯文本入库以避开上传扫描的 HTML 白名单禁令。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeDocumentUploadServiceImpl implements KnowledgeDocumentUploadService {

    /**
     * URL 导入的下载上限：200 MB，超限在接收过程中取消下载。
     */
    private static final long MAX_IMPORT_BYTES = 200L * 1024 * 1024;

    /**
     * 对象存储，写入上传文件并在重复/失败时清理。
     */
    private final ObjectStorage objectStorage;
    /**
     * 内容安全扫描，校验文件名、类型与内容。
     */
    private final ContentSecurityScanner securityScanner;
    /**
     * 摄取登记服务，登记已存储文件的文档、版本与任务。
     */
    private final EnterpriseDocumentIngestionService documentIngestionService;
    /**
     * 空间服务，校验目标空间 EDITOR 权限。
     */
    private final KnowledgeSpaceService spaceService;

    private final HttpClient httpClient =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(10))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    /** URL 导入的主机解析器，生产用系统解析；非 final 以便测试注入 rebinding 桩。 */
    private SsrfGuard.HostResolver hostResolver = InetAddress::getAllByName;

    /**
     * 校验空间编辑权限与文件安全性后，将内容写入对象存储并登记文档与摄取任务；
     * 内容重复时删除刚写入的对象，登记或存储失败时清理已写入对象后抛错。
     *
     * @param actor 当前操作主体，须对目标空间有 EDITOR 权限。
     * @param spaceId 目标知识空间标识，决定存储命名空间 knowledge/租户/空间。
     * @param title 文档标题，为空时以原始文件名作为标题。
     * @param originalName 原始文件名，参与安全校验与存储命名。
     * @param contentType 文件 MIME 类型，参与安全校验并随对象保存。
     * @param content 文件字节内容，登记时以其 SHA-256 校验和判重。
     * @return 登记结果，含文档视图、版本与摄取任务标识；duplicate 为真表示命中已有相同内容。
     */
    @Override
    public EnterpriseDocumentIngestionService.UploadResult upload(
            ActorContext actor,
            Long spaceId,
            String title,
            String originalName,
            String contentType,
            byte[] content) {
        requireEditor(actor, spaceId);
        securityScanner.validate(originalName, contentType, content);
        String checksum = sha256(content);
        ObjectStorage.StoredObject stored = null;
        try {
            stored =
                    objectStorage.put(
                            namespace(actor, spaceId),
                            originalName,
                            contentType,
                            content.length,
                            new ByteArrayInputStream(content));
            EnterpriseDocumentIngestionService.UploadResult result =
                    documentIngestionService.registerStoredFile(
                            actor,
                            new EnterpriseDocumentIngestionService.StoredFileRequest(
                                    spaceId,
                                    title == null || title.isBlank() ? originalName : title.trim(),
                                    originalName,
                                    stored.objectKey(),
                                    stored.provider(),
                                    stored.contentType(),
                                    stored.size(),
                                    checksum));
            if (result.duplicate()) {
                objectStorage.delete(stored.objectKey());
            }
            return result;
        } catch (IOException exception) {
            deleteQuietly(stored);
            throw new ServiceException("文件存储失败: spaceId=" + spaceId, exception);
        } catch (RuntimeException exception) {
            deleteQuietly(stored);
            throw exception;
        }
    }

    /**
     * 抓取外部 URL 内容后转交 {@link #upload} 登记：仅允许 http/https 且拒绝内网/回环地址，
     * 重定向逐跳校验内网后跟随，下载上限 200 MB，HTML 转纯文本，文件名与内容类型由 URL 路径和响应头推导。
     *
     * @param actor 当前操作主体，须对目标空间有 EDITOR 权限。
     * @param spaceId 目标知识空间标识。
     * @param title 文档标题，为空时以 URL 推导的文件名作为标题。
     * @param url 待抓取的外部地址，格式非法或非 2xx 响应时抛 ServiceException。
     * @return 登记结果，含文档视图、版本与摄取任务标识；duplicate 为真表示命中已有相同内容。
     */
    @Override
    public EnterpriseDocumentIngestionService.UploadResult importUrl(
            ActorContext actor, Long spaceId, String title, String url) {
        requireEditor(actor, spaceId);
        try {
            URI uri = URI.create(url == null ? "" : url.trim());
            HttpResponse<byte[]> response = fetchFollowingRedirects(uri);
            byte[] content = response.body();
            if (content.length == 0 || content.length > MAX_IMPORT_BYTES) {
                throw new ServiceException("网页内容为空或超过 200 MB 限制");
            }
            String rawContentType =
                    response.headers().firstValue("Content-Type").orElse("text/html");
            String contentType = rawContentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
            URI finalUri = response.uri() == null ? uri : response.uri();
            String originalName = fileName(finalUri);
            // 上传扫描白名单不含 html（防存储型 XSS），网页导入把 HTML 转纯文本以 .txt 入库；
            // 无扩展名/未知扩展名按响应类型补齐，避免 example.com 这类根路径导入必失败。
            if ("text/html".equals(contentType) || originalName.endsWith(".html")
                    || originalName.endsWith(".htm")) {
                String text =
                        org.jsoup.Jsoup.parse(new String(content, charsetOf(rawContentType)))
                                .text();
                if (text.isBlank()) throw new ServiceException("网页内容为空");
                content = text.getBytes(StandardCharsets.UTF_8);
                contentType = "text/plain";
                originalName = replaceExtension(originalName, "txt");
            } else if (!ALLOWED_EXTENSIONS.contains(extensionOf(originalName))) {
                String ext = extensionFor(contentType);
                if (ext == null) throw new ServiceException("不支持的网页内容类型: " + contentType);
                originalName = replaceExtension(originalName, ext);
            }
            return upload(actor, spaceId, title, originalName, contentType, content);
        } catch (IllegalArgumentException exception) {
            throw new ServiceException("URL 格式不正确", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ServiceException("网页内容获取被中断", exception);
        } catch (IOException exception) {
            throw new ServiceException("网页内容获取失败: spaceId=" + spaceId, exception);
        }
    }

    private static final Set<String> ALLOWED_EXTENSIONS =
            Set.of("pdf", "docx", "md", "markdown", "txt");

    /**
     * 逐跳校验目标地址后跟随重定向（上限 5 跳），防重定向绕过内网校验。
     * 每跳发送前二次解析校验，缩小 DNS rebinding 窗口：java.net.http.HttpClient
     * 无自定义 DNS 入口、无法把连接绑定到校验过的地址，校验与连接间的 TOCTOU
     * 只能靠二次校验 + JVM DNS 缓存（两次解析通常命中同一缓存结果）缓解，
     * 不能完全消除；彻底修复需自管 Socket 并保留 Host/SNI/证书校验。
     */
    private HttpResponse<byte[]> fetchFollowingRedirects(URI uri)
            throws IOException, InterruptedException {
        URI current = uri;
        for (int hop = 0; hop <= 5; hop++) {
            validateExternalUrl(current);
            HttpRequest request =
                    HttpRequest.newBuilder(current)
                            .timeout(Duration.ofSeconds(60))
                            .header(
                                    "Accept",
                                    "text/plain,text/html,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document,*/*")
                            .header("User-Agent", "ShiYuAI-KnowledgeImport/1.0")
                            .GET()
                            .build();
            // 发送前紧贴连接再解析校验一次：首检后 DNS 改指内网（rebinding）在此拦截。
            validateExternalUrl(current);
            HttpResponse<byte[]> response =
                    httpClient.send(request, ignored -> new LimitedBodySubscriber(MAX_IMPORT_BYTES));
            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                String location = response.headers().firstValue("Location").orElse(null);
                if (location == null || hop == 5) {
                    throw new ServiceException("网页内容获取失败，HTTP 状态码: " + status);
                }
                current = current.resolve(location.trim());
                continue;
            }
            if (status < 200 || status >= 300) {
                throw new ServiceException("网页内容获取失败，HTTP 状态码: " + status);
            }
            return response;
        }
        throw new ServiceException("网页重定向次数过多");
    }

    private Charset charsetOf(String contentType) {
        for (String part : contentType.split(";")) {
            String trimmed = part.trim();
            if (trimmed.toLowerCase(Locale.ROOT).startsWith("charset=")) {
                try {
                    return Charset.forName(trimmed.substring("charset=".length()).trim());
                } catch (RuntimeException ignored) {
                    return StandardCharsets.UTF_8;
                }
            }
        }
        return StandardCharsets.UTF_8;
    }

    private String extensionOf(String name) {
        int index = name.lastIndexOf('.');
        return index < 0 ? "" : name.substring(index + 1).toLowerCase(Locale.ROOT);
    }

    private String replaceExtension(String name, String extension) {
        int index = name.lastIndexOf('.');
        String base = index <= 0 ? name : name.substring(0, index);
        return (base.isBlank() ? "web-page" : base) + "." + extension;
    }

    private String extensionFor(String contentType) {
        return switch (contentType) {
            case "application/pdf" -> "pdf";
            case "application/vnd.openxmlformats-officedocument.wordprocessingml.document" ->
                    "docx";
            case "text/markdown", "text/x-markdown" -> "md";
            case "text/plain" -> "txt";
            default -> null;
        };
    }

    /** 在响应接收过程中限制累计字节，超限时取消下载而不是继续缓冲整个响应。 */
    static final class LimitedBodySubscriber implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> delegate =
                HttpResponse.BodySubscribers.ofByteArray();
        private final long limit;
        private long received;
        private Flow.Subscription subscription;
        private boolean done;

        LimitedBodySubscriber(long limit) {
            this.limit = limit;
        }

        /** {@inheritDoc} */
        @Override
        public CompletionStage<byte[]> getBody() {
            return delegate.getBody();
        }

        /** {@inheritDoc} */
        @Override
        public void onSubscribe(Flow.Subscription value) {
            subscription = value;
            delegate.onSubscribe(value);
        }

        /** {@inheritDoc} */
        @Override
        public void onNext(List<ByteBuffer> buffers) {
            if (done) return;
            for (ByteBuffer buffer : buffers) {
                if (buffer.remaining() > limit - received) {
                    done = true;
                    subscription.cancel();
                    delegate.onError(new IOException("网页内容超过下载大小限制"));
                    return;
                }
                received += buffer.remaining();
            }
            delegate.onNext(buffers);
        }

        /** {@inheritDoc} */
        @Override
        public void onError(Throwable error) {
            if (done) return;
            done = true;
            delegate.onError(error);
        }

        /** {@inheritDoc} */
        @Override
        public void onComplete() {
            if (done) return;
            done = true;
            delegate.onComplete();
        }
    }

    private void requireEditor(ActorContext actor, Long spaceId) {
        if (actor == null) {
            throw new ServiceException("当前租户上下文不存在");
        }
        spaceService.requireAccess(spaceId, KnowledgeSpaceService.SpaceRole.EDITOR, actor);
    }

    private String namespace(ActorContext actor, Long spaceId) {
        return "knowledge/" + actor.tenantId().value() + "/" + spaceId;
    }

    private void deleteQuietly(ObjectStorage.StoredObject stored) {
        if (stored == null) return;
        try {
            objectStorage.delete(stored.objectKey());
        } catch (IOException cleanupFailure) {
            log.warn(
                    "上传失败后清理已写对象失败，产生孤儿对象: objectKey={}",
                    stored.objectKey(),
                    cleanupFailure);
        }
    }

    /**
     * URL 导入的 SSRF 校验：仅 http/https、无 userinfo、端口限 80/443，解析出的
     * 全部 A/AAAA 逐个分类，拒绝回环/RFC1918/CGNAT/ULA/链路本地（含元数据）/
     * 组播/保留网段及 IPv4-mapped、NAT64、6to4 内嵌私有地址。原实现仅靠
     * InetAddress 的 isSiteLocalAddress 等判断，漏检 CGNAT、ULA、端口与 userinfo。
     */
    private void validateExternalUrl(URI uri) {
        try {
            SsrfGuard.validateHttpUrl(uri, SsrfGuard.Options.publicWebUrl(), hostResolver);
        } catch (IllegalArgumentException exception) {
            throw new ServiceException(exception.getMessage(), exception);
        }
    }

    private String fileName(URI uri) {
        String path = uri.getPath();
        if (path == null || path.isBlank() || path.endsWith("/")) return "web-page.html";
        String name = path.substring(path.lastIndexOf('/') + 1);
        return name.isBlank() ? "web-page.html" : name;
    }

    private String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
