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
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/**
 * 本地磁盘文件后端：key 即 root 下相对路径，所有 key 先 normalize 并校验不逃出 root（防目录穿越），
 * 已存在路径再以 toRealPath 校验真实位置仍在 root 内（防符号链接逃逸）；写入走同目录临时文件 +
 * ATOMIC_MOVE，读者只见旧文件或完整新文件；原始名从 key 内嵌段还原，类型靠文件探测。
 */
public class LocalFileStorage implements KeyedFileStorage {

    /** 原子写临时文件名前缀，list 时据此跳过未完成的写入。 */
    private static final String TEMP_PREFIX = ".upload-";
    /** 原子写临时文件名后缀。 */
    private static final String TEMP_SUFFIX = ".tmp";

    /**
     * 存储根目录的真实路径（toRealPath，已解析符号链接），所有文件落在其下，
     * 符号链接逃逸校验以此为界。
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
        Path absolute = root.toAbsolutePath().normalize();
        Files.createDirectories(absolute);
        // root 本身可为配置的符号链接，解析为真实路径后作为逃逸校验的界
        this.root = absolute.toRealPath();
        this.storageType = storageType;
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
     * 把内容写到 root/key，父目录自动创建，同键覆盖。先写同目录临时文件再 ATOMIC_MOVE
     * 到目标（文件系统不支持原子移动时退回普通移动）：写一半崩溃/并发读只见旧文件或
     * 完整新文件，不见截断内容；失败时临时文件被清理。目标原为符号链接时移动替换
     * 链接本身，不写穿到链接指向处。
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
        Path parent = target.getParent();
        Files.createDirectories(parent);
        // 建目录后复检：父链中若有指向 root 外的符号链接，不能在其下写文件
        verifyRealPathWithinRoot(parent);
        Path temp = Files.createTempFile(parent, TEMP_PREFIX, TEMP_SUFFIX);
        try {
            relaxTempPermissions(temp);
            Files.copy(inputStream, temp, StandardCopyOption.REPLACE_EXISTING);
            try {
                Files.move(
                        temp,
                        target,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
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
                    // 跳过原子写进行中的临时文件，以及真实路径逃出 root 的符号链接
                    .filter(path -> !isTempFile(path))
                    .filter(this::realPathWithinRoot)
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
        // 先算元信息再开流：探测/取大小失败时不泄漏已打开的流
        String originalName = StorageKeys.originalName(key);
        String contentType = detectContentType(path, originalName);
        long size = Files.size(path);
        return new StorageObject(Files.newInputStream(path), originalName, contentType, size);
    }

    /**
     * 删除文件并向上清理空父目录（止于 root）。与 S3 后端统一为幂等删除：
     * 文件不存在静默成功；key 指向 root 本身或任一目录时拒绝，
     * 防 {@code delete(".")} 把存储根目录删掉、或把命名空间目录当文件删。
     *
     * @param key 存储键
     */
    @Override
    public void delete(String key) throws IOException {
        Path path = resolve(key);
        if (path.equals(root) || Files.isDirectory(path)) {
            throw new IOException("非法文件标识");
        }
        if (Files.deleteIfExists(path)) {
            removeEmptyParents(path.getParent());
        }
    }

    /**
     * 递归列举 root 下全部普通文件（供无引用清理），排除 .chunks 分片临时区
     * 与原子写临时文件；真实路径逃出 root 的符号链接不列。
     *
     * @return 全部已存文件列表，按修改时间倒序
     */
    @Override
    public List<StoredFile> listAll() throws IOException {
        Path chunkRoot = root.resolve(".chunks");
        try (var paths = Files.walk(root)) {
            return paths.filter(Files::isRegularFile)
                    .filter(path -> !path.startsWith(chunkRoot))
                    .filter(path -> !isTempFile(path))
                    .filter(this::realPathWithinRoot)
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
     * 删除修改时间早于 cutoff 的原子写临时文件（.upload-*.tmp，含 .chunks 内残留）；
     * 只认临时文件命名，普通文件一律不碰。单文件删除失败跳过并继续。
     *
     * @param cutoff 修改时间上限（不含）
     * @return 删除数
     */
    @Override
    public int deleteExpiredTempFiles(Instant cutoff) throws IOException {
        if (cutoff == null || !Files.isDirectory(root)) {
            return 0;
        }
        int deleted = 0;
        try (var paths = Files.walk(root)) {
            for (Path path : paths.filter(Files::isRegularFile).filter(this::isTempFile).toList()) {
                try {
                    if (Files.getLastModifiedTime(path).toInstant().isBefore(cutoff)
                            && Files.deleteIfExists(path)) {
                        deleted++;
                    }
                } catch (IOException ignored) {
                    // 单个临时文件清理失败不阻断整轮清理，下轮再试
                }
            }
        }
        return deleted;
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
        // 符号链接防护：词法在 root 内不等于真实位置在 root 内。取最深的已存在
        // 祖先（含目标本身）解析真实路径校验；目标尚不存在时其父链决定落点。
        // 校验与随后打开/写入之间仍有 TOCTOU 窗口（Java 无 openat2 类 API），
        // 本地目录可被外部进程改链接时需靠目录权限兜底。
        Path existing = path;
        while (existing != null && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
            existing = existing.getParent();
        }
        if (existing != null) {
            verifyRealPathWithinRoot(existing);
        }
        return path;
    }

    private void verifyRealPathWithinRoot(Path path) throws IOException {
        if (!realPathWithinRoot(path)) {
            throw new IOException("非法文件标识");
        }
    }

    private boolean realPathWithinRoot(Path path) {
        try {
            return path.toRealPath().startsWith(root);
        } catch (IOException exception) {
            // 悬空符号链接等无法解析真实路径的，一律视为逃逸拒绝
            return false;
        }
    }

    private boolean isTempFile(Path path) {
        String name = path.getFileName().toString();
        return name.startsWith(TEMP_PREFIX) && name.endsWith(TEMP_SUFFIX);
    }

    /** createTempFile 默认 600 权限，移动后文件过紧；放宽到常规 644，失败不阻断写入。 */
    private void relaxTempPermissions(Path temp) {
        try {
            Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-r--r--"));
        } catch (IOException | UnsupportedOperationException ignored) {
            // 非 POSIX 文件系统或权限受限时保持临时文件默认权限
        }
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
        // 不穿符号链接向上清理：链接指向的目录不属于本 key 的父链
        while (current != null && !current.equals(root) && !Files.isSymbolicLink(current)) {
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
