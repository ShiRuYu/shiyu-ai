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

/**
 * 验证 JVector 失败语义：无命中返回空列表，落盘故障抛 {@link VectorStoreException}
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

    private VectorStoreProperties properties(Path dataDir) {
        VectorStoreProperties properties = new VectorStoreProperties();
        properties.setType("jvector");
        properties.setDimension(3);
        properties.setDataDir(dataDir.toString());
        return properties;
    }
}
