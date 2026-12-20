package com.shiyu.ai.common.storage.file.adapter;
import com.shiyu.ai.common.storage.file.service.FileStorageManager;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;

/**
 * ObjectStorage 适配器：把对象存储契约转发给 FileStorageManager，StoredFile/StorageObject 与 StoredObject/ReadableObject 字段一一映射。
 */
@Component
@RequiredArgsConstructor
public class FileStorageObjectStorage implements ObjectStorage {

    /**
     * 文件存储管理器，实际执行上传/打开/删除。
     */
    private final FileStorageManager storageManager;

    /**
     * 经管理器上传并映射为 StoredObject（provider 取文件 storageType）。
     *
     * @param namespace 命名空间
     * @param originalName 原始文件名
     *
     * @param contentType MIME 类型
     * @param size 内容字节数
     *
     * @param inputStream 内容流
     * @return 已存对象信息
     */
    @Override
    public StoredObject put(
            String namespace,
            String originalName,
            String contentType,
            long size,
            InputStream inputStream)
            throws IOException {
        StoredFile file =
                storageManager.upload(namespace, originalName, contentType, size, inputStream);
        return new StoredObject(
                file.key(), file.name(), file.contentType(), file.size(), file.storageType());
    }

    /**
     * 经管理器打开对象并映射为 ReadableObject，调用方须关闭。
     *
     * @param objectKey 对象键
     * @return 可读对象
     */
    @Override
    public ReadableObject open(String objectKey) throws IOException {
        StorageObject object = storageManager.open(objectKey);
        return new ReadableObject(
                object.inputStream(), object.name(), object.contentType(), object.size());
    }

    /**
     * 经管理器删除对象。
     *
     * @param objectKey 对象键
     */
    @Override
    public void delete(String objectKey) throws IOException {
        storageManager.delete(objectKey);
    }
}
