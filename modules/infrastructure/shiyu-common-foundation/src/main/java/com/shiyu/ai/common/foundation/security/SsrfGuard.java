package com.shiyu.ai.common.foundation.security;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;

/**
 * SSRF 防护校验：用户可控的出站 URL（模型平台 baseUrl、知识库 URL 导入）在保存与调用前
 * 统一过此校验。仅允许 http/https、无 userinfo、主机可解析，且解析出的全部 A/AAAA
 * 地址逐个分类：恒拦截类（链路本地含云元数据 169.254.169.254、组播、保留/文档/基准
 * 网段、未指定地址等）任何场景都拒绝；私有类（回环、RFC1918、CGNAT 100.64/10、
 * IPv6 ULA fc00::/7、废弃站点本地 fec0::/10）默认拒绝，仅在调用方明确允许本地部署
 * （如 Ollama 平台）时放行。IPv4-mapped、NAT64、6to4 等内嵌 IPv4 的 IPv6 地址按内嵌
 * 地址分类，防止借封装绕过。
 *
 * <p>注意 TOCTOU 残留：校验解析与 HTTP 客户端实际连接时的再次解析之间存在时间窗，
 * DNS rebinding 理论上仍可利用（JVM DNS 缓存使两次解析通常命中同一结果，但不构成
 * 保证）。彻底消除需要把连接绑定到校验过的地址（自管 Socket 或支持自定义 DNS 的
 * 客户端并保留 Host/SNI/证书校验），当前调用方以连接前二次校验缩小窗口。
 */
public final class SsrfGuard {

    /** 地址分类：全球可路由、私有（本地部署可放行）、恒拦截（任何场景拒绝）。 */
    public enum AddressClass {
        GLOBAL,
        PRIVATE,
        BLOCKED
    }

    /** 主机解析入口，生产用 {@link InetAddress#getAllByName}，测试可注入桩解析器。 */
    @FunctionalInterface
    public interface HostResolver {
        /**
         * 解析主机的全部 A/AAAA 地址。
         *
         * @param host 主机名或 IP 字面量
         * @return 全部解析结果
         * @throws UnknownHostException 无法解析时抛出
         */
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    /**
     * 校验选项。
     *
     * @param allowPrivateAddresses 是否放行私有类地址（本地部署场景，如 Ollama）
     * @param restrictToWebPorts 是否把显式端口限制为 80/443（URL 导入场景）
     * @param failOnUnresolvableHost 主机无法解析时是否拒绝；保存侧拒绝（无法校验即不落库），
     *     调用侧可放行以免 DNS 抖动打挂已保存平台，但已解析出的私有地址仍拦截
     */
    public record Options(
            boolean allowPrivateAddresses,
            boolean restrictToWebPorts,
            boolean failOnUnresolvableHost) {

        /** 公网抓取场景：拒绝私有、端口限 80/443、无法解析即拒绝。 */
        public static Options publicWebUrl() {
            return new Options(false, true, true);
        }
    }

    private SsrfGuard() {}

    /**
     * 校验 URL 字符串并返回解析出的全部地址（无法解析且选项放行时为空列表）。
     *
     * @param rawUrl 待校验 URL，不能为空
     * @param options 校验选项
     * @return 解析出的全部地址
     * @throws IllegalArgumentException URL 非法或命中拦截规则时抛出，消息不回显 URL 原文
     *     （避免 userinfo 中的口令进入日志/响应）
     */
    public static List<InetAddress> validateHttpUrl(String rawUrl, Options options) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("URL 不能为空");
        }
        URI uri;
        try {
            uri = URI.create(rawUrl.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("URL 格式不正确", exception);
        }
        return validateHttpUrl(uri, options, InetAddress::getAllByName);
    }

    /**
     * 校验 URI 并返回解析出的全部地址，解析器可注入以便测试 DNS rebinding 等场景。
     *
     * @param uri 待校验 URI
     * @param options 校验选项
     * @param resolver 主机解析器
     * @return 解析出的全部地址（无法解析且选项放行时为空列表）
     * @throws IllegalArgumentException URI 非法或命中拦截规则时抛出
     */
    public static List<InetAddress> validateHttpUrl(
            URI uri, Options options, HostResolver resolver) {
        if (uri == null
                || uri.getScheme() == null
                || (!"http".equalsIgnoreCase(uri.getScheme())
                        && !"https".equalsIgnoreCase(uri.getScheme()))) {
            throw new IllegalArgumentException("仅支持 http/https URL");
        }
        if (uri.getUserInfo() != null) {
            throw new IllegalArgumentException("URL 不允许包含用户信息");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank() || host.indexOf('%') >= 0) {
            // getHost 为 null 覆盖下划线主机、畸形 IPv4 等 URI 无法识别为合法主机的写法；
            // % 为 IPv6 zone id，仅对链路本地有意义，一律拒绝。
            throw new IllegalArgumentException("URL 主机不合法");
        }
        int port = uri.getPort();
        if (port != -1 && (port < 1 || port > 65535)) {
            throw new IllegalArgumentException("URL 端口不合法");
        }
        if (options.restrictToWebPorts() && port != -1 && port != 80 && port != 443) {
            throw new IllegalArgumentException("仅允许 80/443 端口");
        }
        InetAddress[] addresses;
        try {
            addresses = resolver.resolve(host);
        } catch (UnknownHostException exception) {
            if (options.failOnUnresolvableHost()) {
                throw new IllegalArgumentException("无法解析 URL 主机: " + host, exception);
            }
            return List.of();
        }
        if (addresses == null || addresses.length == 0) {
            if (options.failOnUnresolvableHost()) {
                throw new IllegalArgumentException("无法解析 URL 主机: " + host);
            }
            return List.of();
        }
        for (InetAddress address : addresses) {
            AddressClass addressClass = classify(address);
            if (addressClass == AddressClass.BLOCKED
                    || (addressClass == AddressClass.PRIVATE
                            && !options.allowPrivateAddresses())) {
                // 全部地址逐个校验：混合公网+私有解析结果（rebinding 常见形态）同样拒绝。
                throw new IllegalArgumentException("不允许访问内网或本机地址: " + host);
            }
        }
        return List.copyOf(Arrays.asList(addresses));
    }

    /**
     * 按原始字节分类地址，内嵌 IPv4 的 IPv6 形式按内嵌地址分类。
     *
     * @param address IPv4（4 字节）或 IPv6（16 字节）地址
     * @return 地址分类；长度非法时按恒拦截处理（fail closed）
     */
    public static AddressClass classify(InetAddress address) {
        return address == null ? AddressClass.BLOCKED : classify(address.getAddress());
    }

    /**
     * 按原始字节分类地址，内嵌 IPv4 的 IPv6 形式按内嵌地址分类。
     *
     * @param bytes IPv4（4 字节）或 IPv6（16 字节）地址字节
     * @return 地址分类；长度非法时按恒拦截处理（fail closed）
     */
    public static AddressClass classify(byte[] bytes) {
        if (bytes == null) {
            return AddressClass.BLOCKED;
        }
        if (bytes.length == 4) {
            return classifyIpv4(bytes, 0);
        }
        if (bytes.length != 16) {
            return AddressClass.BLOCKED;
        }
        int b0 = bytes[0] & 0xff;
        int b1 = bytes[1] & 0xff;
        boolean headZero = true;
        for (int i = 0; i < 10; i++) {
            if (bytes[i] != 0) {
                headZero = false;
                break;
            }
        }
        if (headZero && bytes[10] == (byte) 0xff && bytes[11] == (byte) 0xff) {
            // IPv4-mapped ::ffff:a.b.c.d
            return classifyIpv4(bytes, 12);
        }
        if (headZero && bytes[10] == 0 && bytes[11] == 0) {
            // :: 未指定、::1 回环，其余 ::a.b.c.d 为废弃的 IPv4-compatible 形式。
            boolean tailZero =
                    bytes[12] == 0 && bytes[13] == 0 && bytes[14] == 0 && bytes[15] == 0;
            if (tailZero) {
                return AddressClass.BLOCKED;
            }
            if (bytes[12] == 0 && bytes[13] == 0 && bytes[14] == 0 && bytes[15] == 1) {
                return AddressClass.PRIVATE;
            }
            return classifyIpv4(bytes, 12);
        }
        if (b0 == 0 && b1 == 0x64 && (bytes[2] & 0xff) == 0xff && (bytes[3] & 0xff) == 0x9b) {
            // NAT64：64:ff9b::/96 为 well-known 前缀，按内嵌 IPv4 分类；
            // 64:ff9b:1::/48 为本地用途 NAT64，恒拦截。
            if (bytes[4] == 0 && bytes[5] == 1) {
                return AddressClass.BLOCKED;
            }
            boolean middleZero = true;
            for (int i = 4; i < 12; i++) {
                if (bytes[i] != 0) {
                    middleZero = false;
                    break;
                }
            }
            if (middleZero) {
                return classifyIpv4(bytes, 12);
            }
            return AddressClass.BLOCKED;
        }
        if (b0 == 0x20 && b1 == 0x02) {
            // 6to4 2002::/16，内嵌 IPv4 在第 2-5 字节。
            return classifyIpv4(bytes, 2);
        }
        if (b0 == 0x01 && b1 == 0 && bytes[2] == 0 && bytes[3] == 0
                && bytes[4] == 0 && bytes[5] == 0 && bytes[6] == 0 && bytes[7] == 0) {
            // 100::/64 discard-only。
            return AddressClass.BLOCKED;
        }
        if (b0 == 0x20 && b1 == 0x01 && (bytes[2] & 0xff) == 0x0d && (bytes[3] & 0xff) == 0xb8) {
            // 2001:db8::/32 文档网段。
            return AddressClass.BLOCKED;
        }
        if ((b0 & 0xfe) == 0xfc) {
            // fc00::/7 ULA。
            return AddressClass.PRIVATE;
        }
        if (b0 == 0xfe && (b1 & 0xc0) == 0x80) {
            // fe80::/10 链路本地。
            return AddressClass.BLOCKED;
        }
        if (b0 == 0xfe && (b1 & 0xc0) == 0xc0) {
            // fec0::/10 废弃站点本地。
            return AddressClass.PRIVATE;
        }
        if (b0 == 0xff) {
            // ff00::/8 组播。
            return AddressClass.BLOCKED;
        }
        return AddressClass.GLOBAL;
    }

    private static AddressClass classifyIpv4(byte[] bytes, int offset) {
        int a = bytes[offset] & 0xff;
        int b = bytes[offset + 1] & 0xff;
        int c = bytes[offset + 2] & 0xff;
        if (a == 0) {
            // 0.0.0.0/8 "本机"网段，连接 0.x 在多数系统上落到本机。
            return AddressClass.BLOCKED;
        }
        if (a == 10 || a == 127 || (a == 172 && (b & 0xf0) == 16) || (a == 192 && b == 168)) {
            return AddressClass.PRIVATE;
        }
        if (a == 100 && (b & 0xc0) == 0x40) {
            // 100.64.0.0/10 CGNAT，云厂商内网与运营商级 NAT 均在此段。
            return AddressClass.PRIVATE;
        }
        if (a == 169 && b == 254) {
            // 链路本地，含云元数据 169.254.169.254。
            return AddressClass.BLOCKED;
        }
        if (a == 192 && b == 0 && (c == 0 || c == 2)) {
            // 192.0.0.0/24 IETF 特殊用途、192.0.2.0/24 文档网段。
            return AddressClass.BLOCKED;
        }
        if (a == 192 && b == 88 && c == 99) {
            // 192.88.99.0/24 废弃 6to4 中继 anycast。
            return AddressClass.BLOCKED;
        }
        if (a == 198 && (b & 0xfe) == 18) {
            // 198.18.0.0/15 基准测试网段。
            return AddressClass.BLOCKED;
        }
        if ((a == 198 && b == 51 && c == 100) || (a == 203 && b == 0 && c == 113)) {
            // 文档网段 TEST-NET-2/3。
            return AddressClass.BLOCKED;
        }
        if (a >= 224) {
            // 组播、保留与广播。
            return AddressClass.BLOCKED;
        }
        return AddressClass.GLOBAL;
    }
}
