package com.shiyu.ai.knowledge.implementation.application.rag;

import com.shiyu.ai.knowledge.implementation.application.port.document.DocumentParserRegistry;
import com.shiyu.ai.knowledge.implementation.infrastructure.document.MarkdownDocumentParser;
import com.shiyu.ai.knowledge.implementation.infrastructure.document.TextDocumentParser;
import com.shiyu.ai.knowledge.implementation.application.service.rag.DocumentIngestionService;
import com.shiyu.ai.knowledge.implementation.application.port.rag.ChunkSplitter;
import com.shiyu.ai.knowledge.implementation.infrastructure.rag.ChineseChunkSplitter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeChunkRepository;
import com.shiyu.ai.model.contract.api.EmbeddingService;

import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 验证文档摄取必须有显式操作者、解析器别名归一与未知格式回退文本，并确认嵌入使用注入的分块器与所有者。
 */
class DocumentIngestionServiceTest {

    @Test
    void rejectsIngestionWithoutAnExplicitActor() {
        DocumentIngestionService service =
                new DocumentIngestionService(
                        mock(EmbeddingService.class),
                        mock(KnowledgeChunkRepository.class),
                        new DocumentParserRegistry(List.of()),
                        new ChineseChunkSplitter());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.ingest((ActorContext) null, 1L, 2L, 3L, "content", List.of()));
    }

    @Test
    void findParserNormalizesAliasesAndFallsBackToTextForUnknownFormat() {
        // 同步路径与后台摄取统一语义：别名命中对应解析器，未知格式回退纯文本而非返回空。
        DocumentIngestionService service =
                new DocumentIngestionService(
                        mock(EmbeddingService.class),
                        mock(KnowledgeChunkRepository.class),
                        new DocumentParserRegistry(
                                List.of(new TextDocumentParser(), new MarkdownDocumentParser())),
                        new ChineseChunkSplitter());

        assertEquals("md", service.findParser("markdown").orElseThrow().getSupportedFormat());
        assertEquals("txt", service.findParser("xyz").orElseThrow().getSupportedFormat());
        assertEquals("txt", service.findParser(null).orElseThrow().getSupportedFormat());
    }

    @Test
    void actorIngestionPassesExplicitOwnerToEmbedding() {
        EmbeddingService embedding = mock(EmbeddingService.class);
        when(embedding.embed(any(ActorContext.class), eq("content")))
                .thenReturn(new float[] {1F, 2F});
        DocumentIngestionService service =
                new DocumentIngestionService(
                        embedding,
                        mock(KnowledgeChunkRepository.class),
                        new DocumentParserRegistry(List.of()),
                        new ChineseChunkSplitter());
        ActorContext actor = new ActorContext(new TenantId(7), new UserId(9), false);

        service.ingest(actor, 1L, 2L, 3L, "content", List.of());

        verify(embedding).embed(actor, "content");
    }

    @Test
    void ingestUsesInjectedSplitterAndItsTokenEstimate() {
        ChunkSplitter splitter = mock(ChunkSplitter.class);
        when(splitter.split("中文内容"))
                .thenReturn(List.of(new ChunkSplitter.Chunk("中文内容", 0, 0, 4)));
        when(splitter.estimateTokens("中文内容")).thenReturn(99);
        EmbeddingService embedding = mock(EmbeddingService.class);
        when(embedding.embed(any(ActorContext.class), eq("中文内容")))
                .thenReturn(new float[] {1F, 2F});
        KnowledgeChunkRepository chunks = mock(KnowledgeChunkRepository.class);
        when(chunks.replaceByDocumentVersion(any(), any(), any(), any())).thenReturn(true);
        DocumentIngestionService service =
                new DocumentIngestionService(
                        embedding, chunks, new DocumentParserRegistry(List.of()), splitter);
        ActorContext actor = new ActorContext(new TenantId(7), new UserId(9), false);

        var ingested = service.ingest(actor, 1L, 2L, 3L, "中文内容", List.of());

        // 走注入的 ChunkSplitter 端口，而不是硬编码的实现；tokenCount 与分块共用同一口径。
        verify(splitter).split("中文内容");
        verify(splitter).estimateTokens("中文内容");
        assertEquals(1, ingested.size());
        assertEquals(99, ingested.getFirst().getTokenCount());
    }
}
