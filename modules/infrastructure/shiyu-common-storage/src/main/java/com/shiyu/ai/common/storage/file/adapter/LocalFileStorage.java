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

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Comparator;
import java.util.List;

/**
 * 本地磁盘文件后端：key 即 root 下相对路径，所有 key 先 normalize 并校验不逃出 root（防目录穿越）；原始名从 key 内嵌段还原，类型靠文件探测。
 */
public class LocalFileStorage implements KeyedFileStorage {

    /**
     * 存储根目录（绝对、已 normalize），所有文件落在其下。
     */
    private final Path root;
    /**
     * 后端标识（如 local），回填到 StoredFile.storageType。
     */
    private final String storageType;

    /**
     * 以 root 为根目录创建后端，目录不存在则创建。
     *
     * @param root 存储根目录
     * @param storageType 后端标识
     *
     * @throws IOException 创建根目录失败
     */
    public LocalFileStorage(Path root, String storageType) throws IOException {
        this.root = root.toAbsolutePath().normalize();
        this.storageType = storageType;
        Files.createDirectories(this.root);
    }

    /**
     * 生成带日期与 UUID 的新 key 后写入。
     *
     * @param namespace 命名空间前缀
     * @param originalName 原始文件名
     *
     * @param contentType 声明类型（落盘后以探测为准，未直接使用）
     * @param size 声明字节数（以实际文件为准）
     *
     * @param inputStream 内容流
     * @return 已存文件信息，url 为 null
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
     * 把内容写到 root/key，父目录自动创建，同键覆盖。
     *
     * @param key 目标存储键，须在 root 内
     * @param originalName 原始文件名
     *
     * @param contentType 声明类型，未直接使用
     * @param size 声明字节数，未直接使用
     *
     * @param inputStream 内容流
     * @return 已存文件信息（大小/修改时间取文件属性）
     */
    @Override
    public StoredFile uploadAtKey(
            String key, String originalName, String contentType, long size, InputStream inputStream)
            throws IOException {
        Path target = resolve(key);
        Files.createDirectories(target.getParent());
        Files.copy(inputStream, target, StandardCopyOption.REPLACE_EXISTING);
        return toStoredFile(key, target);
    }

    /**
     * 递归列举 namespace 目录下全部普通文件，按修改时间倒序；目录不存在返回空列表。
     *
     * @param namespace 命名空间
     * @return 文件列表，key 为相对 root 路径
     */
    @Override
    public List<StoredFile> list(String namespace) throws IOException {
        Path namespaceRoot = resolve(namespace);
        if (!Files.isDirectory(namespaceRoot)) {
            return List.of();
        }
        try (var paths = Files.walk(namespaceRoot)) {
            return paths.filter(Files::isRegularFile)
                    .map(
                            path ->
                                    toStoredFileUnchecked(
                                            root.relativize(path).toString().replace('\\', '/'),
                                            path))
                    .sorted(Comparator.comparing(StoredFile::lastModified).reversed())
                    .toList();
        }
    }

    /**
     * 打开 key 对应文件流；不是普通文件抛 FileNotFoundException。
     *
     * @param key 存储键
     * @return 可读文件对象，调用方须关闭流
     */
    @Override
    public StorageObject open(String key) throws IOException {
        Path path = resolve(key);
        if (!Files.isRegularFile(path)) {
            throw new FileNotFoundException("文件不存在");
        }
        return new StorageObject(
                Files.newInputStream(path),
                StorageKeys.originalName(key),
                detectContentType(path, StorageKeys.originalName(key)),
                Files.size(path));
    }

    /**
     * 删除文件并向上清理空父目录（止于 root）；文件不存在抛 FileNotFoundException。
     *
     * @param key 存储键
     */
    @Override
    public void delete(String key) throws IOException {
        Path path = resolve(key);
        if (!Files.deleteIfExists(path)) {
            throw new FileNotFoundException("文件不存在");
        }
        removeEmptyParents(path.getParent());
    }

    private StoredFile toStoredFile(String key, Path path) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
        String originalName = StorageKeys.originalName(key);
        return new StoredFile(
                key,
                originalName,
                attributes.size(),
                detectContentType(path, originalName),
                attributes.lastModifiedTime().toInstant(),
                null,
                storageType);
    }

    private StoredFile toStoredFileUnchecked(String key, Path path) {
        try {
            return toStoredFile(key, path);
        } catch (IOException ex) {
            throw new IllegalStateException("读取本地文件信息失败: " + path, ex);
        }
    }

    private Path resolve(String key) throws IOException {
        if (key == null || key.isBlank()) {
            throw new IOException("文件标识不能为空");
        }
        if (key.contains("..") || key.contains("\\") || key.startsWith("/")) {
            throw new IOException("非法文件标识");
        }
        Path path = root.resolve(key).normalize();
        if (!path.startsWith(root)) {
            throw new IOException("非法文件标识");
        }
        return path;
    }

    private String detectContentType(Path path, String originalName) throws IOException {
        String contentType = Files.probeContentType(path);
        if (contentType == null) {
            contentType = Files.probeContentType(Path.of(originalName));
        }
        return contentType == null ? "application/octet-stream" : contentType;
    }

    private void removeEmptyParents(Path directory) throws IOException {
        Path current = directory;
        while (current != null && !current.equals(root)) {
            try (var children = Files.list(current)) {
                if (children.findAny().isPresent()) {
                    return;
                }
            }
            Files.deleteIfExists(current);
            current = current.getParent();
        }
    }
}
