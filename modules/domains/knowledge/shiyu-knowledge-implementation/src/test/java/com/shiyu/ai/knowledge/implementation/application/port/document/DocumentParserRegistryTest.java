package com.shiyu.ai.knowledge.implementation.application.port.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.knowledge.implementation.application.port.document.DocumentParserRegistry.FallbackPolicy;

import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 验证解析器注册表两种兜底策略与历史两条摄入路径的语义一致。
 */
class DocumentParserRegistryTest {

    private static DocumentParser parser(String format) {
        return new DocumentParser() {
            @Override
            public String getSupportedFormat() {
                return format;
            }

            @Override
            public ParseResult parse(String content) {
                return new ParseResult(format, content, "");
            }
        };
    }

    private final DocumentParser text = parser("txt");
    private final DocumentParser markdown = parser("md");
    private final DocumentParser html = parser("html");
    private final DocumentParserRegistry registry =
            new DocumentParserRegistry(List.of(text, markdown, html));

    @Test
    void exactPolicyMatchesCaseInsensitivelyWithoutFallback() {
        assertSame(text, registry.select("TXT", FallbackPolicy.NONE).orElseThrow());
        assertSame(markdown, registry.select("md", FallbackPolicy.NONE).orElseThrow());
        assertTrue(registry.select("markdown", FallbackPolicy.NONE).isEmpty());
        assertTrue(registry.select("htm", FallbackPolicy.NONE).isEmpty());
        assertTrue(registry.select("REFERENCE", FallbackPolicy.NONE).isEmpty());
        assertTrue(registry.select(null, FallbackPolicy.NONE).isEmpty());
    }

    @Test
    void fallbackPolicyNormalizesAliasesAndFallsBackToText() {
        assertSame(markdown, registry.select("markdown", FallbackPolicy.NORMALIZE_AND_TEXT).orElseThrow());
        assertSame(markdown, registry.select("Markdown", FallbackPolicy.NORMALIZE_AND_TEXT).orElseThrow());
        assertSame(html, registry.select("htm", FallbackPolicy.NORMALIZE_AND_TEXT).orElseThrow());
        assertSame(text, registry.select("REFERENCE", FallbackPolicy.NORMALIZE_AND_TEXT).orElseThrow());
        assertSame(text, registry.select(null, FallbackPolicy.NORMALIZE_AND_TEXT).orElseThrow());
    }

    @Test
    void fallbackPolicyReturnsEmptyWhenNoTextParserRegistered() {
        DocumentParserRegistry withoutText = new DocumentParserRegistry(List.of(markdown));
        assertTrue(withoutText.select("REFERENCE", FallbackPolicy.NORMALIZE_AND_TEXT).isEmpty());
        assertTrue(withoutText.select(null, FallbackPolicy.NORMALIZE_AND_TEXT).isEmpty());
        assertTrue(new DocumentParserRegistry(null).select("txt", FallbackPolicy.NONE).isEmpty());
    }

    @Test
    void firstRegisteredParserWinsForDuplicateFormat() {
        DocumentParser duplicate = parser("txt");
        DocumentParserRegistry duplicates = new DocumentParserRegistry(List.of(text, duplicate));
        assertEquals(text, duplicates.select("txt", FallbackPolicy.NONE).orElseThrow());
    }
}
