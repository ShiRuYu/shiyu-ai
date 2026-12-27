package com.shiyu.ai.common.storage.file.adapter;

import com.shiyu.ai.common.storage.file.key.StorageKeys;
import com.shiyu.ai.common.storage.file.port.KeyedFileStorage;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * S3 兼容对象存储后端（AWS S3/MinIO 等）：单 bucket、静态凭证、endpoint 可覆盖、支持 path-style；原始名存对象 metadata，服务端 S3Exception 与客户端 SdkClientException（连接失败、超时、凭证链等）统一转 IOException，不向调用方泄漏 SDK 运行时异常。须 close 释放客户端。
 */
public class S3CompatibleFileStorage implements KeyedFileStorage, AutoCloseable {

    /**
     * metadata 中原始名的编码前缀：S3 user metadata 只能是 ASCII（经 HTTP 头传输），
     * 中文名直写会被服务端拒绝或乱码，故以 Base64URL(UTF-8) 编码后存入，读取时解码；
     * 无此前缀的值视为历史明文原样返回。
     */
    private static final String ENCODED_NAME_PREFIX = "b64:";

    /**
     * 后端标识（如 s3/minio），回填到 StoredFile.storageType。
     */
    private final String storageType;
    /**
     * 该后端的 endpoint/region/bucket/凭证等配置。
     */
    private final StorageProperties.S3Provider properties;
    /**
     * S3 客户端，close 时关闭。
     */
    private final S3Client client;

    /**
     * 校验 bucket/accessKey/secretKey 非空后建 S3 客户端；endpoint 非空时覆盖默认 AWS endpoint。
     *
     * @param storageType 后端标识
     * @param properties 后端配置
     */
    public S3CompatibleFileStorage(String storageType, StorageProperties.S3Provider properties) {
        this.storageType = storageType;
        this.properties = properties;
        validate();

        var builder =
                S3Client.builder()
                        .credentialsProvider(
                                StaticCredentialsProvider.create(
                                        AwsBasicCredentials.create(
                                                properties.getAccessKey(),
                                                properties.getSecretKey())))
                        .region(Region.of(properties.getRegion()))
                        .serviceConfiguration(
                                S3Configuration.builder()
                                        .pathStyleAccessEnabled(properties.isPathStyleAccess())
                                        .build());
        if (properties.getEndpoint() != null && !properties.getEndpoint().isBlank()) {
            builder.endpointOverride(URI.create(properties.getEndpoint()));
        }
        this.client = builder.build();
    }

    /**
     * 生成带日期与 UUID 的新 key 后 putObject。
     *
     * @param namespace 命名空间前缀
     * @param originalName 原始文件名
     *
     * @param contentType MIME 类型，空则按扩展名探测
     * @param size 内容字节数，须与流实际长度一致
     *
     * @param inputStream 内容流
     * @return 已存文件信息，含公开直链（未配 publicBaseUrl 时为 null）
     */
    @Override
    public StoredFile upload(
            String namespace,
            String originalName,
            String contentType,
            long size,
            InputStream inputStream)
            throws IOException {
        String key = StorageKeys.create(namespace, originalName);
        return uploadAtKey(key, originalName, contentType, size, inputStream);
    }

    /**
     * putObject 到指定 key（同键覆盖），原始名 Base64URL 编码后写入 metadata 的
     * original-name（metadata 只允许 ASCII，中文名不能直写）。
     *
     * @param key 目标对象键
     * @param originalName 原始文件名
     *
     * @param contentType MIME 类型，空则按扩展名探测
     * @param size 内容字节数
     *
     * @param inputStream 内容流
     * @return 已存文件信息，修改时间为当前时刻
     */
    @Override
    public StoredFile uploadAtKey(
            String key, String originalName, String contentType, long size, InputStream inputStream)
            throws IOException {
        try {
            client.putObject(
                    PutObjectRequest.builder()
                            .bucket(properties.getBucket())
                            .key(key)
                            .contentType(normalizeContentType(contentType, originalName))
                            .metadata(Map.of("original-name", encodeOriginalName(StorageKeys.originalName(key))))
                            .build(),
                    RequestBody.fromInputStream(inputStream, size));
            return new StoredFile(
                    key,
                    StorageKeys.originalName(key),
                    size,
                    normalizeContentType(contentType, originalName),
                    java.time.Instant.now(),
                    publicUrl(key),
                    storageType);
        } catch (S3Exception | SdkClientException ex) {
            throw new IOException("外部存储上传失败", ex);
        }
    }

    /**
     * 以 namespace 为 prefix 分页列举全部对象，按 lastModified 倒序；类型按原始名扩展名探测。
     *
     * @param namespace 对象键前缀
     * @return 文件列表
     */
    @Override
    public List<StoredFile> list(String namespace) throws IOException {
        try {
            return client
                    .listObjectsV2Paginator(
                            ListObjectsV2Request.builder()
                                    .bucket(properties.getBucket())
                                    .prefix(namespace)
                                    .build())
                    .contents()
                    .stream()
                    .map(
                            item -> {
                                String originalName = StorageKeys.originalName(item.key());
                                return new StoredFile(
                                        item.key(),
                                        originalName,
                                        item.size() == null ? 0L : item.size(),
                                        normalizeContentType(null, originalName),
                                        item.lastModified() == null
                                                ? java.time.Instant.EPOCH
                                                : item.lastModified(),
                                        publicUrl(item.key()),
                                        storageType);
                            })
                    .sorted(java.util.Comparator.comparing(StoredFile::lastModified).reversed())
                    .toList();
        } catch (S3Exception | SdkClientException ex) {
            throw new IOException("读取外部存储文件列表失败", ex);
        }
    }

    /**
     * getObject 打开对象流，原始名优先取 metadata、缺失时从 key 还原；key 不存在抛 FileNotFoundException。
     *
     * @param key 对象键
     * @return 可读文件对象，调用方须关闭流
     */
    @Override
    public StorageObject open(String key) throws IOException {
        try {
            ResponseInputStream<GetObjectResponse> response =
                    client.getObject(
                            GetObjectRequest.builder()
                                    .bucket(properties.getBucket())
                                    .key(key)
                                    .build());
            try {
                GetObjectResponse metadata = response.response();
                Map<String, String> objectMetadata = metadata.metadata();
                String originalName =
                        decodeOriginalName(
                                objectMetadata == null
                                        ? null
                                        : objectMetadata.get("original-name"),
                                key);
                // contentLength 可为 null（部分 S3 兼容实现不返回），未知大小按契约记 -1，
                // 不能拆箱 NPE 把已打开的流泄漏在异常路径上。
                Long contentLength = metadata.contentLength();
                return new StorageObject(
                        response,
                        originalName,
                        normalizeContentType(metadata.contentType(), originalName),
                        contentLength == null ? -1L : contentLength);
            } catch (RuntimeException failure) {
                // 组装返回值失败时关掉已打开的对象流，不泄漏连接
                try {
                    response.close();
                } catch (IOException ignored) {
                }
                throw failure;
            }
        } catch (NoSuchKeyException ex) {
            FileNotFoundException notFound = new FileNotFoundException("文件不存在");
            notFound.initCause(ex);
            throw notFound;
        } catch (S3Exception | SdkClientException ex) {
            throw new IOException("读取外部存储文件失败", ex);
        }
    }

    /**
     * deleteObject 删除对象；与本地后端统一为幂等删除，key 不存在时 S3 本身静默成功。
     *
     * @param key 对象键
     */
    @Override
    public void delete(String key) throws IOException {
        try {
            client.deleteObject(
                    DeleteObjectRequest.builder().bucket(properties.getBucket()).key(key).build());
        } catch (S3Exception | SdkClientException ex) {
            throw new IOException("删除外部存储文件失败", ex);
        }
    }

    /**
     * 关闭 S3 客户端及其连接池。
     */
    @Override
    public void close() {
        client.close();
    }

    private static String encodeOriginalName(String originalName) {
        return ENCODED_NAME_PREFIX
                + Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(originalName.getBytes(StandardCharsets.UTF_8));
    }

    private static String decodeOriginalName(String metadataValue, String key) {
        if (metadataValue == null || metadataValue.isBlank()) {
            return StorageKeys.originalName(key);
        }
        if (!metadataValue.startsWith(ENCODED_NAME_PREFIX)) {
            // 历史明文值（纯 ASCII 名）原样返回
            return metadataValue;
        }
        try {
            byte[] decoded =
                    Base64.getUrlDecoder()
                            .decode(metadataValue.substring(ENCODED_NAME_PREFIX.length()));
            return new String(decoded, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException malformed) {
            return StorageKeys.originalName(key);
        }
    }

    private void validate() {
        if (properties.getBucket() == null
                || properties.getBucket().isBlank()
                || properties.getAccessKey() == null
                || properties.getAccessKey().isBlank()
                || properties.getSecretKey() == null
                || properties.getSecretKey().isBlank()) {
            throw new IllegalStateException(
                    "存储方式 " + storageType + " 缺少 bucket/access-key/secret-key 配置");
        }
    }

    private String publicUrl(String key) {
        String baseUrl = properties.getPublicBaseUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            return null;
        }
        return baseUrl.replaceAll("/+$", "") + "/" + key;
    }

    private String normalizeContentType(String contentType, String originalName) {
        if (contentType != null && !contentType.isBlank()) {
            return contentType;
        }
        try {
            String detected = Files.probeContentType(Path.of(originalName));
            return detected == null ? "application/octet-stream" : detected;
        } catch (IOException ex) {
            return "application/octet-stream";
        }
    }
}
