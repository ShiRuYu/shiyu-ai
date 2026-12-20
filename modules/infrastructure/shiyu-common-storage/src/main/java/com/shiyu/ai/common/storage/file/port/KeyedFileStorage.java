package com.shiyu.ai.common.storage.file.port;

import com.shiyu.ai.common.storage.api.FileStorage;
import com.shiyu.ai.common.storage.api.StoredFile;

import java.io.IOException;
import java.io.InputStream;

/**
 * 支持指定键写入的文件存储后端：迁移/合并分片等场景需把内容写到预定 key，而非随机生成。
 */
public interface KeyedFileStorage extends FileStorage {

    /**
     * 把内容写入指定 key（同键已存在则覆盖）。
     *
     * @param key 目标存储键
     * @param originalName 原始文件名
     *
     * @param contentType MIME 类型
     * @param size 内容字节数
     *
     * @param inputStream 内容流，由调用方关闭
     * @return 已存文件信息
     */
    StoredFile uploadAtKey(
            String key, String originalName, String contentType, long size, InputStream inputStream)
            throws IOException;
}
