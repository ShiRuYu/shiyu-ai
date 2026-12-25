package com.shiyu.ai.common.vector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shiyu.ai.common.vector.api.VectorStoreException;
import com.shiyu.ai.common.vector.config.VectorStoreProperties;
import com.shiyu.ai.common.vector.implementation.JVectorStore;
import com.shiyu.ai.common.vector.model.VectorRecord;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * 验证 JVector 失败语义与同目录多实例协调：无命中返回空列表，落盘故障抛 {@link VectorStoreException}
 * 且带 cause，不以静默成功伪装；close 路径不抛异常。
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

    private VectorStoreProperties properties(Path dataDir) {
        VectorStoreProperties properties = new VectorStoreProperties();
        properties.setType("jvector");
        properties.setDimension(3);
        properties.setDataDir(dataDir.toString());
        return properties;
    }
}
