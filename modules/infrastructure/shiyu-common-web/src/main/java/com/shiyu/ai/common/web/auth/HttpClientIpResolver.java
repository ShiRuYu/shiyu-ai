package com.shiyu.ai.common.web.auth;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 根据请求上下文解析或路由 Http Client Ip 相关的处理能力。
 *
 * <p>代理头只在直连方是已配置的可信代理时才采信：可信代理列表来自配置
 * {@code shiyu.web.trusted-proxies}（逗号分隔的 IP 列表），默认不配置任何可信代理，
 * 此时一律返回连接地址，客户端伪造的 {@code X-Forwarded-For} 无法绕过登录限流。
 * 直连方是可信代理时，沿 {@code X-Forwarded-For} 链从右向左找第一个不可信地址
 * 作为客户端 IP；整条链都可信时取最左端。
 */
@Component
public class HttpClientIpResolver implements ClientIpResolver {

    /**
     * 当前 HTTP 请求；Spring 注入的是请求作用域代理，每次调用取到的是正在处理的请求。
     */
    private final HttpServletRequest request;

    /**
     * 已配置的可信代理（已去空格、去空）；为 null 表示未配置，走兼容旧行为。
     */
    private final List<String> trustedProxies;

    /**
     * 兼容旧行为的构造：信任全部代理头，仅供已有调用方过渡使用。
     *
     * @param request 当前 HTTP 请求
     * @deprecated 代理头可被客户端任意伪造；生产装配请使用 Spring 注入的 Bean
     *     （走 {@link #HttpClientIpResolver(HttpServletRequest, List)}）。
     */
    @Deprecated(since = "1.0.0", forRemoval = false)
    public HttpClientIpResolver(HttpServletRequest request) {
        this.request = request;
        this.trustedProxies = null;
    }

    /**
     * Spring 装配构造：可信代理列表在构造时去空格、去空项并冻结；为空表示不信任
     * 任何代理头，客户端 IP 一律取连接地址。
     *
     * @param request 当前 HTTP 请求（请求作用域代理）
     * @param trustedProxies 配置 {@code shiyu.web.trusted-proxies} 解析出的可信代理 IP 列表，
     *     缺省为空
     */
    @Autowired
    public HttpClientIpResolver(
            HttpServletRequest request,
            @Value("${shiyu.web.trusted-proxies:}") List<String> trustedProxies) {
        this.request = request;
        List<String> normalized = new ArrayList<>();
        if (trustedProxies != null) {
            for (String proxy : trustedProxies) {
                String trimmed = proxy == null ? null : proxy.trim();
                if (trimmed != null && !trimmed.isEmpty()) {
                    normalized.add(trimmed);
                }
            }
        }
        this.trustedProxies = List.copyOf(normalized);
    }

    /**
     * 按可信代理规则解析客户端 IP：直连方不在可信列表时忽略全部代理头、返回连接地址；
     * 直连方是可信代理时沿 {@code X-Forwarded-For} 链从右向左取第一个不可信地址
     * （整条链都可信则取最左端），无该头时依次看 {@code X-Real-IP}、
     * {@code Proxy-Client-IP}、{@code WL-Proxy-Client-IP}。旧构造（可信列表为
     * {@code null}）走无条件信任代理头的兼容路径。
     *
     * @return 客户端 IP；连接地址也取不到时返回 {@code "unknown"}
     */
    @Override
    public String currentClientIp() {
        String remoteAddr = trimToNull(request.getRemoteAddr());
        if (trustedProxies == null) {
            return legacyResolve(remoteAddr);
        }
        if (remoteAddr == null) {
            return "unknown";
        }
        if (!trustedProxies.contains(remoteAddr)) {
            // 直连方不在可信代理列表中：代理头不可信，直接取连接地址。
            return remoteAddr;
        }
        // 直连方是可信代理，代理头才可采信。
        List<String> chain = forwardedChain();
        if (!chain.isEmpty()) {
            chain.add(remoteAddr);
            String clientIp = remoteAddr;
            for (int i = chain.size() - 1; i >= 0; i--) {
                String address = chain.get(i);
                clientIp = address;
                if (!trustedProxies.contains(address)) {
                    break;
                }
            }
            return clientIp;
        }
        String single = firstUsable(
                request.getHeader("X-Real-IP"),
                request.getHeader("Proxy-Client-IP"),
                request.getHeader("WL-Proxy-Client-IP"));
        return single == null ? remoteAddr : firstForwardedAddress(single);
    }

    /** 兼容旧行为：无条件信任代理头，仅供未配置可信代理的旧调用方过渡使用。 */
    private String legacyResolve(String remoteAddr) {
        String ip =
                firstUsable(
                        request.getHeader("X-Forwarded-For"),
                        request.getHeader("X-Real-IP"),
                        request.getHeader("Proxy-Client-IP"),
                        request.getHeader("WL-Proxy-Client-IP"),
                        remoteAddr);
        return ip == null ? "unknown" : firstForwardedAddress(ip);
    }

    /** 解析 X-Forwarded-For 链：按逗号拆分，去空格、去空值与 unknown 占位。 */
    private List<String> forwardedChain() {
        List<String> chain = new ArrayList<>();
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null) {
            for (String part : forwardedFor.split(",")) {
                String address = trimToNull(part);
                if (address != null && !"unknown".equalsIgnoreCase(address)) {
                    chain.add(address);
                }
            }
        }
        return chain;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String firstUsable(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null
                    && !candidate.isBlank()
                    && !"unknown".equalsIgnoreCase(candidate.trim())) {
                return candidate.trim();
            }
        }
        return null;
    }

    private static String firstForwardedAddress(String value) {
        int comma = value.indexOf(',');
        return comma < 0 ? value : value.substring(0, comma).trim();
    }
}
