package com.shiyu.ai.common.storage.api;

import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * 文件存储后端契约：按 namespace 隔离上传、列举、打开与删除文件；实现可为本地磁盘或 S3 兼容对象存储，key 为后端生成的存储键。
 */
public interface FileStorage {

    /**
     * 把输入流内容写入 namespace 下的新存储键，不覆盖同名文件。
     *
     * @param namespace 命名空间（如租户/业务域），决定存储前缀
     *
     * @param originalName 原始文件名，仅作元数据与扩展名来源
     * @param contentType MIME 类型
     *
     * @param size 内容字节数
     * @param inputStream 内容流，由调用方负责关闭
     *
     * @return 已存文件信息，含生成的 key
     */
    StoredFile upload(
            String namespace,
            String originalName,
            String contentType,
            long size,
            InputStream inputStream)
            throws IOException;

    /**
     * 列举 namespace 下的全部已存文件。
     *
     * @param namespace 命名空间
     *
     * @return 文件列表；namespace 不存在或为空时返回空列表
     */
    List<StoredFile> list(String namespace) throws IOException;

    /**
     * 按存储键打开文件内容流，调用方须关闭返回对象。
     *
     * @param key 上传时生成的存储键
     *
     * @return 可读文件对象（含内容流与元数据）
     */
    StorageObject open(String key) throws IOException;

    /**
     * 按存储键删除文件；键不存在时的行为由实现决定（通常静默）。
     *
     * @param key 存储键
     */
    void delete(String key) throws IOException;
}
