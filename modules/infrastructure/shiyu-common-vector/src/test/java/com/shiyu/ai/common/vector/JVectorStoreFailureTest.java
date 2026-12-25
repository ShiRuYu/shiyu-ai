package com.shiyu.ai.common.vector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shiyu.ai.common.vector.api.VectorStoreException;
import com.shiyu.ai.common.vector.config.VectorStoreProperties;
import com.shiyu.ai.common.vector.implementation.JVectorStore;
import com.shiyu.ai.common.vector.model.VectorRecord;
import com.shiyu.ai.common.vector.model.VectorSearchRequest;
import com.shiyu.ai.common.vector.model.VectorSearchType;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * 验证 JVector 失败语义与同目录多实例协调：无命中返回空列表，落盘故障抛 {@link VectorStoreException}
 * 且带 cause，不以静默成功伪装；close 路径不抛异常。另覆盖错误维度打开不移动原索引、
 * metadata/index 成对落盘的崩溃恢复与校验、旧格式兼容、ANN 带过滤补查。
 */
class JVectorStoreFailureTest {

    @TempDir Path tempDir;

    @Test
    void emptyStoreSearchReturnsEmptyListForNoHit() {
        JVectorStore store = new JVectorStore(properties(tempDir.resolve("empty")));
        assertThat(store.search(new float[] {1F, 0F, 0F}, 5)).isEmpty();
        store.close();
    }

    @Test
    void flushFailureThrowsVectorStoreExceptionWithCause() throws Exception {
        // 数据目录位置被普通文件占据，落盘必然失败。
        Path blocked = tempDir.resolve("blocked");
        Files.writeString(blocked, "not a directory");
        JVectorStore store = new JVectorStore(properties(blocked));
        store.upsert(new VectorRecord("a", new float[] {1F, 0F, 0F}, Map.of()));

        assertThatThrownBy(store::flush)
                .isInstanceOf(VectorStoreException.class)
                .isInstanceOf(IllegalStateException.class)
                .hasCauseInstanceOf(java.io.IOException.class);
        // close 不抛，避免阻断调用方其余资源关闭。
        store.close();
    }

    @Test
    void corruptIndexIsQuarantinedAndStoreRebuildsEmpty() throws Exception {
        Path dir = tempDir.resolve("corrupt");
        Files.createDirectories(dir);
        // 截断的索引：声明 2 条但向量数据缺失（模拟进程被杀时写一半）。
        try (var dos =
                new java.io.DataOutputStream(
                        new java.io.FileOutputStream(dir.resolve("hnsw.index").toFile()))) {
            dos.writeInt(3);
            dos.writeInt(2);
            dos.writeUTF("a");
            dos.writeInt(0);
            dos.writeUTF("b");
            dos.writeInt(1);
            dos.writeFloat(1F);
        }
        Files.writeString(dir.resolve("metadata.dat"), "garbage");

        JVectorStore store = new JVectorStore(properties(dir));
        assertThat(store.size()).isZero();
        assertThat(Files.exists(dir.resolve("hnsw.index"))).isFalse();
        try (var files = Files.list(dir)) {
            assertThat(files.map(f -> f.getFileName().toString()))
                    .anyMatch(name -> name.startsWith("hnsw.index.corrupt-"))
                    .anyMatch(name -> name.startsWith("metadata.dat.corrupt-"));
        }
        // 隔离后可正常重建并落盘。
        store.upsert(new VectorRecord("a", new float[] {1F, 0F, 0F}, Map.of("k", "v")));
        store.flush();
        JVectorStore reloaded = new JVectorStore(properties(dir));
        assertThat(reloaded.size()).isEqualTo(1);
        assertThat(reloaded.search(new float[] {1F, 0F, 0F}, 1)).hasSize(1);
    }

    @Test
    void flushLeavesNoTempFilesAndReloadsConsistently() throws Exception {
        Path dir = tempDir.resolve("atomic");
        JVectorStore store = new JVectorStore(properties(dir));
        store.upsert(new VectorRecord("a", new float[] {1F, 0F, 0F}, Map.of()));
        store.upsert(new VectorRecord("b", new float[] {0F, 1F, 0F}, Map.of()));
        store.flush();
        try (var files = Files.list(dir)) {
            assertThat(files.map(f -> f.getFileName().toString()))
                    .containsExactlyInAnyOrder("hnsw.index", "metadata.dat");
        }
        JVectorStore reloaded = new JVectorStore(properties(dir));
        assertThat(reloaded.size()).isEqualTo(2);
        assertThat(reloaded.search(new float[] {0F, 1F, 0F}, 1).get(0).id()).isEqualTo("b");
    }


    @Test
    void concurrentFlushFromTwoInstancesOnSameDirectoryDoesNotCorruptFiles() throws Exception {
        Path dir = tempDir.resolve("shared");
        JVectorStore first = new JVectorStore(properties(dir));
        JVectorStore second = new JVectorStore(properties(dir));
        first.upsert(new VectorRecord("a", new float[] {1F, 0F, 0F}, Map.of()));
        second.upsert(new VectorRecord("b", new float[] {0F, 1F, 0F}, Map.of()));

        // 同目录两实例并发 flush：唯一临时名 + 目录锁保证文件不损坏、不残留临时文件；
        // 内存状态互不可见，后落盘者胜出，重载后恰好是其中一个实例的数据。
        try (var workers = Executors.newFixedThreadPool(2)) {
            CountDownLatch start = new CountDownLatch(1);
            Future<?> firstFlush =
                    workers.submit(
                            () -> {
                                start.await();
                                for (int i = 0; i < 10; i++) {
                                    first.flush();
                                }
                                return null;
                            });
            Future<?> secondFlush =
                    workers.submit(
                            () -> {
                                start.await();
                                for (int i = 0; i < 10; i++) {
                                    second.flush();
                                }
                                return null;
                            });
            start.countDown();
            firstFlush.get(30, TimeUnit.SECONDS);
            secondFlush.get(30, TimeUnit.SECONDS);
        }

        try (var files = Files.list(dir)) {
            assertThat(files.map(f -> f.getFileName().toString()))
                    .containsExactlyInAnyOrder("hnsw.index", "metadata.dat");
        }
        JVectorStore reloaded = new JVectorStore(properties(dir));
        assertThat(reloaded.size()).isEqualTo(1);
        assertThat(reloaded.search(new float[] {1F, 0F, 0F}, 5))
                .extracting(VectorRecord::id)
                .hasSize(1)
                .allMatch(id -> id.equals("a") || id.equals("b"));
    }

    @Test
    void wrongDimensionOpenThrowsAndLeavesIndexUntouched() throws Exception {
        Path dir = tempDir.resolve("dimension");
        JVectorStore store = new JVectorStore(properties(dir));
        store.upsert(new VectorRecord("a", new float[] {1F, 0F, 0F}, Map.of("k", "v")));
        store.flush();
        byte[] indexBefore = Files.readAllBytes(dir.resolve("hnsw.index"));
        byte[] metadataBefore = Files.readAllBytes(dir.resolve("metadata.dat"));

        // 错误维度打开：抛错且原文件不移动、不隔离、不改写。
        assertThatThrownBy(() -> new JVectorStore(properties(dir, 2)))
                .isInstanceOf(VectorStoreException.class)
                .hasMessageContaining("dimension mismatch")
                .hasMessageContaining("expected=2")
                .hasMessageContaining("actual=3");
        assertThat(Files.readAllBytes(dir.resolve("hnsw.index"))).isEqualTo(indexBefore);
        assertThat(Files.readAllBytes(dir.resolve("metadata.dat"))).isEqualTo(metadataBefore);
        try (var files = Files.list(dir)) {
            assertThat(files.map(f -> f.getFileName().toString()))
                    .containsExactlyInAnyOrder("hnsw.index", "metadata.dat");
        }
        // 以正确维度重开数据完好。
        JVectorStore reopened = new JVectorStore(properties(dir));
        assertThat(reopened.size()).isEqualTo(1);
        assertThat(reopened.search(new float[] {1F, 0F, 0F}, 1).get(0).metadata())
                .containsEntry("k", "v");
    }

    @Test
    void crashBetweenPairRenamesRollsForwardOnLoad() throws Exception {
        Path dir = tempDir.resolve("pair-crash");
        JVectorStore store = new JVectorStore(properties(dir));
        store.upsert(new VectorRecord("a", new float[] {1F, 0F, 0F}, Map.of("gen", "old")));
        store.flush();
        Path oldIndex = tempDir.resolve("old-hnsw.index");
        Files.copy(dir.resolve("hnsw.index"), oldIndex);

        store.upsert(new VectorRecord("a", new float[] {0F, 1F, 0F}, Map.of("gen", "new")));
        store.upsert(new VectorRecord("b", new float[] {0F, 0F, 1F}, Map.of("gen", "new")));
        store.flush();
        // 模拟崩溃在两次 rename 之间：metadata 已是新代际、index 还是旧代际，
        // 同代际 index 临时文件尚存。加载应 roll-forward 补齐新的一对。
        Path indexTmp = dir.resolve("hnsw.index.crash-simulated.tmp");
        Files.copy(dir.resolve("hnsw.index"), indexTmp);
        Files.copy(oldIndex, dir.resolve("hnsw.index"), StandardCopyOption.REPLACE_EXISTING);

        JVectorStore recovered = new JVectorStore(properties(dir));
        assertThat(recovered.size()).isEqualTo(2);
        assertThat(Files.exists(indexTmp)).isFalse();
        assertThat(
                        recovered
                                .search(
                                        VectorSearchRequest.builder()
                                                .queryVector(new float[] {0F, 1F, 0F})
                                                .topK(2)
                                                .filter(Map.of("gen", "new"))
                                                .searchType(VectorSearchType.EXACT)
                                                .build())
                                .stream()
                                .map(VectorRecord::id)
                                .toList())
                .containsExactlyInAnyOrder("a", "b");
    }

    @Test
    void unrecoverablePairMismatchIsQuarantinedNotMixed() throws Exception {
        Path dir = tempDir.resolve("pair-mismatch");
        JVectorStore store = new JVectorStore(properties(dir));
        store.upsert(new VectorRecord("a", new float[] {1F, 0F, 0F}, Map.of("gen", "old")));
        store.flush();
        Path oldIndex = tempDir.resolve("mismatch-old-hnsw.index");
        Files.copy(dir.resolve("hnsw.index"), oldIndex);
        store.upsert(new VectorRecord("a", new float[] {0F, 1F, 0F}, Map.of("gen", "new")));
        store.flush();
        // 新 metadata + 旧 index 且无同代际临时文件：整体隔离，不混用跨代一对。
        Files.copy(oldIndex, dir.resolve("hnsw.index"), StandardCopyOption.REPLACE_EXISTING);

        JVectorStore reopened = new JVectorStore(properties(dir));
        assertThat(reopened.size()).isZero();
        assertThat(Files.exists(dir.resolve("hnsw.index"))).isFalse();
        assertThat(Files.exists(dir.resolve("metadata.dat"))).isFalse();
        try (var files = Files.list(dir)) {
            assertThat(files.map(f -> f.getFileName().toString()))
                    .anyMatch(name -> name.startsWith("hnsw.index.corrupt-"))
                    .anyMatch(name -> name.startsWith("metadata.dat.corrupt-"));
        }
    }

    @Test
    void legacyPairWithoutTrailerStillLoadsAndUpgradesOnFlush() throws Exception {
        Path dir = tempDir.resolve("legacy");
        Files.createDirectories(dir);
        // 旧格式：无尾部校验区。index = 维度 + 条数 + (id, 序号) + 向量；
        // metadata = 条数 + (id, 字段数, (键, 类型1=String, 值))。
        try (var dos =
                new java.io.DataOutputStream(
                        new java.io.FileOutputStream(dir.resolve("hnsw.index").toFile()))) {
            dos.writeInt(3);
            dos.writeInt(1);
            dos.writeUTF("a");
            dos.writeInt(0);
            dos.writeFloat(1F);
            dos.writeFloat(0F);
            dos.writeFloat(0F);
        }
        try (var dos =
                new java.io.DataOutputStream(
                        new java.io.FileOutputStream(dir.resolve("metadata.dat").toFile()))) {
            dos.writeInt(1);
            dos.writeUTF("a");
            dos.writeInt(1);
            dos.writeUTF("k");
            dos.writeByte(1);
            dos.writeUTF("v");
        }

        JVectorStore store = new JVectorStore(properties(dir));
        assertThat(store.size()).isEqualTo(1);
        assertThat(store.search(new float[] {1F, 0F, 0F}, 1).get(0).metadata())
                .containsEntry("k", "v");
        store.flush();
        JVectorStore reopened = new JVectorStore(properties(dir));
        assertThat(reopened.size()).isEqualTo(1);
        assertThat(reopened.search(new float[] {1F, 0F, 0F}, 1).get(0).metadata())
                .containsEntry("k", "v");
    }

    @Test
    void corruptMetadataPayloadIsQuarantinedButVectorsSurvive() throws Exception {
        Path dir = tempDir.resolve("metadata-crc");
        JVectorStore store = new JVectorStore(properties(dir));
        store.upsert(new VectorRecord("a", new float[] {1F, 0F, 0F}, Map.of("k", "v")));
        store.flush();
        // 篡改 metadata 载荷一字节（不动尾部校验区）：CRC 校验应发现并只隔离 metadata。
        Path metadata = dir.resolve("metadata.dat");
        byte[] bytes = Files.readAllBytes(metadata);
        bytes[6] ^= 0x01;
        Files.write(metadata, bytes);

        JVectorStore reopened = new JVectorStore(properties(dir));
        assertThat(reopened.size()).isEqualTo(1);
        assertThat(Files.exists(dir.resolve("hnsw.index"))).isTrue();
        assertThat(Files.exists(metadata)).isFalse();
        assertThat(reopened.search(new float[] {1F, 0F, 0F}, 1).get(0).metadata())
                .doesNotContainKey("k");
    }

    @Test
    void annSearchWithFilterExpandsCandidatesUntilTopK() {
        Path dir = tempDir.resolve("ann-filter");
        JVectorStore store = new JVectorStore(properties(dir, 2));
        // 60 条与查询最接近的记录都不匹配过滤条件，5 条匹配的在更远处：
        // ANN 首轮候选凑不满 topK 时必须扩大候选补查，不能丢召回。
        for (int i = 0; i < 60; i++) {
            double angle = Math.toRadians(1 + i * 0.1);
            store.upsert(
                    new VectorRecord(
                            "near-" + i,
                            new float[] {(float) Math.cos(angle), (float) Math.sin(angle)},
                            Map.of("group", "other")));
        }
        List<String> matchingIds = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) {
            double angle = Math.toRadians(30 + i * 10);
            String id = "match-" + i;
            matchingIds.add(id);
            store.upsert(
                    new VectorRecord(
                            id,
                            new float[] {(float) Math.cos(angle), (float) Math.sin(angle)},
                            Map.of("group", "wanted")));
        }

        List<VectorRecord> results =
                store.search(
                        VectorSearchRequest.builder()
                                .queryVector(new float[] {1F, 0F})
                                .topK(5)
                                .filter(Map.of("group", "wanted"))
                                .searchType(VectorSearchType.ANN)
                                .build());
        assertThat(results.stream().map(VectorRecord::id).toList())
                .containsExactlyElementsOf(matchingIds);
    }

    private VectorStoreProperties properties(Path dataDir) {
        return properties(dataDir, 3);
    }

    private VectorStoreProperties properties(Path dataDir, int dimension) {
        VectorStoreProperties properties = new VectorStoreProperties();
        properties.setType("jvector");
        properties.setDimension(dimension);
        properties.setDataDir(dataDir.toString());
        return properties;
    }
}
