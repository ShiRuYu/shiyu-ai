package com.shiyu.ai.common.vector.api;

import com.shiyu.ai.common.vector.model.VectorRecord;
import com.shiyu.ai.common.vector.model.VectorSearchRequest;

import java.util.List;
import java.util.Map;

/**
 * 向量存储的统一接口：按 id 写入/删除向量记录，按余弦相似度检索并在结果元数据中回填 {@code _score}。
 *
 * <p>实现有内存（inmemory）、本地 HNSW 图索引（jvector）与 PostgreSQL pgvector 三种。
 * 默认方法只做逐条转发；{@link #rebuild()} 默认无操作、{@link #size()} 默认返回 0，
 * 需要清空或计数的实现须自行覆写。关闭时默认先 {@link #flush()} 落盘。
 *
 * <p>失败语义：检索或落盘故障抛 {@link VectorStoreException}（配置类故障
 * 仍抛 {@link IllegalStateException}），绝不以空列表/静默成功伪装；空列表只表示无命中，
 * flush 正常返回只表示已落盘。调用方据此降级或上抛。
 */
public interface VectorStore extends AutoCloseable {

    /** 返回向量存储类型标识（如 "inmemory", "jvector", "pgvector"） */
    String type();

    /** 插入或更新向量记录 */
    void upsert(VectorRecord record);

    /** 批量插入或更新 */
    default void upsertBatch(List<VectorRecord> records) {
        for (VectorRecord r : records) {
            upsert(r);
        }
    }

    /**
     * 搜索（简化版）。
     *
     * @param queryVector 查询向量
     * @param topK 最多返回条数
     * @return 命中列表；空列表表示无命中
     * @throws VectorStoreException 索引/存储故障时抛出，不以空列表伪装
     */
    List<VectorRecord> search(float[] queryVector, int topK);

    /** 搜索（高级版 — 支持过滤、最小分数、搜索类型） */
    default List<VectorRecord> search(VectorSearchRequest request) {
        return search(request.getQueryVector(), request.getTopK());
    }

    /** 统计元数据满足全部筛选条件的向量记录数量。 */
    int count(Map<String, Object> filter);

    /** 删除记录 */
    void delete(String id);

    /** 批量删除 */
    default void deleteBatch(List<String> ids) {
        for (String id : ids) {
            delete(id);
        }
    }

    /** 重建索引 */
    default void rebuild() {}

    /** 记录数 */
    default int size() {
        return 0;
    }

    /**
     * 把内存中的索引/数据刷到持久化介质；无持久化的实现可保持默认空实现。
     *
     * @throws VectorStoreException 落盘失败时抛出，调用方不得以为已持久化
     */
    default void flush() {}

    /**
     * 关闭存储，默认先 {@link #flush()}；持有连接或缓存的实现应覆写并释放。
     */
    @Override
    default void close() {
        flush();
    }
}
