package com.shiyu.ai.common.foundation.security;

import static org.junit.jupiter.api.Assertions.*;

import com.shiyu.ai.common.foundation.security.SsrfGuard.AddressClass;
import com.shiyu.ai.common.foundation.security.SsrfGuard.Options;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Map;

/**
 * 验证 SSRF 校验：IPv4/IPv6 地址分类（含 CGNAT、ULA、元数据、mapped/NAT64/6to4
 * 内嵌地址）、scheme/userinfo/端口限制、混合解析结果拒绝、私有放行时恒拦截类仍拒绝、
 * 无法解析时按选项 fail-closed 或放行。
 */
class SsrfGuardTest {

    @Test
    void classifiesIpv4Ranges() {
        assertEquals(AddressClass.GLOBAL, SsrfGuard.classify(ipv4(8, 8, 8, 8)));
        assertEquals(AddressClass.GLOBAL, SsrfGuard.classify(ipv4(93, 184, 216, 34)));
        assertEquals(AddressClass.GLOBAL, SsrfGuard.classify(ipv4(100, 128, 0, 1)));
        assertEquals(AddressClass.GLOBAL, SsrfGuard.classify(ipv4(172, 32, 0, 1)));
        assertEquals(AddressClass.PRIVATE, SsrfGuard.classify(ipv4(10, 0, 0, 1)));
        assertEquals(AddressClass.PRIVATE, SsrfGuard.classify(ipv4(172, 16, 0, 1)));
        assertEquals(AddressClass.PRIVATE, SsrfGuard.classify(ipv4(172, 31, 255, 1)));
        assertEquals(AddressClass.PRIVATE, SsrfGuard.classify(ipv4(192, 168, 1, 1)));
        assertEquals(AddressClass.PRIVATE, SsrfGuard.classify(ipv4(127, 0, 0, 1)));
        assertEquals(AddressClass.PRIVATE, SsrfGuard.classify(ipv4(100, 64, 0, 1)));
        assertEquals(AddressClass.PRIVATE, SsrfGuard.classify(ipv4(100, 127, 255, 254)));
        assertEquals(AddressClass.BLOCKED, SsrfGuard.classify(ipv4(169, 254, 169, 254)));
        assertEquals(AddressClass.BLOCKED, SsrfGuard.classify(ipv4(0, 0, 0, 0)));
        assertEquals(AddressClass.BLOCKED, SsrfGuard.classify(ipv4(0, 1, 2, 3)));
        assertEquals(AddressClass.BLOCKED, SsrfGuard.classify(ipv4(192, 0, 0, 1)));
        assertEquals(AddressClass.BLOCKED, SsrfGuard.classify(ipv4(192, 0, 2, 1)));
        assertEquals(AddressClass.BLOCKED, SsrfGuard.classify(ipv4(198, 18, 0, 1)));
        assertEquals(AddressClass.BLOCKED, SsrfGuard.classify(ipv4(198, 51, 100, 1)));
        assertEquals(AddressClass.BLOCKED, SsrfGuard.classify(ipv4(203, 0, 113, 1)));
        assertEquals(AddressClass.BLOCKED, SsrfGuard.classify(ipv4(224, 0, 0, 1)));
        assertEquals(AddressClass.BLOCKED, SsrfGuard.classify(ipv4(240, 0, 0, 1)));
        assertEquals(AddressClass.BLOCKED, SsrfGuard.classify(ipv4(255, 255, 255, 255)));
    }

    @Test
    void classifiesIpv6AndEmbeddedIpv4() {
        assertEquals(AddressClass.GLOBAL,
                SsrfGuard.classify(ipv6(0x2606, 0x4700, 0x4700, 0, 0, 0, 0, 0x1111)));
        assertEquals(AddressClass.PRIVATE,
                SsrfGuard.classify(ipv6(0, 0, 0, 0, 0, 0, 0, 1)));
        assertEquals(AddressClass.BLOCKED,
                SsrfGuard.classify(ipv6(0, 0, 0, 0, 0, 0, 0, 0)));
        assertEquals(AddressClass.PRIVATE,
                SsrfGuard.classify(ipv6(0xfd00, 0, 0, 0, 0, 0, 0, 1)));
        assertEquals(AddressClass.PRIVATE,
                SsrfGuard.classify(ipv6(0xfc00, 0, 0, 0, 0, 0, 0, 1)));
        assertEquals(AddressClass.BLOCKED,
                SsrfGuard.classify(ipv6(0xfe80, 0, 0, 0, 0, 0, 0, 1)));
        assertEquals(AddressClass.PRIVATE,
                SsrfGuard.classify(ipv6(0xfec0, 0, 0, 0, 0, 0, 0, 1)));
        assertEquals(AddressClass.BLOCKED,
                SsrfGuard.classify(ipv6(0xff02, 0, 0, 0, 0, 0, 0, 1)));
        assertEquals(AddressClass.BLOCKED,
                SsrfGuard.classify(ipv6(0x2001, 0x0db8, 0, 0, 0, 0, 0, 1)));
        assertEquals(AddressClass.BLOCKED,
                SsrfGuard.classify(ipv6(0x0100, 0, 0, 0, 0, 0, 0, 1)));
        // IPv4-mapped ::ffff:a.b.c.d 按内嵌地址分类。
        assertEquals(AddressClass.PRIVATE,
                SsrfGuard.classify(ipv6(0, 0, 0, 0, 0, 0xffff, 0x7f00, 0x0001)));
        assertEquals(AddressClass.BLOCKED,
                SsrfGuard.classify(ipv6(0, 0, 0, 0, 0, 0xffff, 0xa9fe, 0xa9fe)));
        assertEquals(AddressClass.GLOBAL,
                SsrfGuard.classify(ipv6(0, 0, 0, 0, 0, 0xffff, 0x0808, 0x0808)));
        // NAT64 64:ff9b::/96 按内嵌地址分类，64:ff9b:1::/48 恒拦截。
        assertEquals(AddressClass.BLOCKED,
                SsrfGuard.classify(ipv6(0x0064, 0xff9b, 0, 0, 0, 0, 0xa9fe, 0xa9fe)));
        assertEquals(AddressClass.GLOBAL,
                SsrfGuard.classify(ipv6(0x0064, 0xff9b, 0, 0, 0, 0, 0x0808, 0x0808)));
        assertEquals(AddressClass.BLOCKED,
                SsrfGuard.classify(ipv6(0x0064, 0xff9b, 0x0001, 0, 0, 0, 0, 1)));
        // 6to4 2002::/16 按内嵌地址分类。
        assertEquals(AddressClass.PRIVATE,
                SsrfGuard.classify(ipv6(0x2002, 0x0a00, 0x0001, 0, 0, 0, 0, 1)));
        assertEquals(AddressClass.BLOCKED, SsrfGuard.classify(new byte[3]));
        assertEquals(AddressClass.BLOCKED, SsrfGuard.classify((byte[]) null));
    }

    @Test
    void validatesSchemeUserinfoPortsAndMixedResolution() throws Exception {
        Map<String, InetAddress[]> dns = Map.of(
                "public.test", new InetAddress[] {address(93, 184, 216, 34)},
                "mixed.test", new InetAddress[] {
                    address(93, 184, 216, 34), address(10, 0, 0, 1)});
        SsrfGuard.HostResolver resolver = host -> {
            InetAddress[] result = dns.get(host);
            if (result == null) {
                throw new UnknownHostException(host);
            }
            return result;
        };
        Options web = Options.publicWebUrl();
        assertEquals(1, SsrfGuard.validateHttpUrl(
                URI.create("https://public.test/a"), web, resolver).size());
        assertEquals(1, SsrfGuard.validateHttpUrl(
                URI.create("http://public.test:80/a"), web, resolver).size());
        assertThrows(IllegalArgumentException.class, () -> SsrfGuard.validateHttpUrl(
                URI.create("https://mixed.test/a"), web, resolver));
        assertThrows(IllegalArgumentException.class, () -> SsrfGuard.validateHttpUrl(
                URI.create("ftp://public.test/a"), web, resolver));
        assertThrows(IllegalArgumentException.class, () -> SsrfGuard.validateHttpUrl(
                URI.create("https://user:secret@public.test/a"), web, resolver));
        assertThrows(IllegalArgumentException.class, () -> SsrfGuard.validateHttpUrl(
                URI.create("http://public.test:8080/a"), web, resolver));
        assertThrows(IllegalArgumentException.class, () -> SsrfGuard.validateHttpUrl(
                URI.create("http://foo_bar.test/a"), web, resolver));
        // 平台场景不限端口：公网地址的任意端口放行。
        Options platform = new Options(false, false, true);
        assertEquals(1, SsrfGuard.validateHttpUrl(
                URI.create("https://public.test:8443/v1"), platform, resolver).size());
    }

    @Test
    void allowPrivateStillRejectsBlockedAndUnresolvableFollowsOption() {
        Options ollama = new Options(true, false, true);
        assertDoesNotThrow(() ->
                SsrfGuard.validateHttpUrl("http://127.0.0.1:11434", ollama));
        assertDoesNotThrow(() ->
                SsrfGuard.validateHttpUrl("http://192.168.1.10:11434", ollama));
        assertDoesNotThrow(() ->
                SsrfGuard.validateHttpUrl("http://[fd00::1]:11434", ollama));
        // 元数据/链路本地即使放行私有也拒绝。
        assertThrows(IllegalArgumentException.class, () ->
                SsrfGuard.validateHttpUrl("http://169.254.169.254/latest/meta-data", ollama));
        assertThrows(IllegalArgumentException.class, () ->
                SsrfGuard.validateHttpUrl("http://[fe80::1]/", ollama));

        Options strict = new Options(false, false, true);
        assertThrows(IllegalArgumentException.class, () ->
                SsrfGuard.validateHttpUrl("http://[::ffff:127.0.0.1]/v1", strict));
        assertThrows(IllegalArgumentException.class, () ->
                SsrfGuard.validateHttpUrl("http://100.64.0.1/v1", strict));

        SsrfGuard.HostResolver failing = host -> {
            throw new UnknownHostException(host);
        };
        assertThrows(IllegalArgumentException.class, () -> SsrfGuard.validateHttpUrl(
                URI.create("https://missing.test/v1"), strict, failing));
        assertTrue(SsrfGuard.validateHttpUrl(
                        URI.create("https://missing.test/v1"),
                        new Options(false, false, false), failing)
                .isEmpty());
    }

    private static byte[] ipv4(int a, int b, int c, int d) {
        return new byte[] {(byte) a, (byte) b, (byte) c, (byte) d};
    }

    private static byte[] ipv6(int... groups) {
        byte[] bytes = new byte[16];
        for (int i = 0; i < 8; i++) {
            bytes[i * 2] = (byte) (groups[i] >> 8);
            bytes[i * 2 + 1] = (byte) groups[i];
        }
        return bytes;
    }

    private static InetAddress address(int a, int b, int c, int d) throws Exception {
        return InetAddress.getByAddress(ipv4(a, b, c, d));
    }
}
