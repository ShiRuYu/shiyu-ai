package com.shiyu.ai.knowledge.implementation.infrastructure.index.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.vector.api.VectorStoreProvider;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.contract.model.RetrievalMode;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeChunkBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceBO;
import com.shiyu.ai.knowledge.implementation.domain.port.provider.EmbeddingProvider;
import com.shiyu.ai.knowledge.implementation.domain.port.provider.RerankProvider;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeChunkRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeSpaceRepository;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.port.VectorIndex.VectorHit;

import org.apache.lucene.index.IndexNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

/** 索引文件随部署重建丢失时，检索应降级为空/单路结果，而不是整链失败。 */
class HybridSearchEngineMissingIndexTest {

    @TempDir Path tempDir;

    private HybridSearchEngine engine() {
        KnowledgeSpaceRepository spaces = mock(KnowledgeSpaceRepository.class);
        KnowledgeChunkRepository chunks = mock(KnowledgeChunkRepository.class);
        EmbeddingProvider embedding = mock(EmbeddingProvider.class);
        KnowledgeSpaceBO space = new KnowledgeSpaceBO();
        space.setId(1L);
        space.setTenantId(1L);
        space.setActiveIndexVersion(1L);
        when(spaces.findSpaceByTenant(new TenantId(1L), 1L)).thenReturn(space);
        when(embedding.embed(new TenantId(1L), "q")).thenReturn(new float[] {1F});
        KnowledgeChunkBO chunk = new KnowledgeChunkBO();
        chunk.setId(1L);
        chunk.setDocumentId(11L);
        chunk.setContent("text");
        when(chunks.getById(new TenantId(1L), 1L)).thenReturn(chunk);
        when(chunks.findByIds(eq(new TenantId(1L)), eq(1L), any())).thenReturn(List.of(chunk));
        VectorStoreProvider provider = mock(VectorStoreProvider.class);
        when(provider.type()).thenReturn("jvector");
        EmbeddedIndexStorage storage =
                new EmbeddedIndexStorage(provider, tempDir.toString(), 5, 1);
        return org.mockito.Mockito.spy(
                new HybridSearchEngine(
                        spaces, chunks, embedding, mock(RerankProvider.class), storage, 60));
    }

    private static ServiceException missing() {
        return new ServiceException(
                "索引版本不可用: tenantId=1, spaceId=1, version=1",
                new IllegalStateException(
                        new IndexNotFoundException("no segments* file found")));
    }

    @Test
    void hybridDegradesToVectorOnlyWhenLuceneIndexMissing() {
        HybridSearchEngine engine = engine();
        doThrow(missing())
                .when(engine)
                .search(eq(new TenantId(1L)), eq(1L), eq(1L), anyString(), anyInt());
        doReturn(List.of(new VectorHit(1L, 0.9D)))
                .when(engine)
                .search(eq(new TenantId(1L)), eq(1L), eq(1L), any(float[].class), anyInt());
        var hits = engine.hybridSearch(new TenantId(1L), 1L, "q", RetrievalMode.HYBRID, 5, 0D, false);
        assertEquals(1, hits.size());
        assertEquals(1L, hits.get(0).chunkId());
    }

    @Test
    void keywordAndVectorReturnEmptyWhenIndexMissing() {
        HybridSearchEngine engine = engine();
        doThrow(missing())
                .when(engine)
                .search(eq(new TenantId(1L)), eq(1L), eq(1L), anyString(), anyInt());
        doThrow(missing())
                .when(engine)
                .search(eq(new TenantId(1L)), eq(1L), eq(1L), any(float[].class), anyInt());
        assertTrue(
                engine.hybridSearch(new TenantId(1L), 1L, "q", RetrievalMode.KEYWORD, 5, 0D, false)
                        .isEmpty());
        assertTrue(
                engine.hybridSearch(new TenantId(1L), 1L, "q", RetrievalMode.VECTOR, 5, 0D, false)
                        .isEmpty());
        assertTrue(
                engine.hybridSearch(new TenantId(1L), 1L, "q", RetrievalMode.HYBRID, 5, 0D, false)
                        .isEmpty());
    }

    @Test
    void storageOpensEmptyHandleWhenIndexFilesMissing() {
        VectorStoreProvider provider = mock(VectorStoreProvider.class);
        when(provider.type()).thenReturn("jvector");
        EmbeddedIndexStorage storage =
                new EmbeddedIndexStorage(provider, tempDir.toString(), 5, 1);
        var handle = storage.handle(new EmbeddedIndexRegistry.IndexKey(1L, 1L, 1L));
        assertEquals(0, handle.reader().numDocs());
        assertTrue(handle.vectorStore().search(new float[] {1F}, 5).isEmpty());
        storage.closeAll();
    }
}
