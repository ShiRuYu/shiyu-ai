package com.shiyu.ai.common.storage.file.port;

import com.shiyu.ai.common.storage.api.StorageObject;
import com.shiyu.ai.common.storage.api.StoredFile;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;

/**
 * 文件存储后端契约：按 namespace 隔离上传、列举、打开与删除文件，并支持指定键写入（迁移/合并分片等场景把内容写到预定 key，而非随机生成）；实现可为本地磁盘或 S3 兼容对象存储。
 */
public interface KeyedFileStorage {

    /**
     * 把输入流内容写入 namespace 下的新存储键，不覆盖同名文件。
     *
     * @param namespace 命名空间（如租户/业务域），决定存储前缀
     * @param originalName 原始文件名，仅作元数据与扩展名来源
     * @param contentType MIME 类型
     * @param size 内容字节数
     * @param inputStream 内容流，由调用方负责关闭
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
     * @return 文件列表；namespace 不存在或为空时返回空列表
     */
    List<StoredFile> list(String namespace) throws IOException;

    /**
     * 按存储键打开文件内容流，调用方须关闭返回对象。
     *
     * @param key 上传时生成的存储键
     * @return 可读文件对象（含内容流与元数据）
     */
    StorageObject open(String key) throws IOException;

    /**
     * 按存储键删除文件。删除语义两后端统一为幂等：键不存在视为已删除、静默成功
     * （与 S3 deleteObject 一致），不抛 FileNotFoundException；非法键（穿越/根目录等）仍拒绝。
     *
     * @param key 存储键
     */
    void delete(String key) throws IOException;

    /**
     * 列举后端全部对象（不限 namespace），供无引用对象清理判定；
     * 不含分片临时区与未完成的原子写临时文件。默认以空前缀列举，
     * 本地后端覆盖为全根目录扫描。
     *
     * @return 全部已存文件列表
     */
    default List<StoredFile> listAll() throws IOException {
        return list("");
    }

    /**
     * 删除早于 cutoff 的过期临时文件（如原子写残留），返回删除数；
     * 无临时文件概念的后端（如 S3）默认不做任何事。
     *
     * @param cutoff 修改时间上限（不含）
     * @return 删除的临时文件数
     */
    default int deleteExpiredTempFiles(Instant cutoff) throws IOException {
        return 0;
    }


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
