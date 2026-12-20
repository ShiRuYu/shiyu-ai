package com.shiyu.ai.common.storage.api;

import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import java.io.IOException;
import java.io.InputStream;

/**
 * 对象存储契约（面向调用方的简化面）：写入对象返回 objectKey，之后凭 objectKey 打开或删除；底层可适配本地/S3 文件存储。
 */
public interface ObjectStorage {

    /**
     * 把输入流写入 namespace 下的新对象键。
     *
     * @param namespace 命名空间，决定对象键前缀
     *
     * @param originalName 原始文件名
     * @param contentType MIME 类型
     *
     * @param size 内容字节数
     * @param inputStream 内容流，由调用方负责关闭
     *
     * @return 已存对象信息，含 objectKey 与 provider
     */
    StoredObject put(
            String namespace,
            String originalName,
            String contentType,
            long size,
            InputStream inputStream)
            throws IOException;

    /**
     * 按 objectKey 打开对象内容流，调用方须关闭返回对象。
     *
     * @param objectKey 写入时返回的对象键
     *
     * @return 可读对象（含内容流与元数据）
     */
    ReadableObject open(String objectKey) throws IOException;

    /**
     * 按 objectKey 删除对象。
     *
     * @param objectKey 对象键
     */
    void delete(String objectKey) throws IOException;

    /**
     * 写入结果：objectKey 为后续打开/删除的凭据，provider 标识实际后端（如 local/s3）。
     */
    record StoredObject(
            String objectKey,
            String originalName,
            String contentType,
            long size,
            String provider) {}

    /**
     * 可读对象：inputStream 须由调用方关闭（本记录 close 即关流），其余为原始名、类型与字节数。
     */
    record ReadableObject(
            InputStream inputStream, String originalName, String contentType, long size)
            implements AutoCloseable {
        /**
         * 关闭底层内容流。
         */
        @Override
        public void close() throws IOException {
            inputStream.close();
        }
    }
}
