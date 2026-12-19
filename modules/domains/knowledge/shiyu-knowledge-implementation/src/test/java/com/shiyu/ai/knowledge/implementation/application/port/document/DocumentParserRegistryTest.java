package com.shiyu.ai.knowledge.implementation.application.port.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 验证解析器注册表的统一选择语义：别名规范化匹配，未命中回退纯文本解析器。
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
    void matchesCaseInsensitivelyAndNormalizesAliases() {
        assertSame(text, registry.select("TXT").orElseThrow());
        assertSame(markdown, registry.select("md").orElseThrow());
        assertSame(markdown, registry.select("markdown").orElseThrow());
        assertSame(markdown, registry.select("Markdown").orElseThrow());
        assertSame(html, registry.select("htm").orElseThrow());
    }

    @Test
    void unknownFormatAndNullFallBackToTextParser() {
        assertSame(text, registry.select("REFERENCE").orElseThrow());
        assertSame(text, registry.select("xyz").orElseThrow());
        assertSame(text, registry.select(null).orElseThrow());
    }

    @Test
    void returnsEmptyWhenNoTextParserRegistered() {
        DocumentParserRegistry withoutText = new DocumentParserRegistry(List.of(markdown));
        assertTrue(withoutText.select("REFERENCE").isEmpty());
        assertTrue(withoutText.select(null).isEmpty());
        assertTrue(new DocumentParserRegistry(null).select("txt").isEmpty());
    }

    @Test
    void firstRegisteredParserWinsForDuplicateFormat() {
        DocumentParser duplicate = parser("txt");
        DocumentParserRegistry duplicates = new DocumentParserRegistry(List.of(text, duplicate));
        assertEquals(text, duplicates.select("txt").orElseThrow());
    }
}
