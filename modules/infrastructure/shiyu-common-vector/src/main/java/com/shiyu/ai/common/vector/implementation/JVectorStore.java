package com.shiyu.ai.common.vector.implementation;

import com.shiyu.ai.common.foundation.utils.Ids;

import com.shiyu.ai.common.vector.api.VectorStore;
import com.shiyu.ai.common.vector.api.VectorStoreException;
import com.shiyu.ai.common.vector.config.VectorStoreProperties;
import com.shiyu.ai.common.vector.model.VectorRecord;
import com.shiyu.ai.common.vector.model.VectorSearchRequest;
import com.shiyu.ai.common.vector.model.VectorSearchType;

import io.github.jbellis.jvector.graph.GraphIndexBuilder;
import io.github.jbellis.jvector.graph.GraphSearcher;
import io.github.jbellis.jvector.graph.ImmutableGraphIndex;
import io.github.jbellis.jvector.graph.ListRandomAccessVectorValues;
import io.github.jbellis.jvector.graph.SearchResult;
import io.github.jbellis.jvector.util.Bits;
import io.github.jbellis.jvector.vector.VectorSimilarityFunction;
import io.github.jbellis.jvector.vector.VectorizationProvider;
import io.github.jbellis.jvector.vector.types.VectorFloat;
import io.github.jbellis.jvector.vector.types.VectorTypeSupport;

import jakarta.annotation.PreDestroy;

import lombok.extern.slf4j.Slf4j;

import java.io.*;
import java.math.BigDecimal;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.zip.CRC32C;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;

/**
 * 基于 JVector HNSW 图索引的本地向量存储：向量与元数据常驻内存，{@link #flush()} 时落盘到数据目录的
 * {@code hnsw.index}（维度、id-序号映射与向量）与 {@code metadata.dat}，构造时自动加载。
 * 已有索引维度与配置不符时构造抛 {@link VectorStoreException} 且不移动/不隔离原文件，
 * 以免错误维度打开把可用索引移走；文件损坏（截断、校验失败）才隔离并以空库启动。
 *
 * <p>写入/删除只使图索引失效，下次检索或 flush 时懒重建；ANN 走图检索（带过滤/最低分
 * 导致候选不足 topK 时扩大候选补查、耗尽后精确补查，与 PgVectorStore 语义一致）、
 * EXACT 逐条算余弦，分数写入结果元数据 {@code _score}。写操作与检索均同步串行执行。
 * 检索/建图/落盘故障抛 {@link VectorStoreException}，不以空列表或静默成功伪装
 * （构造期文件损坏除外：隔离坏文件后以空库启动，见 loadFromDisk）。
 *
 * <p>两文件成对落盘：同代际（generation UUID）+ 载荷 CRC32C 写入两文件尾部校验区，
 * 先写唯一名临时文件并 fsync、fsync 目录，再顺序原子 rename（metadata 先、index 后），
 * 每步后 fsync 目录。崩溃在两次 rename 之间时，加载期按代际发现不一致对，
 * 用尚存的同代际 index 临时文件 roll-forward 补齐；无可恢复临时文件的不一致对
 * 整体隔离，绝不把跨代 metadata 与 index 混用。无校验区的旧格式文件仍可加载
 * （视为无代际的一对），下次 flush 即升级为带校验区格式。
 *
 * <p>同目录多实例协调：flush 使用每次唯一的临时文件名，且与构造期加载共用按数据目录
 * 哈希分片的进程内锁（条带锁），同 JVM 内多个实例指向同一目录时不会互相踩临时文件，
 * 也不会读到 metadata/index 跨代的半套文件。注意这只保证文件不损坏：各实例内存状态
 * 互不可见，后 flush 者覆盖先 flush 者（lost update），调用方仍应避免同目录多实例
 * 并发写；跨进程无锁，仅靠唯一临时名 + 原子替换 + 代际校验防损坏，加载恢复可能
 * 替另一进程补齐其 rename 一半的成对文件（该进程随后的 rename 会因临时文件已
 * 被移走而报错，但落盘结果是完整的一对）。之所以不在 provider
 * 按命名空间缓存实例：知识库按版本目录打开、靠关闭句柄释放内存，缓存会把各版本向量
 * 常驻内存且与调用方的 close 语义冲突。
 */
@Slf4j
public class JVectorStore implements VectorStore {

    private static final VectorTypeSupport TYPE_SUPPORT =
            VectorizationProvider.getInstance().getVectorTypeSupport();

    /** HNSW 每节点最大连接数。 */
    private static final int M = 16;
    /** 建图时的搜索束宽。 */
    private static final int BEAM_WIDTH = 100;
    /** 建图时邻居溢出系数。 */
    private static final float NEIGHBOR_OVERFLOW = 1.5f;
    /** 建图时距离缩放系数。 */
    private static final float ALPHA = 1.0f;
    /** 目录条带锁数量：固定分片避免按目录建锁的无界增长，代价是不同目录偶尔同片串行 flush/加载。 */
    private static final int DIRECTORY_LOCK_STRIPES = 64;
    /** 文件尾部成对校验区魔数（"JVP1"）：旧格式无此区，旧代码读新格式会忽略尾部多余字节。 */
    private static final int PAIR_TRAILER_MAGIC = 0x4A565031;
    /** 尾部校验区字节数：魔数 + 代际 UUID（两 long）+ 载荷长度 + 载荷 CRC32C。 */
    private static final int PAIR_TRAILER_BYTES = 4 + 8 + 8 + 8 + 8;

    /** 一次 flush 的成对校验信息：两文件同代际，且各自载荷长度/CRC 与尾部记录一致才算完整一对。 */
    private record PairTrailer(UUID generation, long payloadLength, long payloadCrc) {}

    /** 已有索引维度与配置不符：不是文件损坏，构造须抛错且原文件保持原地不动。 */
    private static final class DimensionMismatchException extends IOException {
        private final int expected;
        private final int actual;
        private final Path path;

        private DimensionMismatchException(int expected, int actual, Path path) {
            super(
                    "Vector dimension mismatch: expected="
                            + expected
                            + ", actual="
                            + actual
                            + ", path="
                            + path);
            this.expected = expected;
            this.actual = actual;
            this.path = path;
        }
    }

    /** metadata/index 代际不一致且无同代际临时文件可 roll-forward 恢复。 */
    private static final class PairMismatchException extends IOException {
        private PairMismatchException(String message) {
            super(message);
        }
    }

    /** 按数据目录哈希分片的进程内锁，协调同目录多实例的 flush 与构造期加载。 */
    private static final ReentrantLock[] DIRECTORY_LOCKS = createDirectoryLocks();

    /** 向量维度，写入与检索均严格校验。 */
    private final int dimension;
    /** 本实例数据目录对应的条带锁（同目录实例共享同一把，符号链接别名目录不保证同片）。 */
    private final ReentrantLock directoryLock;
    /** 向量与 id-序号映射的落盘文件（hnsw.index）。 */
    private final Path indexPath;
    /** 元数据落盘文件（metadata.dat）。 */
    private final Path metadataPath;

    /** 向量标识到序号的映射，用于快速定位向量。 */
    private final Map<String, Integer> ordinalMap = new ConcurrentHashMap<>();

    /** ordinal → id（反向索引，用于 O(1) 查找） */
    private final Map<Integer, String> ordinalToId = new ConcurrentHashMap<>();

    private final AtomicInteger idGen = new AtomicInteger(0);
    private final List<VectorFloat<?>> vectors = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, Map<String, Object>> metadataCache = new ConcurrentHashMap<>();
    /** 已构建的 HNSW 图索引；数据变更后置 null 待懒重建。 */
    private volatile ImmutableGraphIndex graphIndex;

    /**
     * 返回后端类型标识。
     *
     * @return 固定为 {@code jvector}。
     */
    @Override
    public String type() {
        return "jvector";
    }

    /**
     * 按配置创建存储：确保数据目录存在（创建失败记 error，后续 flush 会上抛），
     * 并从目录加载已有向量与元数据（文件损坏隔离后以空库启动）。
     *
     * @param properties 提供向量维度与数据目录（已展开 {@code ${app.home}}）。
     * @throws VectorStoreException 已有索引维度与配置不符时抛出，原文件不移动、不隔离，
     *     以正确维度重新打开即可继续使用；成对恢复本身 IO 失败时亦抛出且不改动文件。
     */
    public JVectorStore(VectorStoreProperties properties) {
        this.dimension = properties.getDimension();
        String resolvedDir = properties.getResolvedDataDir();
        try {
            Files.createDirectories(Path.of(resolvedDir));
        } catch (IOException e) {
            log.error("无法创建向量数据目录: dataDir={}", resolvedDir, e);
        }
        this.indexPath = Path.of(resolvedDir, "hnsw.index");
        this.metadataPath = Path.of(resolvedDir, "metadata.dat");
        this.directoryLock = directoryLockFor(indexPath);
        // 与同目录其他实例的 flush 互斥，保证 index/metadata 读到同一代文件
        // （含损坏隔离的改名动作），不读到替换一半的半套状态。
        directoryLock.lock();
        try {
            loadFromDisk();
        } finally {
            directoryLock.unlock();
        }
    }

    private static ReentrantLock[] createDirectoryLocks() {
        ReentrantLock[] locks = new ReentrantLock[DIRECTORY_LOCK_STRIPES];
        for (int i = 0; i < locks.length; i++) {
            locks[i] = new ReentrantLock();
        }
        return locks;
    }

    /** 按数据目录的规范化绝对路径选条带锁；相对/绝对写法指向同一目录时同片。 */
    private static ReentrantLock directoryLockFor(Path indexPath) {
        Path directory = indexPath.toAbsolutePath().normalize().getParent();
        int stripe = Math.floorMod(directory.hashCode(), DIRECTORY_LOCKS.length);
        return DIRECTORY_LOCKS[stripe];
    }

    /**
     * 按 id 写入或覆盖向量与元数据（元数据复制保存，null 视为空），
     * 并使图索引失效待下次懒重建；不立即落盘。
     *
     * @param record 向量记录，向量长度须等于维度。
     */
    @Override
    public synchronized void upsert(VectorRecord record) {
        validateVector(record.vector());
        VectorFloat<?> vec = TYPE_SUPPORT.createFloatVector(record.vector());
        Integer ordinal = ordinalMap.get(record.id());
        if (ordinal != null) {
            // 更新现有
            vectors.set(ordinal, vec);
        } else {
            ordinal = idGen.getAndIncrement();
            vectors.add(vec);
            ordinalMap.put(record.id(), ordinal);
            ordinalToId.put(ordinal, record.id());
        }
        metadataCache.put(
                record.id(),
                record.metadata() != null ? new HashMap<>(record.metadata()) : new HashMap<>());
        graphIndex = null;
    }

    /**
     * 逐条写入或覆盖（同 {@link #upsert(VectorRecord)}），整批在同一把锁内完成。
     *
     * @param records 待写入的记录列表。
     */
    @Override
    public synchronized void upsertBatch(List<VectorRecord> records) {
        for (VectorRecord r : records) upsert(r);
    }

    /**
     * ANN 图检索（不过滤、minScore=0）。
     *
     * @param queryVector 查询向量，长度须等于维度。
     * @param topK 最多返回条数；不大于 0 或库为空时返回空列表。
     * @return 检索结果，分数写入元数据 {@code _score}；空列表表示无命中
     * @throws VectorStoreException 图索引构建或检索故障时抛出
     */
    @Override
    public List<VectorRecord> search(float[] queryVector, int topK) {
        return search(queryVector, topK, null, 0.0);
    }

    /**
     * 按请求检索：EXACT 逐条算余弦精确扫描，ANN 走 HNSW 图检索并以元数据过滤作为候选接受条件，
     * 过滤/最低分后不足 topK 时扩大候选补查、耗尽后精确补查；两者都按 minScore 过滤，
     * 数字型元数据按数值相等比较。
     *
     * @param request 检索请求，不可为 null。
     * @return 结果列表，分数写入元数据 {@code _score}；空列表表示无命中
     * @throws VectorStoreException ANN 图索引构建或检索故障时抛出
     */
    @Override
    public List<VectorRecord> search(VectorSearchRequest request) {
        Objects.requireNonNull(request, "Vector search request must not be null");
        if (request.getSearchType() == VectorSearchType.EXACT) {
            return exactSearch(
                    request.getQueryVector(),
                    request.getTopK(),
                    request.getFilter(),
                    request.getMinScore());
        }
        return search(
                request.getQueryVector(),
                request.getTopK(),
                request.getFilter(),
                request.getMinScore());
    }

    private synchronized List<VectorRecord> exactSearch(
            float[] queryVector, int topK, Map<String, Object> filter, double minScore) {
        if (size() == 0 || topK <= 0) return List.of();
        validateVector(queryVector);
        VectorFloat<?> query = TYPE_SUPPORT.createFloatVector(queryVector);
        return ordinalMap.entrySet().stream()
                .filter(entry -> matchesFilter(metadataCache.get(entry.getKey()), filter))
                .map(
                        entry ->
                                toScoredRecord(
                                        entry.getKey(),
                                        entry.getValue(),
                                        VectorSimilarityFunction.COSINE.compare(
                                                query, vectors.get(entry.getValue()))))
                .filter(
                        record ->
                                ((Number) record.metadata().get("_score")).doubleValue()
                                        >= minScore)
                .sorted(
                        Comparator.comparingDouble(
                                        (VectorRecord record) ->
                                                ((Number) record.metadata().get("_score"))
                                                        .doubleValue())
                                .reversed())
                .limit(topK)
                .toList();
    }

    private synchronized List<VectorRecord> search(
            float[] queryVector, int topK, Map<String, Object> filter, double minScore) {
        if (size() == 0 || topK <= 0) return List.of();
        validateVector(queryVector);

        ensureIndexBuilt();
        try {
            var rav = new ListRandomAccessVectorValues(vectors, dimension);
            VectorFloat<?> qv = TYPE_SUPPORT.createFloatVector(queryVector);
            Bits acceptBits =
                    filter == null || filter.isEmpty()
                            ? Bits.ALL
                            : node -> {
                                String id = ordinalToId.get(node);
                                return id != null && matchesFilter(metadataCache.get(id), filter);
                            };
            // 带过滤（或最低分）时图检索首轮候选可能不足 topK：acceptBits 只约束
            // 接受哪些节点，不保证凑满。不足则把候选数翻倍补查直至满足或耗尽全库，
            // 耗尽仍不足再精确补查（图遍历可能始终到不了某些被过滤节点），
            // 与 PgVectorStore「ANN 不足 topK 自动 EXACT 补查」语义一致，不丢召回。
            int total = size();
            int matching = filter == null || filter.isEmpty() ? total : count(filter);
            int wanted = Math.min(topK, matching);
            int candidateK = Math.min(topK, total);
            List<VectorRecord> results = List.of();
            while (true) {
                SearchResult result =
                        GraphSearcher.search(
                                qv,
                                candidateK,
                                rav,
                                VectorSimilarityFunction.COSINE,
                                graphIndex,
                                acceptBits);
                results = collectAnnResults(result, topK, filter, minScore);
                if (results.size() >= wanted || candidateK >= total) {
                    break;
                }
                candidateK =
                        (int) Math.min(total, Math.max(candidateK + 1L, candidateK * 2L));
            }
            if (results.size() < wanted) {
                List<VectorRecord> exact = exactSearch(queryVector, topK, filter, minScore);
                if (exact.size() > results.size()) {
                    return exact;
                }
            }
            return results;
        } catch (VectorStoreException e) {
            throw e;
        } catch (Exception e) {
            // 故障与无命中严格区分：上抛由调用方决定降级（HYBRID 回退全文）或报错，
            // 不再以空列表伪装。日志带命名空间（数据目录）与堆栈。
            log.error(
                    "向量搜索失败: namespace={}, size={}, topK={}, filterKeys={}",
                    indexPath.getParent(),
                    size(),
                    topK,
                    filter == null ? List.of() : filter.keySet(),
                    e);
            throw new VectorStoreException(
                    "向量搜索失败: namespace=" + indexPath.getParent(), e);
        }
    }

    /** 从一轮图检索候选中按过滤与最低分收集结果：按 id 去重（保留高分），分数降序取 topK。 */
    private List<VectorRecord> collectAnnResults(
            SearchResult result, int topK, Map<String, Object> filter, double minScore) {
        Map<String, VectorRecord> byId = new LinkedHashMap<>();
        for (SearchResult.NodeScore node : result.getNodes()) {
            String id = ordinalToId.get(node.node);
            if (id == null) continue;
            if (filter != null && !matchesFilter(metadataCache.get(id), filter)) continue;
            double score = (double) node.score;
            if (score < minScore) continue;
            VectorRecord record = toScoredRecord(id, node.node, score);
            byId.merge(
                    id,
                    record,
                    (existing, replacement) ->
                            ((Number) replacement.metadata().get("_score")).doubleValue()
                                            > ((Number) existing.metadata().get("_score"))
                                                    .doubleValue()
                                    ? replacement
                                    : existing);
        }
        return byId.values().stream()
                .sorted(
                        Comparator.comparingDouble(
                                        (VectorRecord record) ->
                                                ((Number) record.metadata().get("_score"))
                                                        .doubleValue())
                                .reversed())
                .limit(topK)
                .toList();
    }

    /**
     * 统计当前存储中满足元数据过滤条件的向量记录，不修改索引。
     *
     * @param filter 元数据匹配条件，空条件匹配全部记录
     * @return 满足过滤条件的记录数量
     */
    @Override
    public synchronized int count(Map<String, Object> filter) {
        return (int)
                ordinalMap.keySet().stream()
                        .filter(id -> matchesFilter(metadataCache.get(id), filter))
                        .count();
    }

    @Override
    public synchronized void delete(String id) {
        Integer ordinal = ordinalMap.remove(id);
        if (ordinal != null) {
            ordinalToId.remove(ordinal);
            metadataCache.remove(id);
            vectors.remove((int) ordinal);
            compactOrdinalsFrom(ordinal);
            graphIndex = null;
        }
    }

    /**
     * 批量删除并压缩序号：保留记录按原序号重排、元数据同步移除，图索引失效待懒重建；
     * ids 为空或无一命中时直接返回。
     *
     * @param ids 待删除的记录 id 集合。
     */
    @Override
    public synchronized void deleteBatch(List<String> ids) {
        if (ids == null || ids.isEmpty()) return;
        Set<String> removed = new HashSet<>(ids);
        if (removed.stream().noneMatch(ordinalMap::containsKey)) return;

        List<Map.Entry<String, Integer>> retained =
                ordinalMap.entrySet().stream()
                        .filter(entry -> !removed.contains(entry.getKey()))
                        .sorted(Map.Entry.comparingByValue())
                        .toList();
        List<VectorFloat<?>> retainedVectors = new ArrayList<>(retained.size());
        for (Map.Entry<String, Integer> entry : retained) {
            retainedVectors.add(vectors.get(entry.getValue()));
        }
        removed.forEach(metadataCache::remove);
        ordinalMap.clear();
        ordinalToId.clear();
        vectors.clear();
        vectors.addAll(retainedVectors);
        for (int ordinal = 0; ordinal < retained.size(); ordinal++) {
            String id = retained.get(ordinal).getKey();
            ordinalMap.put(id, ordinal);
            ordinalToId.put(ordinal, id);
        }
        idGen.set(retained.size());
        graphIndex = null;
    }

    /**
     * 清空全部向量、映射与元数据并使图索引失效（不立即删磁盘文件，flush 时才清理）。
     */
    @Override
    public synchronized void rebuild() {
        ordinalMap.clear();
        ordinalToId.clear();
        metadataCache.clear();
        vectors.clear();
        idGen.set(0);
        graphIndex = null;
    }

    /**
     * 返回当前记录数。
     *
     * @return 已存记录条数。
     */
    @Override
    public int size() {
        return ordinalMap.size();
    }

    // ========================
    // 磁盘持久化
    // ========================

    /**
     * 把向量、id-序号映射与元数据落盘到数据目录；库为空时删除两个数据文件。
     * 图索引构建或写文件失败抛 {@link VectorStoreException}，调用方不得以为已持久化。
     * 全程持有数据目录条带锁，与同目录其他实例的 flush/加载互斥。
     */
    @Override
    public synchronized void flush() {
        directoryLock.lock();
        try {
            flushLocked();
        } finally {
            directoryLock.unlock();
        }
    }

    /** flush 主体，调用方须已持有本实例锁与目录条带锁。 */
    private void flushLocked() {
        if (size() == 0) {
            try {
                // 先删 index 再删 metadata 并逐步 fsync 目录：崩溃在两步之间只剩
                // 孤儿 metadata，加载为空库（与删除已提交一致），不会复活已删向量。
                Files.deleteIfExists(indexPath);
                fsyncDirectory(indexPath.getParent());
                Files.deleteIfExists(metadataPath);
                fsyncDirectory(metadataPath.getParent());
            } catch (IOException exception) {
                log.error(
                        "清理空向量索引失败: namespace={}, indexPath={}, metadataPath={}",
                        indexPath.getParent(),
                        indexPath,
                        metadataPath,
                        exception);
                throw new VectorStoreException(
                        "清理空向量索引失败: namespace=" + indexPath.getParent(), exception);
            }
            return;
        }
        // 先构建索引
        ensureIndexBuilt();
        if (graphIndex == null) {
            // ensureIndexBuilt 失败已抛 VectorStoreException；走到这里说明向量为空
            // 与 size()>0 矛盾，按故障上抛而非静默跳过保存。
            throw new VectorStoreException(
                    "HNSW 索引未就绪，无法保存: namespace=" + indexPath.getParent()
                            + ", size=" + size(),
                    null);
        }

        // 成对原子落盘：两临时文件同代际、各自带载荷 CRC 尾部校验区，先写完并
        // fsync 文件与目录，才顺序原子 rename（metadata 先、index 后）且每步 fsync
        // 目录。崩溃在两次 rename 之间留下「新 metadata + 旧 index + 同代际 index
        // 临时文件」，加载期按代际 roll-forward 补齐为新的一对；崩溃在 rename 前
        // 旧的一对完好。临时名每次唯一：同目录多实例（乃至多进程）并发 flush 不会
        // 互相踩临时文件；被杀进程遗留的临时文件不自动清理（可能正被另一进程使用，
        // 且是崩溃恢复的依据），只在本次 flush 未开始替换时清理自己的临时文件。
        UUID generation = UUID.randomUUID();
        String uniqueSuffix = "." + Ids.hyphenated() + ".tmp";
        Path indexTmp = indexPath.resolveSibling(indexPath.getFileName() + uniqueSuffix);
        Path metadataTmp = metadataPath.resolveSibling(metadataPath.getFileName() + uniqueSuffix);
        boolean metadataReplaced = false;
        boolean indexReplaced = false;
        try {
            writeIndexFile(indexTmp, generation);
            writeMetadataFile(metadataTmp, generation);
            fsyncDirectory(indexPath.getParent());
            moveAtomically(metadataTmp, metadataPath);
            metadataReplaced = true;
            fsyncDirectory(metadataPath.getParent());
            moveAtomically(indexTmp, indexPath);
            indexReplaced = true;
            fsyncDirectory(indexPath.getParent());
            log.info("JVector 索引已保存: {} 条记录", size());
        } catch (IOException e) {
            if (metadataReplaced && !indexReplaced) {
                // 已换一半：立即尝试 roll-forward 补齐新的一对；仍失败则保留
                // index 临时文件供下次加载恢复，绝不删掉恢复依据留下不一致对。
                try {
                    moveAtomically(indexTmp, indexPath);
                    indexReplaced = true;
                    fsyncDirectory(indexPath.getParent());
                    log.warn(
                            "JVector 成对落盘中途失败后已 roll-forward 补齐: namespace={},"
                                    + " generation={}",
                            indexPath.getParent(),
                            generation,
                            e);
                    log.info("JVector 索引已保存: {} 条记录", size());
                    return;
                } catch (IOException recoveryFailure) {
                    e.addSuppressed(recoveryFailure);
                    log.error(
                            "JVector 成对落盘失败且 roll-forward 未成功，保留临时文件待加载恢复:"
                                    + " namespace={}, indexTmp={}, generation={}",
                            indexPath.getParent(),
                            indexTmp,
                            generation,
                            e);
                }
            }
            log.error(
                    "保存 JVector 索引失败: namespace={}, indexPath={}, size={}",
                    indexPath.getParent(),
                    indexPath,
                    size(),
                    e);
            throw new VectorStoreException(
                    "保存 JVector 索引失败: namespace=" + indexPath.getParent(), e);
        } finally {
            deleteQuietly(metadataTmp);
            if (!metadataReplaced || indexReplaced) {
                deleteQuietly(indexTmp);
            }
        }
    }

    private void writeIndexFile(Path target, UUID generation) throws IOException {
        try (var fos = new FileOutputStream(target.toFile());
                var checked =
                        new CheckedOutputStream(new BufferedOutputStream(fos), new CRC32C());
                var dos = new DataOutputStream(checked)) {
            List<Map.Entry<String, Integer>> entries = new ArrayList<>(ordinalMap.entrySet());
            entries.sort(Map.Entry.comparingByValue());
            dos.writeInt(dimension);
            dos.writeInt(entries.size());
            for (var entry : entries) {
                dos.writeUTF(entry.getKey());
                dos.writeInt(entry.getValue());
            }
            for (var entry : entries) {
                VectorFloat<?> v = vectors.get(entry.getValue());
                for (int i = 0; i < dimension; i++) dos.writeFloat(v.get(i));
            }
            writePairTrailer(dos, checked, fos, generation);
        }
    }

    private void writeMetadataFile(Path target, UUID generation) throws IOException {
        try (var fos = new FileOutputStream(target.toFile());
                var checked =
                        new CheckedOutputStream(new BufferedOutputStream(fos), new CRC32C());
                var dos = new DataOutputStream(checked)) {
            // 与 index 同一 id 集合落盘（无元数据的记录写空 Map），使成对校验
            // 能核对两文件记录集合一致；缓存中不属于当前索引的残留条目不写出。
            List<Map.Entry<String, Integer>> entries = new ArrayList<>(ordinalMap.entrySet());
            entries.sort(Map.Entry.comparingByValue());
            dos.writeInt(entries.size());
            for (var entry : entries) {
                Map<String, Object> metadata =
                        metadataCache.getOrDefault(entry.getKey(), Map.of());
                dos.writeUTF(entry.getKey());
                dos.writeInt(metadata.size());
                for (var me : metadata.entrySet()) {
                    dos.writeUTF(me.getKey());
                    writeObject(dos, me.getValue());
                }
            }
            writePairTrailer(dos, checked, fos, generation);
        }
    }

    /**
     * 载荷写完后追加尾部校验区（代际 + 载荷长度 + 载荷 CRC32C）并 fsync 文件。
     * 校验区本身不计入 CRC；旧格式文件无校验区，旧代码读新文件会忽略尾部字节。
     */
    private static void writePairTrailer(
            DataOutputStream dos,
            CheckedOutputStream checked,
            FileOutputStream fos,
            UUID generation)
            throws IOException {
        dos.flush();
        long payloadLength = fos.getChannel().position();
        long payloadCrc = checked.getChecksum().getValue();
        dos.writeInt(PAIR_TRAILER_MAGIC);
        dos.writeLong(generation.getMostSignificantBits());
        dos.writeLong(generation.getLeastSignificantBits());
        dos.writeLong(payloadLength);
        dos.writeLong(payloadCrc);
        dos.flush();
        fos.getChannel().force(true);
    }

    /** fsync 目录使 rename/删除的目录项持久化；不支持目录 fsync 的文件系统上记 warn 降级。 */
    private static void fsyncDirectory(Path directory) {
        if (directory == null) return;
        try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            channel.force(true);
        } catch (IOException | UnsupportedOperationException e) {
            log.warn("fsync 向量数据目录失败，rename 持久化降级: directory={}", directory, e);
        }
    }

    private static void moveAtomically(Path source, Path target) throws IOException {
        try {
            Files.move(
                    source,
                    target,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // 临时文件残留不影响已提交索引，下次 flush 覆盖。
        }
    }

    /** 把损坏文件隔离为 {@code <name>.corrupt-<时间戳>}，保留现场且不阻塞以空库重建。 */
    private void quarantine(Path path) {
        try {
            if (!Files.exists(path)) return;
            Path quarantined =
                    path.resolveSibling(
                            path.getFileName() + ".corrupt-" + System.currentTimeMillis());
            Files.move(path, quarantined, StandardCopyOption.REPLACE_EXISTING);
            log.error("向量索引文件损坏，已隔离: {} -> {}", path, quarantined);
        } catch (IOException e) {
            log.error("隔离损坏向量索引文件失败: {}", path, e);
        }
    }

    /**
     * 关闭存储：先 {@link #flush()} 落盘（容器销毁时亦调用）。关闭路径不抛异常，
     * 落盘失败记 error，避免阻断调用方其余资源的关闭；需要确认落盘的调用方应
     * 显式调用 {@link #flush()} 并处理其 {@link VectorStoreException}。
     */
    @Override
    @PreDestroy
    public void close() {
        try {
            flush();
        } catch (VectorStoreException e) {
            log.error("关闭向量存储时落盘失败: namespace={}", indexPath.getParent(), e);
        }
    }

    private void loadFromDisk() {
        // 先做维度检查与成对恢复：维度不符抛错且不移动任何文件（不是损坏，
        // 不能 quarantine 把可用索引移走）；代际不一致先 roll-forward 补齐，
        // 补不齐才整体隔离，绝不混用跨代 metadata/index。
        try {
            recoverPairIfNeeded();
        } catch (DimensionMismatchException e) {
            throw dimensionMismatch(e);
        } catch (PairMismatchException e) {
            log.error(
                    "JVector metadata/index 代际不一致且无法恢复，隔离两文件并以空库启动:"
                            + " namespace={}, indexPath={}, metadataPath={}",
                    indexPath.getParent(),
                    indexPath,
                    metadataPath,
                    e);
            quarantine(indexPath);
            quarantine(metadataPath);
            return;
        } catch (IOException e) {
            log.error(
                    "恢复 JVector 成对索引文件失败，原文件保持不动: namespace={}",
                    indexPath.getParent(),
                    e);
            throw new VectorStoreException(
                    "恢复 JVector 成对索引文件失败: namespace=" + indexPath.getParent(), e);
        }
        // 严格校验后整体装入：任一不一致（截断、序号越界/重复、CRC 不符）都判定损坏，
        // 隔离坏文件并以空库启动等待重建，绝不留下映射与向量条数不一致的半成品状态。
        // 维度不符例外：抛错且不隔离（见上）。
        if (!Files.exists(indexPath)) return;
        Map<String, Integer> loadedOrdinals = new HashMap<>();
        Map<Integer, String> loadedIds = new HashMap<>();
        List<VectorFloat<?>> loadedVectors = new ArrayList<>();
        try (PayloadStream payload = openPayload(indexPath)) {
            DataInputStream dis = payload.input();
            int fileDim = dis.readInt();
            if (fileDim != dimension) {
                throw new DimensionMismatchException(dimension, fileDim, indexPath);
            }
            int count = dis.readInt();
            if (count < 0) throw new IOException("记录数非法: " + count);
            for (int i = 0; i < count; i++) {
                String id = dis.readUTF();
                int ord = dis.readInt();
                if (ord < 0 || ord >= count || loadedIds.putIfAbsent(ord, id) != null) {
                    throw new IOException("序号非法或重复: id=" + id + ", ordinal=" + ord);
                }
                if (loadedOrdinals.putIfAbsent(id, ord) != null) {
                    throw new IOException("id 重复: " + id);
                }
            }
            for (int i = 0; i < count; i++) {
                float[] arr = new float[dimension];
                for (int j = 0; j < dimension; j++) arr[j] = dis.readFloat();
                loadedVectors.add(TYPE_SUPPORT.createFloatVector(arr));
            }
            if (loadedOrdinals.size() != count || loadedVectors.size() != count) {
                throw new IOException("索引条数不一致: count=" + count);
            }
            verifyPayloadFullyConsumed(payload, indexPath);
        } catch (DimensionMismatchException e) {
            throw dimensionMismatch(e);
        } catch (IOException | RuntimeException e) {
            log.error(
                    "加载 JVector 索引失败，隔离坏文件并以空库启动: namespace={}, indexPath={}",
                    indexPath.getParent(),
                    indexPath,
                    e);
            quarantine(indexPath);
            quarantine(metadataPath);
            return;
        }
        ordinalMap.putAll(loadedOrdinals);
        ordinalToId.putAll(loadedIds);
        vectors.addAll(loadedVectors);
        idGen.set(loadedVectors.size());
        log.info("JVector 索引已加载: {} 条记录", loadedVectors.size());

        // 加载 metadata（损坏只隔离 metadata，向量本身仍可用）
        if (!Files.exists(metadataPath)) return;
        Map<String, Map<String, Object>> loadedMetadata = new HashMap<>();
        try (PayloadStream payload = openPayload(metadataPath)) {
            DataInputStream dis = payload.input();
            int count = dis.readInt();
            if (count < 0) throw new IOException("metadata 条数非法: " + count);
            for (int i = 0; i < count; i++) {
                String id = dis.readUTF();
                int mapSize = dis.readInt();
                if (mapSize < 0) throw new IOException("metadata 字段数非法: " + mapSize);
                Map<String, Object> meta = new HashMap<>();
                for (int j = 0; j < mapSize; j++) {
                    String key = dis.readUTF();
                    meta.put(key, readObject(dis));
                }
                if (loadedMetadata.putIfAbsent(id, meta) != null) {
                    throw new IOException("metadata id 重复: " + id);
                }
            }
            verifyPayloadFullyConsumed(payload, metadataPath);
            // 带校验区的新格式与 index 同代际落盘，记录集合必须完全一致；
            // 旧格式无此保证，仍按交集加载（见下 retainAll）。
            if (payload.trailer() != null
                    && !loadedMetadata.keySet().equals(ordinalMap.keySet())) {
                throw new IOException(
                        "metadata 与 index 记录集合不一致: metadata="
                                + loadedMetadata.size()
                                + ", index="
                                + ordinalMap.size());
            }
        } catch (IOException | RuntimeException e) {
            log.error(
                    "加载 JVector metadata 失败，隔离坏文件: namespace={}, metadataPath={}",
                    metadataPath.getParent(),
                    metadataPath,
                    e);
            quarantine(metadataPath);
            return;
        }
        loadedMetadata.keySet().retainAll(ordinalMap.keySet());
        metadataCache.putAll(loadedMetadata);
        log.info("JVector metadata 已加载: {} 条", loadedMetadata.size());
    }

    /** 维度不符的统一抛错：原文件不移动、不隔离，以正确维度重开即可用。 */
    private VectorStoreException dimensionMismatch(DimensionMismatchException e) {
        log.error(
                "JVector 索引维度不匹配，拒绝打开且原文件保持不动: namespace={}, expected={},"
                        + " actual={}, path={}",
                indexPath.getParent(),
                e.expected,
                e.actual,
                e.path);
        return new VectorStoreException(
                "Vector dimension mismatch（向量维度不匹配）: namespace="
                        + indexPath.getParent()
                        + ", expected="
                        + e.expected
                        + ", actual="
                        + e.actual
                        + ", path="
                        + e.path
                        + "；原索引未移动/未隔离，请以正确维度打开或手工迁移数据目录",
                e);
    }

    /**
     * 加载前成对校验与恢复（调用方持有目录条带锁）：
     * 两文件同代际（或同为无校验区的旧格式）直接通过；代际不一致时优先用与
     * metadata 同代际的 index 临时文件 roll-forward（崩溃在两次 rename 之间），
     * 其次用与 index 同代际的 metadata 临时文件补齐；都无则抛
     * {@link PairMismatchException} 由调用方整体隔离。仅 index 存在视为 metadata
     * 缺失（向量可用），仅 metadata 存在且无可恢复临时文件视为空库的孤儿文件。
     * 维度检查在任何移动之前：维度不符抛 {@link DimensionMismatchException}，
     * 恢复动作一概不执行、文件保持原样。
     */
    private void recoverPairIfNeeded() throws IOException {
        boolean indexExists = Files.exists(indexPath);
        boolean metadataExists = Files.exists(metadataPath);
        if (!indexExists && !metadataExists) return;
        if (indexExists) {
            Integer fileDimension = peekDimension(indexPath);
            if (fileDimension != null && fileDimension != dimension) {
                throw new DimensionMismatchException(dimension, fileDimension, indexPath);
            }
        }
        UUID indexGeneration =
                indexExists ? generationOf(readPairTrailerQuietly(indexPath)) : null;
        UUID metadataGeneration =
                metadataExists ? generationOf(readPairTrailerQuietly(metadataPath)) : null;
        if (indexExists && metadataExists && Objects.equals(indexGeneration, metadataGeneration)) {
            return;
        }
        if (metadataGeneration != null && !metadataGeneration.equals(indexGeneration)) {
            Path indexTmp = findTmpWithGeneration(indexPath, metadataGeneration);
            if (indexTmp != null) {
                Integer tmpDimension = peekDimension(indexTmp);
                if (tmpDimension != null && tmpDimension != dimension) {
                    throw new DimensionMismatchException(dimension, tmpDimension, indexTmp);
                }
                moveAtomically(indexTmp, indexPath);
                fsyncDirectory(indexPath.getParent());
                log.warn(
                        "JVector 成对文件崩溃恢复：已用同代际临时文件 roll-forward 补齐 index:"
                                + " namespace={}, generation={}, tmp={}",
                        indexPath.getParent(),
                        metadataGeneration,
                        indexTmp);
                return;
            }
        }
        if (indexExists && metadataExists && indexGeneration != null) {
            Path metadataTmp = findTmpWithGeneration(metadataPath, indexGeneration);
            if (metadataTmp != null) {
                moveAtomically(metadataTmp, metadataPath);
                fsyncDirectory(metadataPath.getParent());
                log.warn(
                        "JVector 成对文件崩溃恢复：已用同代际临时文件 roll-forward 补齐"
                                + " metadata: namespace={}, generation={}, tmp={}",
                        indexPath.getParent(),
                        indexGeneration,
                        metadataTmp);
                return;
            }
        }
        if (indexExists && metadataExists) {
            throw new PairMismatchException(
                    "metadata/index generation mismatch: indexGeneration="
                            + indexGeneration
                            + ", metadataGeneration="
                            + metadataGeneration);
        }
    }

    private static UUID generationOf(PairTrailer trailer) {
        return trailer == null ? null : trailer.generation();
    }

    /** 在数据目录中找与目标文件同名模式、尾部代际匹配的遗留临时文件；无则返回 null。 */
    private Path findTmpWithGeneration(Path target, UUID generation) throws IOException {
        Path directory = target.toAbsolutePath().getParent();
        String prefix = target.getFileName() + ".";
        try (var files = Files.list(directory)) {
            for (Path candidate : files.toList()) {
                String name = candidate.getFileName().toString();
                if (!name.startsWith(prefix) || !name.endsWith(".tmp")) continue;
                PairTrailer trailer = readPairTrailerQuietly(candidate);
                if (trailer != null && generation.equals(trailer.generation())) {
                    return candidate;
                }
            }
        }
        return null;
    }

    /** 读 index 文件头维度；文件过短/不可读返回 null，交由后续解析按损坏处理。 */
    private static Integer peekDimension(Path path) {
        try {
            if (Files.size(path) < 4) return null;
            try (var raf = new RandomAccessFile(path.toFile(), "r")) {
                return raf.readInt();
            }
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * 读尾部校验区；无校验区（旧格式）、魔数/载荷长度对不上或不可读时返回 null。
     * 载荷长度必须恰为文件大小减校验区大小，避免把旧格式载荷尾部误认成校验区。
     */
    private static PairTrailer readPairTrailerQuietly(Path path) {
        try {
            long size = Files.size(path);
            if (size < PAIR_TRAILER_BYTES) return null;
            try (var raf = new RandomAccessFile(path.toFile(), "r")) {
                raf.seek(size - PAIR_TRAILER_BYTES);
                if (raf.readInt() != PAIR_TRAILER_MAGIC) return null;
                UUID generation = new UUID(raf.readLong(), raf.readLong());
                long payloadLength = raf.readLong();
                long payloadCrc = raf.readLong();
                if (payloadLength != size - PAIR_TRAILER_BYTES) return null;
                return new PairTrailer(generation, payloadLength, payloadCrc);
            }
        } catch (IOException e) {
            return null;
        }
    }

    /** 打开载荷流：新格式只读校验区之前的载荷并累计 CRC，旧格式读全文件。 */
    private static PayloadStream openPayload(Path path) throws IOException {
        PairTrailer trailer = readPairTrailerQuietly(path);
        long payloadLength = trailer == null ? Files.size(path) : trailer.payloadLength();
        CheckedInputStream checked =
                new CheckedInputStream(
                        new BoundedInputStream(
                                new FileInputStream(path.toFile()), payloadLength),
                        new CRC32C());
        return new PayloadStream(
                new DataInputStream(new BufferedInputStream(checked)), checked, trailer);
    }

    /** 载荷须被恰好消费完且（新格式）CRC 与尾部记录一致，否则判定损坏。 */
    private static void verifyPayloadFullyConsumed(PayloadStream payload, Path path)
            throws IOException {
        if (payload.input().read() != -1) {
            throw new IOException("载荷有多余字节: " + path);
        }
        if (payload.trailer() != null
                && payload.checked().getChecksum().getValue() != payload.trailer().payloadCrc()) {
            throw new IOException("载荷 CRC32C 校验失败: " + path);
        }
    }

    /** 载荷读取流及其 CRC 累计器与尾部校验信息（旧格式 trailer 为 null）。 */
    private record PayloadStream(
            DataInputStream input, CheckedInputStream checked, PairTrailer trailer)
            implements Closeable {
        @Override
        public void close() throws IOException {
            input.close();
        }
    }

    /** 只允许读前 {@code limit} 字节的输入流，把尾部校验区挡在载荷之外。 */
    private static final class BoundedInputStream extends FilterInputStream {
        private long remaining;

        private BoundedInputStream(InputStream in, long limit) {
            super(in);
            this.remaining = limit;
        }

        @Override
        public int read() throws IOException {
            if (remaining == 0) return -1;
            int value = super.read();
            if (value != -1) remaining--;
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (remaining == 0) return -1;
            int read = super.read(buffer, offset, (int) Math.min(length, remaining));
            if (read > 0) remaining -= read;
            return read;
        }

        @Override
        public long skip(long count) throws IOException {
            long skipped = super.skip(Math.min(count, remaining));
            remaining -= skipped;
            return skipped;
        }

        @Override
        public int available() throws IOException {
            return (int) Math.min(super.available(), remaining);
        }
    }

    /** 将 Object 写入 DataOutputStream（支持 String/Number/Boolean） */
    private void writeObject(DataOutputStream dos, Object obj) throws IOException {
        if (obj == null) {
            dos.writeByte(0);
        } else if (obj instanceof String s) {
            dos.writeByte(1);
            dos.writeUTF(s);
        } else if (obj instanceof Integer i) {
            dos.writeByte(2);
            dos.writeInt(i);
        } else if (obj instanceof Long l) {
            dos.writeByte(3);
            dos.writeLong(l);
        } else if (obj instanceof Float f) {
            dos.writeByte(4);
            dos.writeFloat(f);
        } else if (obj instanceof Double d) {
            dos.writeByte(5);
            dos.writeDouble(d);
        } else if (obj instanceof Boolean b) {
            dos.writeByte(6);
            dos.writeBoolean(b);
        } else {
            dos.writeByte(1); // fallback: 按 String 写
            dos.writeUTF(obj.toString());
        }
    }

    /** 从 DataInputStream 读取 Object */
    private Object readObject(DataInputStream dis) throws IOException {
        byte type = dis.readByte();
        return switch (type) {
            case 0 -> null;
            case 1 -> dis.readUTF();
            case 2 -> dis.readInt();
            case 3 -> dis.readLong();
            case 4 -> dis.readFloat();
            case 5 -> dis.readDouble();
            case 6 -> dis.readBoolean();
            // 未知类型按损坏处理（隔离 metadata），不静默读成 null 掩盖不一致。
            default -> throw new IOException("metadata 值类型非法: " + type);
        };
    }

    // ========================
    // HNSW 索引构建
    // ========================

    private void ensureIndexBuilt() {
        if (graphIndex != null) return;
        synchronized (this) {
            if (graphIndex != null) return;
            try {
                if (vectors.isEmpty()) return;
                var rav = new ListRandomAccessVectorValues(vectors, dimension);
                var builder =
                        GraphIndexBuilder.builder(rav, VectorSimilarityFunction.COSINE, M)
                                .withBeamWidth(BEAM_WIDTH)
                                .withNeighborOverflow(NEIGHBOR_OVERFLOW)
                                .withAlpha(ALPHA)
                                .build();
                graphIndex = builder.build(rav);
                log.debug("HNSW 图索引已重建: {} 节点", vectors.size());
            } catch (Exception e) {
                log.error("HNSW 图索引重建失败: namespace={}, size={}", indexPath.getParent(), size(), e);
                throw new VectorStoreException(
                        "HNSW 图索引重建失败: namespace=" + indexPath.getParent(), e);
            }
        }
    }

    private void compactOrdinalsFrom(int removedOrdinal) {
        for (int ordinal = removedOrdinal; ordinal < vectors.size(); ordinal++) {
            String id = ordinalToId.remove(ordinal + 1);
            if (id != null) {
                ordinalToId.put(ordinal, id);
                ordinalMap.put(id, ordinal);
            }
        }
        idGen.set(vectors.size());
    }

    private void validateVector(float[] vector) {
        if (vector == null || vector.length != dimension) {
            throw new IllegalArgumentException(
                    "Vector dimension mismatch: expected "
                            + dimension
                            + ", actual "
                            + (vector == null ? 0 : vector.length));
        }
    }

    private boolean matchesFilter(Map<String, Object> meta, Map<String, Object> filter) {
        if (filter == null || filter.isEmpty()) return true;
        if (meta == null) return false;
        for (var entry : filter.entrySet()) {
            Object metaValue = meta.get(entry.getKey());
            if (metaValue == null && entry.getValue() == null) continue;
            if (metaValue == null || !metaValue.equals(entry.getValue())) {
                // 类型兼容：如果 metaValue 是 Long 而 filter 值是 Integer，先转换再比较
                if (metaValue instanceof Number mn && entry.getValue() instanceof Number fn) {
                    if (!numbersEqual(mn, fn)) return false;
                } else {
                    return false;
                }
            }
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

    private VectorRecord toScoredRecord(String id, int ordinal, double score) {
        Map<String, Object> enrichedMeta = new LinkedHashMap<>();
        Map<String, Object> meta = metadataCache.get(id);
        if (meta != null) enrichedMeta.putAll(meta);
        enrichedMeta.put("_score", score);
        float[] vector = new float[dimension];
        VectorFloat<?> stored = vectors.get(ordinal);
        for (int i = 0; i < dimension; i++) vector[i] = stored.get(i);
        return new VectorRecord(id, vector, enrichedMeta);
    }
}
