package com.shiyu.ai.knowledge.implementation.infrastructure.retrieval.service;


import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.SpaceRole;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.SpaceView;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.service.KnowledgeIndexService.HybridHit;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.api.KnowledgeRetrievalService;
import com.shiyu.ai.knowledge.contract.model.KnowledgeCitation;
import com.shiyu.ai.knowledge.contract.model.KnowledgeRetrievalHit;
import com.shiyu.ai.knowledge.contract.model.KnowledgeRetrievalRequest;
import com.shiyu.ai.knowledge.contract.model.KnowledgeRetrievalResult;
import com.shiyu.ai.knowledge.contract.model.KnowledgeSourceType;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeChunkBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeChunkRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRepository;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.service.KnowledgeIndexService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 嵌入式知识检索服务：在操作者可访问的空间内按来源类型召回——文档走索引混合检索
 * （全文+向量 RRF 融合、可重排）后回表补版本、页码与章节，知识点走名称/描述关键词
 * 匹配并按查询词覆盖度打分（名称权重 0.7、描述 0.3）；两路结果按空间与块/知识点标识
 * 去重，以重排分、RRF 分、向量/BM25 分的优先序排序截断，并生成带 {@code [cN]} 编号的
 * 引用清单与拼接上下文。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmbeddedKnowledgeRetrievalService implements KnowledgeRetrievalService {

    /**
     * 空间服务：解析操作者可访问空间并校验指定空间的查看权限。
     */
    private final KnowledgeSpaceService spaceService;
    /**
     * 索引服务：文档来源的混合检索召回。
     */
    private final KnowledgeIndexService indexService;
    /**
     * 知识点仓储：知识点来源的关键词匹配召回。
     */
    private final KnowledgeRepository knowledgeRepository;
    /**
     * 知识块仓储：为文档命中回表补版本、页码、章节与所属知识点。
     */
    private final KnowledgeChunkRepository chunkRepository;
    /**
     * 文档仓储：为文档命中补标题，缺失时以 {@code 文档 <标识>} 兜底。
     */
    private final KnowledgeDocumentRepository documentRepository;

    /**
     * 执行一次跨空间检索：缺安全上下文或查询为空时返回失败结果；未指定空间时检索全部
     * 可访问空间，指定空间逐个校验查看权限（无权抛业务异常）；按来源类型分别召回文档与
     * 知识点，去重排序后截断到 topK（钳制在 1–100），并生成引用与拼接上下文。
     *
     * @param request 检索请求：安全上下文、空间范围、来源类型、查询文本、候选数、topK、阈值与重排开关
     * @return 成功标志、命中列表、引用清单与拼接上下文；无可访问空间时成功但结果为空
     */
    @Override
    public KnowledgeRetrievalResult retrieve(KnowledgeRetrievalRequest request) {
        if (request == null || request.accessContext() == null) {
            return KnowledgeRetrievalResult.failure("知识检索缺少安全上下文");
        }
        if (request.query() == null || request.query().isBlank()) {
            return KnowledgeRetrievalResult.failure("检索问题不能为空");
        }

        List<KnowledgeSpaceService.SpaceView> spaces = resolveSpaces(request);
        if (spaces.isEmpty()) {
            return new KnowledgeRetrievalResult(true, List.of(), List.of(), "", null);
        }

        List<KnowledgeRetrievalHit> hits = new ArrayList<>();
        for (KnowledgeSpaceService.SpaceView space : spaces) {
            if (request.sourceTypes().contains(KnowledgeSourceType.DOCUMENT)) {
                hits.addAll(searchDocuments(request, space));
            }
            if (request.sourceTypes().contains(KnowledgeSourceType.KNOWLEDGE_ENTRY)) {
                hits.addAll(searchKnowledgeEntries(request, space));
            }
        }

        Map<String, KnowledgeRetrievalHit> unique = new LinkedHashMap<>();
        hits.stream()
                .sorted(Comparator.comparingDouble(this::rankScore).reversed())
                .forEach(
                        hit ->
                                unique.putIfAbsent(
                                        hit.spaceId()
                                                + ":"
                                                + (hit.chunkId() != null
                                                        ? "c" + hit.chunkId()
                                                        : "k" + hit.knowledgeId()),
                                        hit));
        List<KnowledgeRetrievalHit> selected =
                unique.values().stream().limit(Math.max(1, Math.min(100, request.topK()))).toList();

        List<KnowledgeCitation> citations = new ArrayList<>();
        StringBuilder context = new StringBuilder();
        for (int i = 0; i < selected.size(); i++) {
            KnowledgeRetrievalHit hit = selected.get(i);
            String citationId = "c" + (i + 1);
            citations.add(
                    new KnowledgeCitation(
                            citationId,
                            hit.spaceId(),
                            hit.knowledgeId(),
                            hit.documentId(),
                            hit.documentVersionId(),
                            hit.chunkId(),
                            hit.title(),
                            hit.pageNumber(),
                            hit.sectionPath(),
                            excerpt(hit.content())));
            context.append("[")
                    .append(citationId)
                    .append("] ")
                    .append(hit.title() == null ? "" : hit.title())
                    .append("\n")
                    .append(hit.content() == null ? "" : hit.content())
                    .append("\n\n");
        }
        return new KnowledgeRetrievalResult(true, selected, citations, context.toString(), null);
    }

    private List<KnowledgeSpaceService.SpaceView> resolveSpaces(KnowledgeRetrievalRequest request) {
        ActorContext context = request.accessContext();
        if (request.spaceIds() == null || request.spaceIds().isEmpty()) {
            return spaceService.accessibleSpaces(context);
        }
        Map<Long, KnowledgeSpaceService.SpaceView> accessible =
                spaceService.accessibleSpaces(context).stream()
                        .collect(
                                java.util.stream.Collectors.toMap(
                                        KnowledgeSpaceService.SpaceView::id, value -> value));
        return request.spaceIds().stream()
                .distinct()
                .map(
                        id -> {
                            spaceService.requireAccess(
                                    id, KnowledgeSpaceService.SpaceRole.VIEWER, context);
                            KnowledgeSpaceService.SpaceView space = accessible.get(id);
                            if (space == null) {
                                throw new ServiceException("无权访问知识空间: " + id);
                            }
                            return space;
                        })
                .toList();
    }

    private List<KnowledgeRetrievalHit> searchDocuments(
            KnowledgeRetrievalRequest request, KnowledgeSpaceService.SpaceView space) {
        List<KnowledgeIndexService.HybridHit> indexHits =
                indexService.hybridSearch(
                        request.accessContext(),
                        space.id(),
                        request.query(),
                        request.retrievalMode(),
                        Math.max(request.candidateTopK(), request.topK()),
                        request.scoreThreshold(),
                        Boolean.TRUE.equals(request.enableRerank()));
        return indexHits.stream()
                .map(
                        hit -> {
                            KnowledgeChunkBO chunk =
                                    chunkRepository.getById(
                                            request.accessContext().tenantId(), hit.chunkId());
                            return new KnowledgeRetrievalHit(
                                    space.id(),
                                    knowledgeId(chunk),
                                    hit.documentId(),
                                    chunk == null ? null : chunk.getVersionId(),
                                    hit.chunkId(),
                                    documentTitle(
                                            request.accessContext().tenantId(), hit.documentId()),
                                    hit.content(),
                                    hit.highlight(),
                                    chunk == null ? null : chunk.getPageNumber(),
                                    chunk == null ? null : chunk.getSectionPath(),
                                    hit.bm25Score(),
                                    hit.vectorScore(),
                                    hit.rrfScore(),
                                    hit.rerankScore());
                        })
                .toList();
    }

    private List<KnowledgeRetrievalHit> searchKnowledgeEntries(
            KnowledgeRetrievalRequest request, KnowledgeSpaceService.SpaceView space) {
        int limit = Math.max(request.candidateTopK(), request.topK());
        List<KnowledgeBO> entries =
                knowledgeRepository.searchBySpaceAndKeyword(
                        request.accessContext().tenantId(), space.id(), request.query(), limit);
        return entries.stream()
                .map(
                        k ->
                                new KnowledgeRetrievalHit(
                                        space.id(),
                                        k.getId(),
                                        null,
                                        null,
                                        null,
                                        k.getName(),
                                        k.getDescription() == null
                                                ? k.getName()
                                                : k.getDescription(),
                                        null,
                                        null,
                                        null,
                                        entryScore(k, request.query()),
                                        0D,
                                        0D,
                                        0D))
                .sorted(Comparator.comparingDouble(KnowledgeRetrievalHit::bm25Score).reversed())
                .toList();
    }

    /**
     * 知识点命中分数：按查询词在名称 / 描述中的覆盖度计算，不再写死 1.0。
     * 名称权重 0.7，描述权重 0.3；只有名称与描述都完整命中查询词时才得 1.0，
     * 弱匹配不再系统性压过真实文档命中。
     */
    private double entryScore(KnowledgeBO entry, String query) {
        List<String> terms = queryTerms(query);
        if (terms.isEmpty()) return 0D;
        double score =
                0.7D * termCoverage(entry.getName(), terms)
                        + 0.3D * termCoverage(entry.getDescription(), terms);
        return Math.min(1D, score);
    }

    private List<String> queryTerms(String query) {
        if (query == null) return List.of();
        return java.util.Arrays.stream(query.toLowerCase().split("\\s+"))
                .filter(term -> !term.isBlank())
                .toList();
    }

    /** 查询词命中给定文本的比例（大小写不敏感，子串匹配）。 */
    private double termCoverage(String value, List<String> terms) {
        if (value == null || terms.isEmpty()) return 0D;
        String lower = value.toLowerCase();
        long matched = terms.stream().filter(lower::contains).count();
        return (double) matched / terms.size();
    }

    private Long knowledgeId(KnowledgeChunkBO chunk) {
        if (chunk == null || chunk.getMetadata() == null) return null;
        String value =
                chunk.getMetadata()
                        .replaceAll(".*\\\"knowledgeId\\\"\\s*:\\s*\\\"?([0-9]+).*", "$1");
        try {
            return value.equals(chunk.getMetadata()) ? null : Long.valueOf(value);
        } catch (NumberFormatException invalidKnowledgeId) {
            // 正则已限定为数字串，此处只剩溢出等脏数据；留痕便于定位坏 metadata。
            log.warn(
                    "切片 metadata 中 knowledgeId 无法解析: chunkId={}, documentId={},"
                            + " spaceId={}, value={}",
                    chunk.getId(),
                    chunk.getDocumentId(),
                    chunk.getSpaceId(),
                    value);
            return null;
        }
    }

    private String documentTitle(com.shiyu.ai.kernel.context.TenantId tenantId, Long documentId) {
        if (documentId == null) return "";
        var document = documentRepository.selectById(tenantId, documentId);
        return document == null || document.getTitle() == null
                ? "文档 " + documentId
                : document.getTitle();
    }

    private double rankScore(KnowledgeRetrievalHit hit) {
        if (hit.rerankScore() > 0D) return hit.rerankScore();
        if (hit.rrfScore() > 0D) return hit.rrfScore();
        return Math.max(hit.vectorScore(), hit.bm25Score());
    }

    private String excerpt(String content) {
        if (content == null) return "";
        return content.length() <= 300 ? content : content.substring(0, 300);
    }
}
