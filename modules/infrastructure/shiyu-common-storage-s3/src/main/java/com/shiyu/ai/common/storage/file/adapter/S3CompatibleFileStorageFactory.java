package com.shiyu.ai.common.storage.file.adapter;

import com.shiyu.ai.common.storage.config.StorageProperties;
import com.shiyu.ai.common.storage.file.port.KeyedFileStorage;

import org.springframework.util.ClassUtils;

/**
 * S3 兼容后端的条件工厂：本模块（shiyu-common-storage-s3）非 optional 引入
 * AWS S3 SDK，仍先做类存在性检查再构造 {@link S3CompatibleFileStorage}，
 * SDK 被排除/残缺时抛带处置办法的 IllegalStateException，而不是让
 * NoClassDefFoundError 从构造深处冒出来。默认 storage 模块只经
 * KeyedFileStorage / KeyedFileStorageFactory 端口引用本实现。
 */
public final class S3CompatibleFileStorageFactory {

    /**
     * SDK 在位探针类：S3 客户端入口，与 runtime-console 的可用性检查用同一类名。
     */
    private static final String S3_CLIENT_CLASS = "software.amazon.awssdk.services.s3.S3Client";

    private S3CompatibleFileStorageFactory() {}

    /**
     * 创建 S3 兼容后端；SDK 缺失或残缺（传递依赖不全）时抛 IllegalStateException 说明缺什么、怎么办。
     *
     * @param type 后端类型（s3/minio/aliyun-oss/tencent-cos）
     * @param provider 该后端的 endpoint/bucket/凭证等配置
     * @return S3 兼容文件存储（可关闭，调用方负责 close）
     */
    public static KeyedFileStorage create(String type, StorageProperties.S3Provider provider) {
        if (!ClassUtils.isPresent(
                S3_CLIENT_CLASS, S3CompatibleFileStorageFactory.class.getClassLoader())) {
            throw new IllegalStateException(missingSdkMessage(type));
        }
        try {
            return new S3CompatibleFileStorage(type, provider);
        } catch (LinkageError error) {
            // S3Client 在但 auth/regions 等传递依赖缺失时仍会链接失败，统一成同一清晰异常。
            throw new IllegalStateException(missingSdkMessage(type), error);
        }
    }

    private static String missingSdkMessage(String type) {
        return "文件存储后端 '"
                + type
                + "' 需要 AWS S3 SDK（software.amazon.awssdk:s3），但 classpath 中未找到或不完整；"
                + "请检查 shiyu-common-storage-s3 的依赖是否被排除，或将 shiyu.storage.type 改为 local";
    }
}
