package com.shiyu.ai.model.implementation.infrastructure.preflight;

import com.shiyu.ai.common.foundation.http.HttpClientFactory;
import com.shiyu.ai.model.contract.model.ChatErrorCode;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;

/**
 * 以轻量 GET 请求探活模型平台端点，不触发模型生成、不消耗配额。
 *
 * <p>OpenAI 兼容平台探 {@code /models}（baseUrl 不以 {@code /v1} 结尾时再试
 * {@code /v1/models}），带 Bearer 凭据以便同时验出凭据无效；Ollama 探
 * {@code /api/tags}。判定口径：2xx 可达；401/403 凭据无效；429 限流；
 * 5xx 平台故障；连接拒绝/DNS/超时不可达。OpenAI 兼容端点两条路径都 404 时
 * 视为端点不支持探活路径、放行生成，避免误杀自托管兼容端点。
 */
public final class HttpPlatformProbe {

    private HttpPlatformProbe() {}

    /**
     * 探活 OpenAI 兼容平台（OpenAI、OpenRouter、硅基流动、DeepSeek 等）。
     *
     * @param baseUrl 平台 Base URL
     * @param apiKey 平台 API Key，可为空（不带凭据探活）
     * @param timeout 单次请求超时
     * @return 探活结果
     */
    public static PlatformProbeResult probeOpenAiCompatible(
            String baseUrl, String apiKey, Duration timeout) {
        String base = trimTrailingSlash(baseUrl);
        if (base == null) {
            return PlatformProbeResult.failed("平台地址未配置", ChatErrorCode.CONFIG_MISSING);
        }
        List<String> paths =
                base.endsWith("/v1") ? List.of("/models") : List.of("/models", "/v1/models");
        PlatformProbeResult last = null;
        for (String path : paths) {
            last = get(base + path, apiKey, timeout);
            if (last.reachable() || last.errorCode() != ChatErrorCode.UPSTREAM_BAD_REQUEST) {
                return last;
            }
        }
        // 两条探活路径都 404：端点可能不支持 /models，放行生成由实际调用判定。
        return PlatformProbeResult.ok();
    }

    /**
     * 探活 Ollama 本地服务。
     *
     * @param baseUrl Ollama 服务地址
     * @param timeout 单次请求超时
     * @return 探活结果
     */
    public static PlatformProbeResult probeOllama(String baseUrl, Duration timeout) {
        String base = trimTrailingSlash(baseUrl);
        if (base == null) {
            return PlatformProbeResult.failed("Ollama 地址未配置", ChatErrorCode.CONFIG_MISSING);
        }
        PlatformProbeResult result = get(base + "/api/tags", null, timeout);
        if (!result.reachable() && result.errorCode() == ChatErrorCode.UPSTREAM_BAD_REQUEST) {
            return PlatformProbeResult.failed(
                    "Ollama 服务响应异常（HTTP 404），请确认地址指向 Ollama 服务",
                    ChatErrorCode.PLATFORM_UNAVAILABLE);
        }
        return result;
    }

    private static PlatformProbeResult get(String url, String apiKey, Duration timeout) {
        HttpRequest.Builder builder =
                HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(timeout)
                        .header("Accept", "application/json")
                        .GET();
        if (apiKey != null && !apiKey.isBlank()) {
            builder.header("Authorization", "Bearer " + apiKey.trim());
        }
        try {
            HttpClient client = HttpClientFactory.newClient(timeout);
            HttpResponse<Void> response =
                    client.send(builder.build(), HttpResponse.BodyHandlers.discarding());
            int status = response.statusCode();
            if (status >= 200 && status < 300) return PlatformProbeResult.ok();
            if (status == 401 || status == 403) {
                return PlatformProbeResult.failed(
                        "凭据无效或无权限（HTTP " + status + "），请检查 API Key 配置",
                        ChatErrorCode.UPSTREAM_AUTH);
            }
            if (status == 429) {
                return PlatformProbeResult.failed(
                        "平台限流（HTTP 429），请稍后重试", ChatErrorCode.UPSTREAM_RATE_LIMIT);
            }
            if (status >= 500) {
                return PlatformProbeResult.failed(
                        "平台服务故障（HTTP " + status + "）", ChatErrorCode.UPSTREAM_SERVER_ERROR);
            }
            return PlatformProbeResult.failed(
                    "平台响应异常（HTTP " + status + "）", ChatErrorCode.UPSTREAM_BAD_REQUEST);
        } catch (HttpTimeoutException e) {
            return PlatformProbeResult.failed(
                    "连接超时（" + timeout.toSeconds() + " 秒内无响应）",
                    ChatErrorCode.UPSTREAM_TIMEOUT);
        } catch (ConnectException e) {
            return PlatformProbeResult.failed(
                    "连接被拒绝，服务未启动或地址错误", ChatErrorCode.UPSTREAM_UNAVAILABLE);
        } catch (UnknownHostException e) {
            return PlatformProbeResult.failed(
                    "域名无法解析，请检查平台地址", ChatErrorCode.UPSTREAM_UNAVAILABLE);
        } catch (IOException e) {
            return PlatformProbeResult.failed(
                    "网络连接失败：" + e.getClass().getSimpleName(),
                    ChatErrorCode.UPSTREAM_UNAVAILABLE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return PlatformProbeResult.failed("预检被中断", ChatErrorCode.CANCELLED);
        } catch (IllegalArgumentException e) {
            return PlatformProbeResult.failed(
                    "平台地址无效，请检查配置", ChatErrorCode.CONFIG_MISSING);
        }
    }

    private static String trimTrailingSlash(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) return null;
        return baseUrl.trim().replaceAll("/+$", "");
    }
}
