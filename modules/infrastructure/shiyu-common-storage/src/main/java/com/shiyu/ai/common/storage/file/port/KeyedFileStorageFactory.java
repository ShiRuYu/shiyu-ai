package com.shiyu.ai.common.storage.file.port;

import com.shiyu.ai.common.storage.config.StorageProperties;

/**
 * 外部文件后端工厂端口：默认 storage 模块只自建 local 后端，
 * S3 兼容后端由 shiyu-common-storage-s3 模块实现本端口并注册为 Bean。
 * 供需要按任意目标 type 现场建后端的场景（如存量文件迁移到 s3/minio）
 * 经 ObjectProvider 取用；未引入实现模块时取不到，调用方须明确报错。
 */
public interface KeyedFileStorageFactory {

    /**
     * 按 type 与对应 provider 配置创建外部文件后端。
     *
     * @param type 后端类型（s3/minio/aliyun-oss/tencent-cos）
     * @param provider 该后端的 endpoint/bucket/凭证等配置
     * @return 文件后端（可关闭时调用方负责 close）
     */
    KeyedFileStorage create(String type, StorageProperties.S3Provider provider);
}
