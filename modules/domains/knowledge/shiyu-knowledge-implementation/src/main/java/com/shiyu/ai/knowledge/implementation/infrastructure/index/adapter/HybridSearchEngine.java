package com.shiyu.ai.knowledge.implementation.infrastructure.index.adapter;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.vector.api.VectorStoreException;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.contract.model.RetrievalMode;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeChunkBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceBO;
import com.shiyu.ai.knowledge.implementation.domain.port.provider.EmbeddingProvider;
import com.shiyu.ai.knowledge.implementation.domain.port.provider.RerankProvider;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeChunkRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeSpaceRepository;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.port.FullTextIndex.FullTextHit;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.port.VectorIndex.VectorHit;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.service.KnowledgeIndexService.HybridHit;

import lombok.extern.slf4j.Slf4j;

import org.apache.lucene.document.Document;
import org.apache.lucene.queryparser.classic.MultiFieldQueryParser;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.search.uhighlight.UnifiedHighlighter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 嵌入式索引的检索与融合引擎：全文、向量与混合（RRF 融合 + rerank）三路检索。
 *
 * <p>由 {@link EmbeddedIndexRegistry} 构造并持有，与重建生命周期共享同一
 * {@link EmbeddedIndexStorage}（索引句柄缓存）；本类无锁、无可变状态，线程安全
 * 由存储层句柄与仓储保证。
 */
@Slf4j
final class HybridSearchEngine {

    private final KnowledgeSpaceRepository spaceRepository;
    private final KnowledgeChunkRepository chunkRepository;
    private final EmbeddingProvider embeddingProvider;
    private final RerankProvider rerankProvider;
    private final EmbeddedIndexStorage storage;
    private final int rrfK;

    HybridSearchEngine(
            KnowledgeSpaceRepository spaceRepository,
            KnowledgeChunkRepository chunkRepository,
            EmbeddingProvider embeddingProvider,
            RerankProvider rerankProvider,
            EmbeddedIndexStorage storage,
            int rrfK) {
        this.spaceRepository = spaceRepository;
        this.chunkRepository = chunkRepository;
        this.embeddingProvider = embeddingProvider;
        this.rerankProvider = rerankProvider;
        this.storage = storage;
        this.rrfK = rrfK;
    }

    /**
     * 在指定索引版本上做 Lucene 全文检索，标题与正文字段同时参与匹配。
     *
     * <p>查询文本先转义再解析，不支持 Lucene 查询语法；命中附带正文高亮片段，
     * 高亮缺失时回退为正文原文。索引版本不可用或检索执行失败时抛
     * {@link ServiceException}，不返回部分结果。
     *
     * @param tenantId 索引所属租户标识，为 {@code null} 时抛 {@link IllegalArgumentException}
     * @param spaceId 知识空间标识
     * @param version 索引版本号，与租户、空间共同定位要打开的索引句柄
     * @param queryText 检索文本，按普通文本转义后匹配
     * @param topK 最多返回的命中条数
     * @return 按 BM25 分数降序的命中列表，含知识块标识、文档标识、分数与高亮片段
     */
    public List<FullTextHit> search(
            TenantId tenantId, Long spaceId, Long version, String queryText, int topK) {
        EmbeddedIndexStorage.IndexHandle handle =
                storage.handle(new EmbeddedIndexRegistry.IndexKey(requireTenant(tenantId), spaceId, version));
        try {
            Query query =
                    new MultiFieldQueryParser(new String[] {"title", "content"}, handle.analyzer())
                            .parse(MultiFieldQueryParser.escape(queryText));
            TopDocs topDocs = handle.searcher().search(query, topK);
            UnifiedHighlighter highlighter =
                    new UnifiedHighlighter(handle.searcher(), handle.analyzer());
            String[] highlights = highlighter.highlight("content", query, topDocs, 1);
            List<FullTextHit> hits = new ArrayList<>();
            for (int i = 0; i < topDocs.scoreDocs.length; i++) {
                var scoreDoc = topDocs.scoreDocs[i];
                Document document = handle.searcher().storedFields().document(scoreDoc.doc);
                hits.add(
                        new FullTextHit(
                                Long.parseLong(document.get("chunkId")),
                                Long.parseLong(document.get("documentId")),
                                scoreDoc.score,
                                i < highlights.length ? highlights[i] : document.get("content")));
            }
            return hits;
        } catch (Exception exception) {
            log.error(
                    "全文检索失败: tenantId={}, spaceId={}, version={}",
                    tenantId.value(),
                    spaceId,
                    version,
                    exception);
            throw new ServiceException("全文检索失败，请稍后重试", exception);
        }
    }

    /**
     * 在指定索引版本上做向量近邻检索，返回与查询向量最接近的知识块。
     *
     * <p>分数取向量存储记录的 {@code _score} 元数据，缺失时按 0 处理；
     * 索引版本不可用时抛 {@link ServiceException}。
     *
     * @param tenantId 索引所属租户标识，为 {@code null} 时抛 {@link IllegalArgumentException}
     * @param spaceId 知识空间标识
     * @param version 索引版本号，与租户、空间共同定位要打开的索引句柄
     * @param queryVector 查询文本的嵌入向量，维度须与建索引时一致
     * @param topK 最多返回的近邻条数
     * @return 按相似度降序的命中列表，含知识块标识与相似度分数
     */
    public List<VectorHit> search(
            TenantId tenantId, Long spaceId, Long version, float[] queryVector, int topK) {
        return storage
                .handle(new EmbeddedIndexRegistry.IndexKey(requireTenant(tenantId), spaceId, version))
                .vectorStore()
                .search(queryVector, topK)
                .stream()
                .map(
                        record ->
                                new VectorHit(
                                        Long.parseLong(record.id()),
                                        ((Number) record.metadata().getOrDefault("_score", 0D))
                                                .doubleValue()))
                .toList();
    }

    /**
     * 在知识空间当前激活的嵌入式索引上按指定模式检索知识块。
     *
     * @param tenantId 索引所属租户标识，为 {@code null} 时抛 {@link IllegalArgumentException}
     * @param spaceId 知识空间标识
     * @param query 检索文本
     * @param mode 检索模式：{@code KEYWORD} 全文、{@code VECTOR} 向量、{@code HYBRID} 两路 RRF 融合；
     *     为 {@code null} 时按 {@code HYBRID} 处理，向量未启用时降级为全文检索
     * @param topK 期望返回条数，实际截断到 1 至 100 之间
     * @param threshold 最低相关性分数，负数按 0 处理
     * @param rerank 是否对 {@code HYBRID} 融合候选做重排
     * @return 按相关性排序的命中列表；空间不存在、尚无激活索引或索引文件缺失时降级返回空/单路结果
     */
    public List<HybridHit> hybridSearch(
            TenantId tenantId,
            Long spaceId,
            String query,
            RetrievalMode mode,
            int topK,
            double threshold,
            boolean rerank) {
        requireTenant(tenantId);
        return hybridSearchInternal(null, tenantId, spaceId, query, mode, topK, threshold, rerank);
    }

    /**
     * 以操作者所属租户的身份在知识空间当前激活的嵌入式索引上检索知识块。
     *
     * @param actor 操作者上下文，提供租户与向量化身份；为 {@code null} 时抛
     *     {@link IllegalArgumentException}
     * @param spaceId 知识空间标识
     * @param query 检索文本
     * @param mode 检索模式：{@code KEYWORD} 全文、{@code VECTOR} 向量、{@code HYBRID} 两路 RRF 融合；
     *     为 {@code null} 时按 {@code HYBRID} 处理，向量未启用时降级为全文检索
     * @param topK 期望返回条数，实际截断到 1 至 100 之间
     * @param threshold 最低相关性分数，负数按 0 处理
     * @param rerank 是否对 {@code HYBRID} 融合候选做重排
     * @return 按相关性排序的命中列表；空间不存在、尚无激活索引或索引文件缺失时降级返回空/单路结果
     */
    public List<HybridHit> hybridSearch(
            ActorContext actor,
            Long spaceId,
            String query,
            RetrievalMode mode,
            int topK,
            double threshold,
            boolean rerank) {
        if (actor == null) throw new IllegalArgumentException("actor is required");
        return hybridSearchInternal(
                actor, actor.tenantId(), spaceId, query, mode, topK, threshold, rerank);
    }

    private List<HybridHit> hybridSearchInternal(
            ActorContext actor,
            TenantId tenantId,
            Long spaceId,
            String query,
            RetrievalMode mode,
            int topK,
            double threshold,
            boolean rerank) {
        requireTenant(tenantId);
        KnowledgeSpaceBO space = spaceRepository.findSpaceByTenant(tenantId, spaceId);
        if (space == null
                || space.getActiveIndexVersion() == null
                || space.getActiveIndexVersion() <= 0) return List.of();
        RetrievalMode normalizedMode = mode == null ? RetrievalMode.HYBRID : mode;
        int requestedTopK = Math.max(1, Math.min(100, topK));
        double minScore = Math.max(0D, threshold);
        int candidates = Math.max(20, requestedTopK);
        List<FullTextHit> textHits = List.of();
        if (normalizedMode != RetrievalMode.VECTOR) {
            try {
                textHits =
                        search(
                                tenantId,
                                spaceId,
                                space.getActiveIndexVersion(),
                                query,
                                candidates);
            } catch (ServiceException exception) {
                if (!isIndexMissing(exception)) throw exception;
                // 索引文件随部署重建丢失时降级：KEYWORD 返回空，HYBRID 只走向量路，
                // 不让整条 Agent 链因知识检索失败；恢复需重建该空间索引。
                log.warn(
                        "全文索引缺失，检索降级: tenantId={}, spaceId={}, version={}, mode={}，请重建索引",
                        tenantId.value(),
                        spaceId,
                        space.getActiveIndexVersion(),
                        normalizedMode,
                        exception);
            }
        }
        if (normalizedMode == RetrievalMode.KEYWORD)
            return keywordHits(tenantId, textHits, requestedTopK, minScore);
        List<VectorHit> vectorHits;
        try {
            float[] queryVector =
                    actor == null
                            ? embeddingProvider.embed(tenantId, query)
                            : embeddingProvider.embed(actor, query);
            vectorHits =
                    search(
                            tenantId,
                            spaceId,
                            space.getActiveIndexVersion(),
                            queryVector,
                            candidates);
        } catch (ServiceException exception) {
            if (!isIndexMissing(exception)) throw exception;
            log.warn(
                    "向量索引缺失，检索降级: tenantId={}, spaceId={}, version={}, mode={}，请重建索引",
                    tenantId.value(),
                    spaceId,
                    space.getActiveIndexVersion(),
                    normalizedMode,
                    exception);
            if (normalizedMode == RetrievalMode.VECTOR) return List.of();
            return keywordHits(tenantId, textHits, requestedTopK, minScore);
        } catch (IllegalStateException | VectorStoreException exception) {
            if (normalizedMode == RetrievalMode.HYBRID) {
                log.warn(
                        "向量检索不可用，HYBRID 降级为全文检索: tenantId={}, spaceId={}, mode={}",
                        tenantId.value(),
                        spaceId,
                        normalizedMode,
                        exception);
                return keywordHits(tenantId, textHits, requestedTopK, minScore);
            }
            throw new ServiceException(
                    "向量检索未启用，请配置 Embedding 模型或使用 KEYWORD/HYBRID 模式", exception);
        }
        if (normalizedMode == RetrievalMode.VECTOR) {
            return vectorHits.stream()
                    .filter(hit -> minScore <= 0D || hit.score() >= minScore)
                    .limit(requestedTopK)
                    .map(hit -> vectorHit(tenantId, hit, null))
                    .toList();
        }
        Map<Long, MutableHit> merged = new LinkedHashMap<>();
        for (int i = 0; i < textHits.size(); i++) {
            FullTextHit hit = textHits.get(i);
            MutableHit item = merged.computeIfAbsent(hit.chunkId(), MutableHit::new);
            item.documentId = hit.documentId();
            item.highlight = hit.highlight();
            item.bm25 = hit.score();
            item.rrf += 1D / (rrfK + i + 1);
        }
        for (int i = 0; i < vectorHits.size(); i++) {
            VectorHit hit = vectorHits.get(i);
            MutableHit item = merged.computeIfAbsent(hit.chunkId(), MutableHit::new);
            item.vector = hit.score();
            item.rrf += 1D / (rrfK + i + 1);
        }
        List<Long> candidateIds = merged.keySet().stream().toList();
        Map<Long, KnowledgeChunkBO> chunks =
                chunkRepository.findByIds(tenantId, spaceId, candidateIds).stream()
                        .collect(Collectors.toMap(KnowledgeChunkBO::getId, Function.identity()));
        List<MutableHit> ranked = new ArrayList<>(merged.values());
        ranked.sort(Comparator.comparingDouble((MutableHit item) -> item.rrf).reversed());
        if (rerank && !ranked.isEmpty()) {
            List<MutableHit> rrfRanked = ranked;
            List<String> contents =
                    ranked.stream()
                            .map(
                                    item -> {
                                        KnowledgeChunkBO chunk = chunks.get(item.chunkId);
                                        return chunk == null ? "" : chunk.getContent();
                                    })
                            .toList();
            List<Integer> order =
                    rerankProvider.rerank(
                            tenantId, query, contents, Math.min(topK, ranked.size()));
            Map<Integer, Integer> rerankPositions = new HashMap<>();
            for (int i = 0; i < order.size(); i++) {
                Integer candidateIndex = order.get(i);
                if (candidateIndex != null
                        && candidateIndex >= 0
                        && candidateIndex < ranked.size()) {
                    rerankPositions.putIfAbsent(candidateIndex, i);
                    ranked.get(candidateIndex).rerank = 1D - (double) i / Math.max(1, order.size());
                }
            }
            ranked =
                    java.util.stream.IntStream.range(0, ranked.size())
                            .boxed()
                            .sorted(
                                    Comparator.comparingInt(
                                                    (Integer index) ->
                                                            rerankPositions.getOrDefault(
                                                                    index, Integer.MAX_VALUE))
                                            .thenComparing(
                                                    (Integer index) -> rrfRanked.get(index).rrf,
                                                    Comparator.reverseOrder()))
                            .map(rrfRanked::get)
                            .toList();
        }
        return ranked.stream()
                .filter(item -> minScore <= 0D || item.vector >= minScore)
                .limit(requestedTopK)
                .map(
                        item -> {
                            KnowledgeChunkBO chunk = chunks.get(item.chunkId);
                            return new HybridHit(
                                    item.chunkId,
                                    item.documentId != null
                                            ? item.documentId
                                            : chunk == null ? null : chunk.getDocumentId(),
                                    chunk == null ? "" : chunk.getContent(),
                                    item.highlight,
                                    item.bm25,
                                    item.vector,
                                    item.rrf,
                                    item.rerank);
                        })
                .toList();
    }

    /** 判断异常链是否为索引文件/清单缺失（部署重建丢文件），区别于真实检索故障。 */
    static boolean isIndexMissing(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof org.apache.lucene.index.IndexNotFoundException
                    || cause instanceof java.nio.file.NoSuchFileException) return true;
            String message = cause.getMessage();
            if (message != null
                    && (message.contains("no segments")
                            || message.contains("manifest is missing"))) return true;
        }
        return false;
    }

    private long requireTenant(TenantId tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId is required");
        return tenantId.value();
    }

    private List<HybridHit> keywordHits(
            TenantId tenantId, List<FullTextHit> textHits, int topK, double threshold) {
        return textHits.stream()
                .filter(hit -> threshold <= 0D || hit.score() >= threshold)
                .limit(topK)
                .map(
                        hit -> {
                            KnowledgeChunkBO chunk =
                                    chunkRepository.getById(tenantId, hit.chunkId());
                            return new HybridHit(
                                    hit.chunkId(),
                                    hit.documentId(),
                                    chunk == null ? "" : chunk.getContent(),
                                    hit.highlight(),
                                    hit.score(),
                                    0D,
                                    hit.score(),
                                    0D);
                        })
                .toList();
    }

    private HybridHit vectorHit(
            TenantId tenantId, VectorHit hit, Map<Long, KnowledgeChunkBO> chunks) {
        KnowledgeChunkBO chunk =
                chunks == null
                        ? chunkRepository.getById(tenantId, hit.chunkId())
                        : chunks.get(hit.chunkId());
        return new HybridHit(
                hit.chunkId(),
                chunk == null ? null : chunk.getDocumentId(),
                chunk == null ? "" : chunk.getContent(),
                null,
                0D,
                hit.score(),
                hit.score(),
                0D);
    }

    /**
     * 混合检索 RRF 融合过程中的可变命中累积结构，以知识块为单位合并两路结果。
     *
     * <p>全文命中写入文档标识、高亮片段与 BM25 分数，向量命中写入相似度分数；
     * 两路各按名次向 {@code rrf} 累加 {@code 1 / (rrfK + 名次 + 1)}，融合排序以
     * {@code rrf} 为准。只出现在一路中的知识块另一路分数保持 0；{@code rerank}
     * 为重排后的归一化位置分，未重排时为 0。
     */
    private static final class MutableHit {
        private final Long chunkId;
        /**
         * 命中切片所属文档标识，全文命中时写入。
         */
        private Long documentId;
        /**
         * 全文检索的高亮片段，无全文命中时为空。
         */
        private String highlight;
        /**
         * 全文检索 BM25 分数，无全文命中时为 0。
         */
        private double bm25;
        /**
         * 向量相似度分数，无向量命中时为 0。
         */
        private double vector;
        /**
         * RRF 融合分，两路按名次累加，融合排序以此为准。
         */
        private double rrf;
        /**
         * 重排后的归一化位置分，未重排时为 0。
         */
        private double rerank;

        private MutableHit(Long chunkId) {
            this.chunkId = chunkId;
        }
    }
}
