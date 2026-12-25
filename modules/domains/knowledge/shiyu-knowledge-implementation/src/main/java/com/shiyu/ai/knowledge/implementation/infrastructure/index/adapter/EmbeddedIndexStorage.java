package com.shiyu.ai.knowledge.implementation.infrastructure.index.adapter;

import com.shiyu.ai.knowledge.implementation.infrastructure.index.adapter.EmbeddedIndexRegistry.IndexKey;

import com.github.benmanes.caffeine.cache.Cache;
import com.shiyu.ai.common.foundation.cache.CacheFactory;
import com.github.benmanes.caffeine.cache.RemovalListener;
import com.shiyu.ai.common.vector.api.VectorStore;
import com.shiyu.ai.common.vector.api.VectorStoreProvider;
import com.shiyu.ai.common.vector.model.VectorRecord;
import com.shiyu.ai.common.vector.model.VectorStoreOptions;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeChunkBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO;

import lombok.extern.slf4j.Slf4j;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.cn.smart.SmartChineseAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.LongPoint;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.index.IndexNotFoundException;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.function.BooleanSupplier;

/**
 * 嵌入式索引的磁盘存储层：版本目录为 {@code <indexRoot>/<租户>/<空间>/<版本>/{lucene,vector}}，
 * 重建先写 {@code .staging/<隔离版本>} 暂存目录。Lucene 侧用 SmartChineseAnalyzer 索引标题与
 * 正文（另存 chunkId/documentId）；向量侧经 {@code VectorStoreProvider} 按命名空间
 * {@code knowledge/<租户>/<空间>/<版本>/attempt/<暂存版本>} 写入，并以 manifest.properties 记录
 * provider、维度与命名空间，打开时 provider 不一致则报错要求重建。已打开的索引句柄按
 * （租户，空间，版本）缓存、空闲过期自动关闭；清理旧版本时保留当前版与有限个回滚版，
 * 清理废弃暂存时用文件锁与租约校验避免误删正在重建的目录。
 */
@Slf4j
final class EmbeddedIndexStorage {
    /**
     * 向量目录内清单文件名，记录 provider、维度与命名空间。
     */
    private static final String VECTOR_MANIFEST = "manifest.properties";
    /**
     * 向量存储提供者：打开、写入与丢弃各版本的向量命名空间。
     */
    private final VectorStoreProvider vectorStoreProvider;
    /**
     * 索引根目录：数据目录下的 {@code index} 子目录，其下按租户/空间/版本分层。
     */
    private final Path indexRoot;
    /**
     * 清理旧版本时在当前版之外额外保留的回滚版本个数（负数按 0 处理）。
     */
    private final int rollbackVersions;
    /**
     * 已打开索引句柄的缓存：空闲过期或失效时关闭其中的 Lucene 与向量资源。
     */
    private final Cache<IndexKey, IndexHandle> handles;

    EmbeddedIndexStorage(
            VectorStoreProvider vectorStoreProvider,
            String dataDir,
            long idleMinutes,
            int rollbackVersions) {
        this.vectorStoreProvider = vectorStoreProvider;
        this.indexRoot = Path.of(resolveAppHome(dataDir), "index");
        this.rollbackVersions = Math.max(0, rollbackVersions);
        this.handles =
                CacheFactory.<IndexKey, IndexHandle>newCache(
                        "knowledge.index-handles",
                        builder ->
                                builder.expireAfterAccess(
                                                Duration.ofMinutes(Math.max(1, idleMinutes)))
                                        // 覆盖工厂默认移除监听：句柄移除必须同步关闭资源。
                                        .removalListener(
                                                (RemovalListener<IndexKey, IndexHandle>)
                                                        (key, handle, cause) -> close(handle)));
    }

    Path path(Long tenantId, Long spaceId, Long version) {
        return indexRoot
                .resolve(String.valueOf(tenantId))
                .resolve(String.valueOf(spaceId))
                .resolve(String.valueOf(version));
    }

    Path stagingPath(Long tenantId, Long spaceId, Long fencingVersion) {
        return indexRoot
                .resolve(String.valueOf(tenantId))
                .resolve(String.valueOf(spaceId))
                .resolve(".staging")
                .resolve(String.valueOf(fencingVersion));
    }

    Path stagingLockPath(Long tenantId, Long spaceId, Long fencingVersion) {
        return indexRoot
                .resolve(String.valueOf(tenantId))
                .resolve(String.valueOf(spaceId))
                .resolve(".staging")
                .resolve(".locks")
                .resolve(fencingVersion + ".lock");
    }

    void invalidate(IndexKey key) {
        handles.invalidate(key);
    }

    void buildLucene(
            Path directoryPath,
            List<KnowledgeChunkBO> chunks,
            Map<Long, KnowledgeDocumentBO> documents)
            throws IOException {
        buildLucene(directoryPath, chunks, documents, () -> true);
    }

    void buildLucene(
            Path directoryPath,
            List<KnowledgeChunkBO> chunks,
            Map<Long, KnowledgeDocumentBO> documents,
            BooleanSupplier leaseIsCurrent)
            throws IOException {
        Files.createDirectories(directoryPath);
        try (Directory directory = FSDirectory.open(directoryPath);
                Analyzer analyzer = new SmartChineseAnalyzer();
                IndexWriter writer =
                        new IndexWriter(
                                directory,
                                new IndexWriterConfig(analyzer)
                                        .setOpenMode(IndexWriterConfig.OpenMode.CREATE))) {
            for (KnowledgeChunkBO chunk : chunks) {
                ensureLeaseCurrent(leaseIsCurrent);
                KnowledgeDocumentBO source = documents.get(chunk.getDocumentId());
                Document document = new Document();
                document.add(
                        new StringField("chunkId", String.valueOf(chunk.getId()), Field.Store.YES));
                document.add(
                        new StringField(
                                "documentId",
                                String.valueOf(chunk.getDocumentId()),
                                Field.Store.YES));
                document.add(new LongPoint("documentIdPoint", chunk.getDocumentId()));
                document.add(
                        new TextField(
                                "title", source == null ? "" : source.getTitle(), Field.Store.YES));
                document.add(new TextField("content", chunk.getContent(), Field.Store.YES));
                writer.addDocument(document);
            }
            ensureLeaseCurrent(leaseIsCurrent);
            writer.commit();
        }
    }

    void buildVector(
            Path directoryPath,
            Long tenantId,
            Long spaceId,
            long version,
            List<KnowledgeChunkBO> chunks,
            long stagingVersion)
            throws IOException {
        buildVector(directoryPath, tenantId, spaceId, version, chunks, stagingVersion, () -> true);
    }

    void buildVector(
            Path directoryPath,
            Long tenantId,
            Long spaceId,
            long version,
            List<KnowledgeChunkBO> chunks,
            long stagingVersion,
            BooleanSupplier leaseIsCurrent)
            throws IOException {
        int dimension =
                chunks.stream()
                        .map(KnowledgeChunkBO::getEmbeddingDimension)
                        .filter(value -> value != null && value > 0)
                        .findFirst()
                        .orElse(512);
        Files.createDirectories(directoryPath);
        String namespace =
                "knowledge/" + tenantId + "/" + spaceId + "/" + version + "/attempt/" + stagingVersion;
        VectorStoreOptions stagingOptions =
                vectorOptions(namespace, dimension, directoryPath);
        writeVectorManifest(directoryPath, dimension, namespace);
        try (VectorStore store = vectorStoreProvider.open(stagingOptions)) {
            for (KnowledgeChunkBO chunk : chunks) {
                ensureLeaseCurrent(leaseIsCurrent);
                if (chunk.getEmbeddingBinary() != null) {
                    store.upsert(
                            new VectorRecord(
                                    String.valueOf(chunk.getId()),
                                    fromBytes(chunk.getEmbeddingBinary()),
                                    Map.of("documentId", chunk.getDocumentId())));
                }
            }
            store.flush();
            writeVectorManifest(directoryPath, dimension, namespace);
        } catch (IOException | RuntimeException exception) {
            vectorStoreProvider.drop(stagingOptions);
            throw exception;
        }
    }

    IndexHandle handle(IndexKey key) {
        try {
            return handles.get(key, this::open);
        } catch (RuntimeException exception) {
            throw new com.shiyu.ai.common.foundation.exception.ServiceException(
                    "索引版本不可用: tenantId="
                            + key.tenantId()
                            + ", spaceId="
                            + key.spaceId()
                            + ", version="
                            + key.version(),
                    exception);
        }
    }

    private IndexHandle open(IndexKey key) {
        Directory directory = null;
        DirectoryReader reader = null;
        Analyzer analyzer = null;
        VectorStore vectorStore = null;
        try {
            Path versionPath = path(key.tenantId(), key.spaceId(), key.version());
            analyzer = new SmartChineseAnalyzer();
            try {
                directory = FSDirectory.open(versionPath.resolve("lucene"));
                reader = DirectoryReader.open(directory);
            } catch (IndexNotFoundException | NoSuchFileException missing) {
                // 部署重建可能丢失索引文件：以空全文索引打开，向量路照常可用，
                // 检索降级为空/仅向量并提示重建，不整链失败。
                log.warn(
                        "Lucene 索引缺失，降级为空全文索引: tenantId={}, spaceId={}, version={}，请重建索引",
                        key.tenantId(),
                        key.spaceId(),
                        key.version(),
                        missing);
                closeQuietly(directory);
                directory = new ByteBuffersDirectory();
                try (IndexWriter writer =
                        new IndexWriter(
                                directory,
                                new IndexWriterConfig(analyzer)
                                        .setOpenMode(IndexWriterConfig.OpenMode.CREATE))) {
                    writer.commit();
                }
                reader = DirectoryReader.open(directory);
            }
            Path vectorPath = versionPath.resolve("vector");
            if (!Files.exists(vectorPath.resolve(VECTOR_MANIFEST))) {
                log.warn(
                        "向量索引清单缺失，降级为空向量索引: tenantId={}, spaceId={}, version={}，请重建索引",
                        key.tenantId(),
                        key.spaceId(),
                        key.version());
                vectorStore = emptyVectorStore();
            } else {
                VectorManifest manifest = readVectorManifest(vectorPath);
                if (!vectorStoreProvider.type().equalsIgnoreCase(manifest.provider())) {
                    throw new IllegalStateException(
                            "Vector provider changed from "
                                    + manifest.provider()
                                    + " to "
                                    + vectorStoreProvider.type()
                                    + "; rebuild the space index");
                }
                vectorStore =
                        vectorStoreProvider.open(
                                vectorOptions(
                                        manifest.namespace(),
                                        manifest.dimension(),
                                        vectorPath));
            }
            return new IndexHandle(
                    directory, reader, new IndexSearcher(reader), analyzer, vectorStore);
        } catch (Exception exception) {
            closeQuietly(vectorStore);
            closeQuietly(reader);
            closeQuietly(directory);
            closeQuietly(analyzer);
            throw new IllegalStateException(exception);
        }
    }

    /** 索引文件缺失时的空向量存储：检索恒空，写入直接拒绝，避免误以为已落盘。 */
    private static VectorStore emptyVectorStore() {
        return new VectorStore() {
            @Override
            public String type() {
                return "empty-missing-index";
            }

            @Override
            public void upsert(VectorRecord record) {
                throw new IllegalStateException("向量索引缺失，请先重建索引");
            }

            @Override
            public List<VectorRecord> search(float[] queryVector, int topK) {
                return List.of();
            }

            @Override
            public int count(Map<String, Object> filter) {
                return 0;
            }

            @Override
            public void delete(String id) {}

            @Override
            public void close() {}
        };
    }

    void cleanupAbandonedStaging(Long tenantId, Long spaceId, long activeFencingVersion) {
        cleanupAbandonedStaging(tenantId, spaceId, activeFencingVersion, () -> true);
    }

    void cleanupAbandonedStaging(
            Long tenantId,
            Long spaceId,
            long activeFencingVersion,
            BooleanSupplier leaseIsCurrent) {
        Path stagingRoot =
                indexRoot.resolve(String.valueOf(tenantId))
                        .resolve(String.valueOf(spaceId))
                        .resolve(".staging");
        if (!Files.isDirectory(stagingRoot)) return;
        try (var paths = Files.list(stagingRoot)) {
            paths.filter(Files::isDirectory)
                    .forEach(
                            stagingPath -> {
                                Long fencingVersion = parseVersion(stagingPath.getFileName().toString());
                                if (fencingVersion == null || fencingVersion >= activeFencingVersion) return;
                                Path stagingLockPath = stagingLockPath(tenantId, spaceId, fencingVersion);
                                try {
                                    Files.createDirectories(stagingLockPath.getParent());
                                    try (FileChannel channel =
                                                    FileChannel.open(
                                                            stagingLockPath,
                                                            StandardOpenOption.CREATE,
                                                            StandardOpenOption.WRITE)) {
                                        var lock = channel.tryLock();
                                        if (lock == null) return;
                                        try (lock) {
                                            ensureLeaseCurrent(leaseIsCurrent);
                                            Path vectorPath = stagingPath.resolve("vector");
                                            if (dropVectorStore(
                                                    tenantId, spaceId, fencingVersion, vectorPath)) {
                                                deleteTree(stagingPath);
                                            }
                                        }
                                    }
                                } catch (java.nio.channels.OverlappingFileLockException inUse) {
                                    // 同 JVM 内已有线程持有该 staging 锁，跳过本轮清理即可。
                                    log.debug(
                                            "Abandoned staging index locked in-process, skip"
                                                    + " cleanup: tenantId={}, spaceId={}, version={}",
                                            tenantId,
                                            spaceId,
                                            fencingVersion);
                                    return;
                                } catch (IOException exception) {
                                    log.debug("Unable to lock abandoned staging index", exception);
                                } catch (RuntimeException leaseLost) {
                                    // 多为租约失效拒绝继续清理；其余运行时故障也不能静默吞掉。
                                    log.warn(
                                            "Abandoned staging index cleanup aborted: tenantId={},"
                                                    + " spaceId={}, version={}",
                                            tenantId,
                                            spaceId,
                                            fencingVersion,
                                            leaseLost);
                                    return;
                                }
                            });
        } catch (IOException exception) {
            log.warn(
                    "Failed to clean abandoned staging indexes: tenantId={}, spaceId={}",
                    tenantId,
                    spaceId,
                    exception);
        }
        try (var remaining = Files.list(stagingRoot)) {
            if (remaining.findAny().isEmpty()) Files.deleteIfExists(stagingRoot);
        } catch (IOException exception) {
            log.debug("Unable to remove empty index staging directory", exception);
        }
    }

    void cleanupOldVersions(Long tenantId, Long spaceId, long activeVersion) {
        Path spaceRoot =
                indexRoot.resolve(String.valueOf(tenantId)).resolve(String.valueOf(spaceId));
        if (!Files.isDirectory(spaceRoot)) return;
        java.util.Set<Long> keep = new java.util.LinkedHashSet<>();
        keep.add(activeVersion);
        try (var versions = Files.list(spaceRoot)) {
            List<Long> previousVersions =
                    versions.filter(Files::isDirectory)
                            .map(path -> parseVersion(path.getFileName().toString()))
                            .filter(Objects::nonNull)
                            .filter(version -> version < activeVersion)
                            .sorted(Comparator.reverseOrder())
                            .limit(rollbackVersions)
                            .toList();
            keep.addAll(previousVersions);
            try (var paths = Files.list(spaceRoot)) {
                paths.filter(Files::isDirectory)
                        .forEach(
                                versionPath -> {
                                    Long version =
                                            parseVersion(versionPath.getFileName().toString());
                                    if (version != null && !keep.contains(version)) {
                                        handles.invalidate(
                                                new IndexKey(tenantId, spaceId, version));
                                        if (dropVectorStore(
                                                tenantId,
                                                spaceId,
                                                version,
                                                versionPath.resolve("vector"))) {
                                            deleteTree(versionPath);
                                        }
                                    }
                                });
            }
        } catch (IOException exception) {
            log.warn(
                    "Failed to clean old embedded indexes: tenantId={}, spaceId={},"
                            + " activeVersion={}",
                    tenantId,
                    spaceId,
                    activeVersion,
                    exception);
        }
    }

    void deleteTree(Path root) {
        if (root == null || !Files.exists(root)) return;
        try (var paths = Files.walk(root)) {
            paths.sorted(Comparator.reverseOrder())
                    .forEach(
                            path -> {
                                try {
                                    Files.deleteIfExists(path);
                                } catch (IOException exception) {
                                    log.debug("Unable to delete old index path", exception);
                                }
                            });
        } catch (IOException exception) {
            log.debug("Unable to enumerate old index path", exception);
        }
    }

    void writeVectorManifest(Path vectorPath, int dimension, String namespace) throws IOException {
        Properties properties = new Properties();
        properties.setProperty("provider", vectorStoreProvider.type());
        properties.setProperty("dimension", String.valueOf(dimension));
        properties.setProperty("namespace", namespace);
        try (var output = Files.newOutputStream(vectorPath.resolve(VECTOR_MANIFEST))) {
            properties.store(output, "Shiyu vector index manifest");
        }
    }

    VectorManifest readVectorManifest(Path vectorPath) throws IOException {
        Path manifestPath = vectorPath.resolve(VECTOR_MANIFEST);
        if (!Files.exists(manifestPath))
            throw new IOException("Vector index manifest is missing: " + manifestPath);
        Properties properties = new Properties();
        try (var input = Files.newInputStream(manifestPath)) {
            properties.load(input);
        }
        String provider = properties.getProperty("provider");
        String namespace = properties.getProperty("namespace");
        int dimension;
        try {
            dimension = Integer.parseInt(properties.getProperty("dimension", "0"));
        } catch (NumberFormatException exception) {
            throw new IOException("Invalid vector dimension in " + manifestPath, exception);
        }
        if (provider == null || provider.isBlank() || dimension <= 0)
            throw new IOException("Invalid vector index manifest: " + manifestPath);
        if (namespace == null || namespace.isBlank()) {
            Path versionPath = vectorPath.getParent();
            Path spacePath = versionPath.getParent();
            namespace =
                    "knowledge/" + spacePath.getParent().getFileName()
                            + "/" + spacePath.getFileName()
                            + "/" + versionPath.getFileName();
        }
        return new VectorManifest(provider, dimension, namespace);
    }

    boolean dropVectorStore(Long tenantId, Long spaceId, long version, Path vectorPath) {
        if (vectorPath == null || !Files.exists(vectorPath.resolve(VECTOR_MANIFEST))) return true;
        try {
            VectorManifest manifest = readVectorManifest(vectorPath);
            vectorStoreProvider.drop(
                    vectorOptions(manifest.namespace(), manifest.dimension(), vectorPath));
            return true;
        } catch (IOException | RuntimeException exception) {
            log.warn(
                    "Unable to drop old index vector namespace: tenantId={}, spaceId={},"
                            + " version={}",
                    tenantId,
                    spaceId,
                    version,
                    exception);
            return false;
        }
    }

    VectorStoreOptions vectorOptions(String namespace, int dimension, Path directoryPath) {
        return VectorStoreOptions.of(namespace, dimension, directoryPath.toString());
    }


    float[] fromBytes(byte[] bytes) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        float[] vector = new float[bytes.length / Float.BYTES];
        for (int i = 0; i < vector.length; i++) vector[i] = buffer.getFloat();
        return vector;
    }

    /** 目录名解析为索引版本号；非数字目录（临时/外部文件）返回 null 跳过，不算故障。 */
    Long parseVersion(String value) {
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException notAVersionDirectory) {
            return null;
        }
    }

    String resolveAppHome(String value) {
        return value.replace("${app.home}", System.getProperty("app.home", "."));
    }

    void closeQuietly(AutoCloseable resource) {
        if (resource == null) return;
        try {
            resource.close();
        } catch (Exception exception) {
            log.debug("Unable to close partially opened index resource", exception);
        }
    }

    void closeAll() {
        // Caffeine 的移除通知可能异步调度；先同步关闭现有句柄，避免关闭时与目录清理竞态。
        handles.asMap().values().forEach(this::close);
        handles.invalidateAll();
        handles.cleanUp();
    }

    private static void ensureLeaseCurrent(BooleanSupplier leaseIsCurrent) {
        if (!leaseIsCurrent.getAsBoolean()) {
            throw new IllegalStateException("Index rebuild lease was lost");
        }
    }

    private void close(IndexHandle handle) {
        if (handle == null) return;
        try {
            handle.vectorStore().close();
            handle.reader().close();
            handle.directory().close();
            handle.analyzer().close();
        } catch (IOException exception) {
            log.warn("Failed to close embedded index", exception);
        }
    }

    /**
     * 向量清单：写入时所用 provider 类型、向量维度与命名空间，打开/丢弃时据此校验与定位。
     */
    record VectorManifest(String provider, int dimension, String namespace) {}

    /**
     * 一个已打开版本的索引句柄：Lucene 目录、读取器、检索器、中文分析器与向量存储，关闭时一并释放。
     */
    record IndexHandle(
            Directory directory,
            DirectoryReader reader,
            IndexSearcher searcher,
            Analyzer analyzer,
            VectorStore vectorStore) {}
}
