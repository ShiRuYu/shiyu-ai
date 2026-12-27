package com.shiyu.ai.common.vector.implementation;

import com.shiyu.ai.common.vector.api.VectorStore;
import com.shiyu.ai.common.vector.model.VectorRecord;
import com.shiyu.ai.common.vector.model.VectorSearchRequest;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 纯内存向量存储：记录保存在 ConcurrentHashMap 中，检索时逐条算余弦相似度并排序（精确扫描）。
 *
 * <p>分数由余弦值映射到 0~1（{@code (1+cos)/2}）后写入结果元数据的 {@code _score}；
 * 进程重启数据即失，适合测试与小规模场景。维度大于 0 时严格校验向量长度，不大于 0 时不校验。
 */
public class InMemoryVectorStore implements VectorStore {

    /** 期望的向量维度；不大于 0 表示不校验长度。 */
    private final int dimension;
    private final Map<String, InternalRecord> store = new ConcurrentHashMap<>();

    /**
     * 创建不校验向量维度的内存存储；检索按查询向量长度逐位计算，混存不同长度向量可能越界。
     */
    public InMemoryVectorStore() {
        this(-1);
    }

    /**
     * 创建固定维度的内存存储。
     *
     * @param dimension 向量维度；不大于 0 表示不校验长度。
     */
    public InMemoryVectorStore(int dimension) {
        this.dimension = dimension;
    }

    /**
     * 返回后端类型标识。
     *
     * @return 固定为 {@code inmemory}。
     */
    @Override
    public String type() {
        return "inmemory";
    }

    /**
     * 按 id 写入或覆盖一条记录，元数据复制保存（null 视为空）。
     *
     * @param record 向量记录，不可为 null；维度已固定时向量长度须与之相等。
     */
    @Override
    public void upsert(VectorRecord record) {
        Objects.requireNonNull(record, "Vector record must not be null");
        validateVector(record.vector());
        Map<String, Object> metadata =
                record.metadata() == null ? Map.of() : Map.copyOf(record.metadata());
        store.put(record.id(), new InternalRecord(record.id(), record.vector(), metadata));
    }

    /**
     * 精确扫描全部记录，按余弦相似度降序返回前 topK 条，分数写入元数据 {@code _score}。
     *
     * @param queryVector 查询向量，维度已固定时长度须与之相等。
     * @param topK 最多返回条数；不大于 0 或库为空时返回空列表。
     * @return 按分数降序的记录列表。
     */
    @Override
    public List<VectorRecord> search(float[] queryVector, int topK) {
        if (topK <= 0 || store.isEmpty()) return List.of();
        validateVector(queryVector);
        return store.values().stream()
                .map(
                        r -> {
                            float score = cosineSimilarity(queryVector, r.vector);
                            Map<String, Object> meta = new LinkedHashMap<>(r.metadata);
                            meta.put("_score", score);
                            return new VectorRecord(r.id, r.vector, meta);
                        })
                .sorted(
                        (a, b) -> {
                            double sa =
                                    ((Number) a.metadata().getOrDefault("_score", 0.0))
                                            .doubleValue();
                            double sb =
                                    ((Number) b.metadata().getOrDefault("_score", 0.0))
                                            .doubleValue();
                            return Double.compare(sb, sa);
                        })
                .limit(topK)
                .toList();
    }

    /**
     * 在精确扫描基础上先按元数据等值过滤、再按 minScore 过滤，最后降序取前 topK 条；
     * 数字型元数据按数值相等比较（1 与 1.0 视为相等），searchType 在此实现中不区分。
     *
     * @param request 检索请求，不可为 null。
     * @return 按分数（元数据 {@code _score}，0~1）降序的记录列表。
     */
    @Override
    public List<VectorRecord> search(VectorSearchRequest request) {
        Objects.requireNonNull(request, "Vector search request must not be null");
        if (request.getTopK() <= 0 || store.isEmpty()) return List.of();
        validateVector(request.getQueryVector());
        double minScore = request.getMinScore();
        Map<String, Object> filter = request.getFilter();

        return store.values().stream()
                .filter(r -> applyFilter(r, filter))
                .map(
                        r -> {
                            float score = cosineSimilarity(request.getQueryVector(), r.vector);
                            Map<String, Object> meta = new LinkedHashMap<>(r.metadata);
                            meta.put("_score", score);
                            return new VectorRecord(r.id, r.vector, meta);
                        })
                .filter(r -> ((Number) r.metadata().get("_score")).doubleValue() >= minScore)
                .sorted(
                        (a, b) -> {
                            double sa =
                                    ((Number) a.metadata().getOrDefault("_score", 0.0))
                                            .doubleValue();
                            double sb =
                                    ((Number) b.metadata().getOrDefault("_score", 0.0))
                                            .doubleValue();
                            return Double.compare(sb, sa);
                        })
                .limit(request.getTopK())
                .collect(Collectors.toList());
    }

    /**
     * 统计当前存储中满足元数据过滤条件的向量记录，不修改索引。
     *
     * @param filter 元数据匹配条件，空条件匹配全部记录
     * @return 满足过滤条件的记录数量
     */
    @Override
    public int count(Map<String, Object> filter) {
        return (int) store.values().stream().filter(record -> applyFilter(record, filter)).count();
    }

    @Override
    public void delete(String id) {
        store.remove(id);
    }

    /**
     * 按 id 批量删除记录，不存在的 id 忽略。
     *
     * @param ids 待删除的记录 id 集合。
     */
    @Override
    public void deleteBatch(List<String> ids) {
        ids.forEach(store::remove);
    }

    /**
     * 清空全部记录（内存实现无索引可重建，语义即删空）。
     */
    @Override
    public void rebuild() {
        store.clear();
    }

    /**
     * 返回当前记录数。
     *
     * @return 已存记录条数。
     */
    @Override
    public int size() {
        return store.size();
    }

    private boolean applyFilter(InternalRecord r, Map<String, Object> filter) {
        if (filter == null || filter.isEmpty()) return true;
        for (Map.Entry<String, Object> entry : filter.entrySet()) {
            Object value = r.metadata.get(entry.getKey());
            Object expected = entry.getValue();
            if (Objects.equals(expected, value)) continue;
            if (expected instanceof Number expectedNumber && value instanceof Number actualNumber) {
                if (numbersEqual(expectedNumber, actualNumber)) continue;
            }
            return false;
        }
        return true;
    }

    private boolean numbersEqual(Number first, Number second) {
        try {
            return new BigDecimal(first.toString()).compareTo(new BigDecimal(second.toString())) == 0;
        } catch (NumberFormatException exception) {
            if (isFloatingPoint(first) && isFloatingPoint(second)) {
                return Double.compare(first.doubleValue(), second.doubleValue()) == 0;
            }
            return false;
        }
    }

    private boolean isFloatingPoint(Number number) {
        return number instanceof Double || number instanceof Float;
    }

    private float cosineSimilarity(float[] a, float[] b) {
        float dot = 0, normA = 0, normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        float cosine = (float) (dot / (Math.sqrt(normA) * Math.sqrt(normB) + 1e-10));
        return (1F + cosine) / 2F;
    }

    private void validateVector(float[] vector) {
        if (vector == null || (dimension > 0 && vector.length != dimension)) {
            throw new IllegalArgumentException(
                    "Vector dimension mismatch: expected "
                            + (dimension > 0 ? dimension : "a non-null vector")
                            + ", actual "
                            + (vector == null ? 0 : vector.length));
        }
    }

    /**
     * 内部存储行：id、向量与已复制的元数据。
     */
    private record InternalRecord(String id, float[] vector, Map<String, Object> metadata) {}
}
