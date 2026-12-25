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
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 基于 JVector HNSW 图索引的本地向量存储：向量与元数据常驻内存，{@link #flush()} 时落盘到数据目录的
 * {@code hnsw.index}（维度、id-序号映射与向量）与 {@code metadata.dat}，构造时自动加载（维度不符则跳过）。
 *
 * <p>写入/删除只使图索引失效，下次检索或 flush 时懒重建；ANN 走图检索、EXACT 逐条算余弦，
 * 分数写入结果元数据 {@code _score}。写操作与检索均同步串行执行。检索/建图/落盘故障抛
 * {@link VectorStoreException}，不以空列表或静默成功伪装（构造期加载失败除外：记 error
 * 后以空库启动，见 loadFromDisk）。
 *
 * <p>同目录多实例协调：flush 使用每次唯一的临时文件名，且与构造期加载共用按数据目录
 * 哈希分片的进程内锁（条带锁），同 JVM 内多个实例指向同一目录时不会互相踩临时文件，
 * 也不会读到 metadata/index 跨代的半套文件。注意这只保证文件不损坏：各实例内存状态
 * 互不可见，后 flush 者覆盖先 flush 者（lost update），调用方仍应避免同目录多实例
 * 并发写；跨进程仅靠唯一临时名 + 原子替换防损坏，无跨进程锁。之所以不在 provider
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
     * 并从目录加载已有向量与元数据（加载失败记 error 并以空库启动）。
     *
     * @param properties 提供向量维度与数据目录（已展开 {@code ${app.home}}）。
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
     * 按请求检索：EXACT 逐条算余弦精确扫描，ANN 走 HNSW 图检索并以元数据过滤作为候选接受条件；
     * 两者都按 minScore 过滤，数字型元数据按数值相等比较。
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
            int searchK = Math.min(topK, size());
            SearchResult result =
                    GraphSearcher.search(
                            qv,
                            searchK,
                            rav,
                            VectorSimilarityFunction.COSINE,
                            graphIndex,
                            acceptBits);

            List<VectorRecord> results = new ArrayList<>();
            int collected = 0;
            for (SearchResult.NodeScore node : result.getNodes()) {
                if (collected >= topK) break;
                String id = ordinalToId.get(node.node);
                if (id == null) continue;

                Map<String, Object> meta = metadataCache.get(id);
                if (filter != null && !matchesFilter(meta, filter)) continue;

                double score = (double) node.score;
                if (score < minScore) continue;

                collected++;
                results.add(toScoredRecord(id, node.node, score));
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
                Files.deleteIfExists(indexPath);
                Files.deleteIfExists(metadataPath);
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

        // 原子落盘：先写同目录临时文件并 fsync，再原子替换。进程被杀（容器超时/重部署）
        // 只会留下临时文件，不会截断已提交的索引；两个临时文件都写完才开始替换，
        // metadata 先换、hnsw.index 后换（index 为提交点，加载时元数据按 index 取交集）。
        // 临时名每次唯一：同目录多实例（乃至多进程）并发 flush 不会互相踩临时文件，
        // 最后完成原子替换者胜出；被杀进程遗留的唯一名临时文件不会被自动清理。
        String uniqueSuffix = "." + Ids.hyphenated() + ".tmp";
        Path indexTmp = indexPath.resolveSibling(indexPath.getFileName() + uniqueSuffix);
        Path metadataTmp = metadataPath.resolveSibling(metadataPath.getFileName() + uniqueSuffix);
        try {
            writeIndexFile(indexTmp);
            writeMetadataFile(metadataTmp);
            moveAtomically(metadataTmp, metadataPath);
            moveAtomically(indexTmp, indexPath);
            log.info("JVector 索引已保存: {} 条记录", size());
        } catch (IOException e) {
            log.error(
                    "保存 JVector 索引失败: namespace={}, indexPath={}, size={}",
                    indexPath.getParent(),
                    indexPath,
                    size(),
                    e);
            throw new VectorStoreException(
                    "保存 JVector 索引失败: namespace=" + indexPath.getParent(), e);
        } finally {
            deleteQuietly(indexTmp);
            deleteQuietly(metadataTmp);
        }
    }

    private void writeIndexFile(Path target) throws IOException {
        try (var fos = new FileOutputStream(target.toFile());
                var dos = new DataOutputStream(new BufferedOutputStream(fos))) {
            List<Map.Entry<String, Integer>> entries = new ArrayList<>(ordinalMap.entrySet());
            entries.sort(Map.Entry.comparingByValue());
            dos.writeInt(dimension);
            dos.writeInt(entries.size());
            for (var entry : entries) {
                dos.writeUTF(entry.getKey());
                dos.writeInt(entry.getValue());
            }
            for (VectorFloat<?> v : vectors) {
                if (v == null) continue;
                for (int i = 0; i < dimension; i++) dos.writeFloat(v.get(i));
            }
            dos.flush();
            fos.getChannel().force(true);
        }
    }

    private void writeMetadataFile(Path target) throws IOException {
        try (var fos = new FileOutputStream(target.toFile());
                var dos = new DataOutputStream(new BufferedOutputStream(fos))) {
            dos.writeInt(metadataCache.size());
            for (var entry : metadataCache.entrySet()) {
                dos.writeUTF(entry.getKey());
                dos.writeInt(entry.getValue().size());
                for (var me : entry.getValue().entrySet()) {
                    dos.writeUTF(me.getKey());
                    writeObject(dos, me.getValue());
                }
            }
            dos.flush();
            fos.getChannel().force(true);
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
        // 严格校验后整体装入：任一不一致（截断、序号越界/重复、维度不符）都判定损坏，
        // 隔离坏文件并以空库启动等待重建，绝不留下映射与向量条数不一致的半成品状态。
        if (!Files.exists(indexPath)) return;
        Map<String, Integer> loadedOrdinals = new HashMap<>();
        Map<Integer, String> loadedIds = new HashMap<>();
        List<VectorFloat<?>> loadedVectors = new ArrayList<>();
        try (var dis =
                new DataInputStream(
                        new BufferedInputStream(new FileInputStream(indexPath.toFile())))) {
            int fileDim = dis.readInt();
            if (fileDim != dimension) {
                throw new IOException(
                        "维度不匹配: expected=" + dimension + ", actual=" + fileDim);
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
        try (var dis =
                new DataInputStream(
                        new BufferedInputStream(new FileInputStream(metadataPath.toFile())))) {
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
                loadedMetadata.put(id, meta);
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
            default -> null;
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
