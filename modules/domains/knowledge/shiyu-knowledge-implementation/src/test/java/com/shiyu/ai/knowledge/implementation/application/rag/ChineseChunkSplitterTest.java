package com.shiyu.ai.knowledge.implementation.application.rag;

import com.shiyu.ai.knowledge.implementation.application.port.rag.ChunkSplitter;

import com.shiyu.ai.knowledge.implementation.infrastructure.rag.ChineseChunkSplitter;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;

/**
 * 验证 Chinese Chunk Splitter 相关功能、边界条件、异常路径和协作行为。
 */
class ChineseChunkSplitterTest {
    private final ChineseChunkSplitter splitter = new ChineseChunkSplitter();

    @Test
    void handlesEmptyInputAndHeadingSections() {
        assertTrue(splitter.split(null).isEmpty());
        assertTrue(splitter.split(" ").isEmpty());
        List<ChunkSplitter.Chunk> chunks = splitter.split("# 第一章\n内容一\n\n## 第二节\n内容二");
        assertEquals(1, chunks.size());
        assertTrue(chunks.getFirst().content().contains("第一章"));
        assertEquals(0, chunks.getFirst().index());
        assertTrue(chunks.getFirst().content().contains("第二节"));
    }

    @Test
    void fallsBackToParagraphsAndKeepsLongContentBounded() {
        List<ChunkSplitter.Chunk> paragraphs = splitter.split("第一段内容\n\n第二段内容");
        assertEquals(1, paragraphs.size());
        assertTrue(paragraphs.getFirst().content().contains("第二段内容"));

        String longText = ("这是用于检索的长段落。 ".repeat(500)) + "\n\n" + ("后续段落。 ".repeat(500));
        List<ChunkSplitter.Chunk> chunks = splitter.split(longText);
        assertTrue(chunks.size() > 1);
        assertEquals(0, chunks.getFirst().index());
        assertEquals(chunks.size() - 1, chunks.getLast().index());
        assertTrue(chunks.stream().allMatch(chunk -> !chunk.content().isBlank()));
        // 每个分块都不超过上限口径：片本身 ≤800，合并时可带一段 ≤50 token 的重叠尾，故上限为 850。
        assertTrue(
                chunks.stream()
                        .allMatch(chunk -> splitter.estimateTokens(chunk.content()) <= 850));
    }

    @Test
    void splitsSingleOversizedParagraphIntoBoundedChunks() {
        // 单个超大段落：无空行、无标题，旧实现会原样产出一个数千 token 的分块。
        String paragraph = "这是用于检索的长段落。".repeat(300);
        List<ChunkSplitter.Chunk> chunks = splitter.split(paragraph);
        assertTrue(chunks.size() > 1);
        assertTrue(
                chunks.stream()
                        .allMatch(chunk -> splitter.estimateTokens(chunk.content()) <= 850));
        assertEquals(0, chunks.getFirst().index());
        assertEquals(chunks.size() - 1, chunks.getLast().index());
        assertTrue(chunks.stream().allMatch(chunk -> !chunk.content().isBlank()));
        // 内容不丢失：首尾分块仍覆盖原文的首尾。
        assertTrue(chunks.getFirst().content().startsWith("这是用于检索的长段落。"));
        assertTrue(chunks.getLast().content().endsWith("长段落。"));
    }

    @Test
    void estimateTokensIsExposedOnThePort() {
        ChunkSplitter port = new ChineseChunkSplitter();
        assertEquals(0, port.estimateTokens(null));
        assertEquals(0, port.estimateTokens(""));
        assertEquals(3, port.estimateTokens("中 a  b"));
    }

    @Test
    void handlesHeadingBoundariesAndMixedTokenEstimation() {
        List<ChunkSplitter.Chunk> headings = splitter.split("前言\n1. 第一节\n正文\n\n第二章\n更多正文");
        assertFalse(headings.isEmpty());
        assertTrue(headings.stream().anyMatch(chunk -> chunk.content().contains("1. 第一节")));
        assertTrue(headings.stream().anyMatch(chunk -> chunk.content().contains("第二章")));

        String ascii = ("alpha beta gamma ".repeat(450)) + "\n\n" + ("中文段落。 ".repeat(450));
        List<ChunkSplitter.Chunk> chunks = splitter.split(ascii);
        assertTrue(chunks.size() > 1);
        assertTrue(chunks.stream().anyMatch(chunk -> chunk.startPos() > 0));
    }

    @Test
    void exercisesOverlapAndTokenUtilityBoundaries() throws Exception {
        Method estimate =
                ChineseChunkSplitter.class.getDeclaredMethod("estimateTokens", String.class);
        estimate.setAccessible(true);
        assertEquals(0, estimate.invoke(splitter, new Object[] {null}));
        assertEquals(0, estimate.invoke(splitter, ""));
        assertEquals(3, estimate.invoke(splitter, "中 a  b"));

        Method overlapChars =
                ChineseChunkSplitter.class.getDeclaredMethod("getOverlapChars", String.class);
        overlapChars.setAccessible(true);
        assertEquals(0, overlapChars.invoke(splitter, ""));
        assertTrue((Integer) overlapChars.invoke(splitter, "这是一个足够长的中文段落") > 0);

        Method overlapText =
                ChineseChunkSplitter.class.getDeclaredMethod(
                        "getOverlapText", List.class, int.class, int.class);
        overlapText.setAccessible(true);
        assertEquals("", overlapText.invoke(splitter, List.of("one", "two"), 99, 7));
        // 只取 [startPos, endPos) 的切片：首片只剩尾部 "ne"。
        assertEquals("ne\ntwo\n", overlapText.invoke(splitter, List.of("one", "two"), 1, 7));
        // endPos 之外的后续片不进重叠区：旧实现会把 "two" 也整片塞回来造成重复。
        assertEquals("one\n", overlapText.invoke(splitter, List.of("one", "two"), 0, 3));
    }
}
