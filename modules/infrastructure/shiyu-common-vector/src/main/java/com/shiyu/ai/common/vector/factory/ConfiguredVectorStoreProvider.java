package com.shiyu.ai.common.vector.factory;

import com.shiyu.ai.common.vector.api.VectorStore;
import com.shiyu.ai.common.vector.api.VectorStoreProvider;
import com.shiyu.ai.common.vector.config.VectorStoreProperties;
import com.shiyu.ai.common.vector.implementation.PgVectorStore;
import com.shiyu.ai.common.vector.model.VectorStoreOptions;

import lombok.extern.slf4j.Slf4j;

import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 按装配时解析出的固定类型打开各命名空间存储的 provider。
 *
 * <p>inmemory 按命名空间缓存并复用同一实例（维度不一致时报错）；jvector/pgvector 每次打开都新建实例，
 * 前者数据目录取 options 指定值、缺省时在默认目录下按命名空间推导子目录（见下），
 * 后者以命名空间隔离表内数据，打开时显式初始化表结构（构造本身不跑 DDL）。
 *
 * <p>命名空间先做穿越校验（所有后端一致）：拒绝空段、纯点段（{@code .}/{@code ..}/{@code ...}）、
 * 反斜杠与控制字符，避免命名空间被拼进文件路径时逃出数据根目录，也避免 {@code tenant//1}、
 * {@code /tenant/1} 之类写法与 {@code tenant/1} 静默合并。
 *
 * <p>jvector 推导目录防碰撞且兼容已有目录：新命名空间的目录名为「清洗后命名空间 + {@code -} +
 * 命名空间 SHA-256 前 16 位十六进制」，故 {@code tenant/a} 与 {@code tenant_a} 不再共用目录。
 * 但若旧版清洗目录（无哈希后缀，如 {@code tenant_1}）中已有索引文件，则原地继续使用该目录，
 * 旧索引不失效、不搬移；首次认领时在目录内写 {@code .shiyu-namespace} 标记记录归属命名空间，
 * 此后同名清洗结果的其他命名空间改走哈希目录，不再串数据。哈希目录同样写标记，
 * 标记与命名空间不符时拒绝打开（fail-closed）。显式传入 dataDir 时不做推导与标记，
 * 目录归属由调用方负责（如知识库的版本目录）。
 */
@Slf4j
public final class ConfiguredVectorStoreProvider implements VectorStoreProvider {

    /** 推导目录内记录归属命名空间的标记文件名。 */
    private static final String NAMESPACE_MARKER = ".shiyu-namespace";
    /** 哈希后缀长度（十六进制字符数，取 SHA-256 前 8 字节）。 */
    private static final int HASH_HEX_LENGTH = 16;
    /** 哈希目录名前缀的最大长度，避免长命名空间超出文件名上限（唯一性由哈希保证）。 */
    private static final int MAX_DIR_PREFIX_LENGTH = 80;

    /** 维度与数据目录等默认值来源（类型以 {@link #resolvedType} 为准）。 */
    private final VectorStoreProperties defaults;
    /** pgvector 后端使用的 JdbcTemplate；其他类型可为 null。 */
    private final JdbcTemplate jdbcTemplate;
    /**
     * 装配时解析出的最终生效类型（见 {@code VectorStoreAutoConfiguration}：infrastructure 的
     * provider 优先于 legacy 的 {@code VectorStoreProperties.type}）。显式持有解析结果，不再反向
     * 改写共享的 {@code defaults} Bean，避免“配置值被装配过程悄悄改掉”。
     */
    private final String resolvedType;
    private final Map<String, InMemoryHandle> inMemoryStores = new ConcurrentHashMap<>();
    /** 串行化推导目录的认领（读标记/查旧索引/写标记），避免同 JVM 内两个命名空间同时认领同一旧目录。 */
    private final Object namespaceDirLock = new Object();

    /**
     * 以 {@code defaults.getType()} 为类型构造 provider（无 JdbcTemplate，pgvector 不可用）。
     *
     * @param defaults 类型、维度与数据目录的默认值。
     */
    public ConfiguredVectorStoreProvider(VectorStoreProperties defaults) {
        this(defaults, null);
    }

    /**
     * 以 {@code defaults.getType()} 为类型构造 provider。
     *
     * @param defaults 类型、维度与数据目录的默认值。
     * @param jdbcTemplate pgvector 后端使用的 JdbcTemplate，其他类型可传 null。
     */
    public ConfiguredVectorStoreProvider(
            VectorStoreProperties defaults, JdbcTemplate jdbcTemplate) {
        this(defaults, jdbcTemplate, defaults == null ? null : defaults.getType());
    }

    /**
     * 用装配时已解析出的最终类型构造 provider。
     *
     * <p>调用方（{@code VectorStoreAutoConfiguration}）已经按“infrastructure 优先于 legacy”的规则
     * 解析出类型，这里直接持有解析结果；不要再用 {@code defaults.getType()} 兜底，以免两个配置源的
     * 优先级在 provider 内部又被绕过。
     *
     * @param defaults 维度与数据目录等默认值（类型以 {@code type} 为准，不再读 {@code defaults.getType()}）。
     * @param jdbcTemplate pgvector 后端使用的 JdbcTemplate，其他类型可传 null。
     * @param type 装配时解析出的最终生效类型。
     */
    public ConfiguredVectorStoreProvider(
            VectorStoreProperties defaults, JdbcTemplate jdbcTemplate, String type) {
        this.defaults = defaults;
        this.jdbcTemplate = jdbcTemplate;
        this.resolvedType = Objects.requireNonNull(type, "type is required");
    }

    /**
     * 返回装配时解析出的最终后端类型。
     *
     * @return 小写类型标识：inmemory、jvector 或 pgvector。
     */
    @Override
    public String type() {
        return resolvedType.toLowerCase(Locale.ROOT);
    }

    /**
     * 打开指定命名空间的存储：inmemory 复用缓存实例且校验维度一致，jvector/pgvector 每次新建
     * （pgvector 打开时显式初始化表结构，扩展缺失/维度冲突在此失败而非等到第一次读写）。
     *
     * @param options 命名空间、维度与数据目录（目录为空时按命名空间推导子目录）。
     * @return 该命名空间的向量存储。
     * @throws IllegalArgumentException 命名空间含穿越段/空段/反斜杠/控制字符，或 inmemory 维度不一致。
     */
    @Override
    public VectorStore open(VectorStoreOptions options) {
        validateNamespace(options.namespace());
        if ("inmemory".equals(type())) {
            InMemoryHandle handle =
                    inMemoryStores.compute(
                            options.namespace(),
                            (namespace, existing) -> {
                                if (existing != null
                                        && existing.dimension() != options.dimension()) {
                                    throw new IllegalArgumentException(
                                            "Vector dimension mismatch for namespace "
                                                    + namespace
                                                    + ": expected "
                                                    + existing.dimension()
                                                    + ", actual "
                                                    + options.dimension());
                                }
                                return existing != null
                                        ? existing
                                        : new InMemoryHandle(options.dimension(), create(options));
                            });
            return handle.store();
        }
        return create(options);
    }

    /**
     * 删除指定命名空间的全部向量：pgvector 清空表内该命名空间数据（不先建表/建索引，
     * 表不存在视为已删除）；inmemory 移除缓存实例并清空关闭；jvector 删除该命名空间
     * 推导目录（哈希目录，以及归属标记为本命名空间或无标记且哈希目录无数据的旧版目录）
     * 下的 {@code hnsw.index} 与 {@code metadata.dat} 两个数据文件（不递归删目录，
     * 不触碰其他命名空间，归属标记保留以便重开时目录名稳定）。jvector 实例不由本
     * provider 缓存，调用方须先关闭该命名空间的已打开实例，否则其后续 flush 会把数据写回。
     *
     * @param options 要删除的命名空间及其维度。
     * @throws IllegalArgumentException 命名空间含穿越段/空段/反斜杠/控制字符。
     */
    @Override
    public void drop(VectorStoreOptions options) {
        validateNamespace(options.namespace());
        if ("pgvector".equals(type())) {
            // 只构造（纯校验）后直接删行：不 init、不跑 DDL，表不存在时 rebuild 内部按已删除处理。
            new PgVectorStore(jdbcTemplate, options.namespace(), options.dimension()).rebuild();
            return;
        }
        if ("jvector".equals(type())) {
            for (Path dir : resolveDropDirs(options)) {
                try {
                    Files.deleteIfExists(dir.resolve("hnsw.index"));
                    Files.deleteIfExists(dir.resolve("metadata.dat"));
                } catch (IOException e) {
                    throw new UncheckedIOException(
                            "failed to drop jvector namespace " + options.namespace(), e);
                }
            }
            return;
        }
        InMemoryHandle handle = inMemoryStores.remove(options.namespace());
        if (handle != null) {
            handle.store().rebuild();
            handle.store().close();
        }
    }

    /**
     * 关闭并清空缓存的全部 inmemory 实例；jvector/pgvector 实例不在此管理。
     */
    @Override
    public void close() {
        inMemoryStores.values().forEach(handle -> handle.store().close());
        inMemoryStores.clear();
    }

    private VectorStore create(VectorStoreOptions options) {
        VectorStoreProperties properties = new VectorStoreProperties();
        properties.setType(type());
        properties.setDimension(options.dimension());
        properties.setDataDir(resolveDataDir(options));
        if ("pgvector".equals(type())) {
            PgVectorStore store =
                    new PgVectorStore(jdbcTemplate, options.namespace(), options.dimension());
            // 打开即初始化（一次性 DDL + 本命名空间维度校验），保持原构造期 fail-fast 语义；
            // 构造本身只校验，drop 路径不走这里、不会为删数据先建表。
            store.init();
            return store;
        }
        return VectorStoreFactory.create(type(), properties, jdbcTemplate);
    }

    /**
     * 解析数据目录：显式 dataDir 原样返回；否则推导。仅 jvector 真正落盘，
     * 故仅 jvector 时才查旧目录、写归属标记；inmemory/pgvector 只算出路径字符串不触碰文件系统。
     */
    private String resolveDataDir(VectorStoreOptions options) {
        if (options.dataDir() != null && !options.dataDir().isBlank()) {
            return options.dataDir();
        }
        Path base = Path.of(defaults.getResolvedDataDir());
        Path hashedDir = base.resolve(hashedDirName(options.namespace()));
        if (!"jvector".equals(type())) {
            return hashedDir.toString();
        }
        synchronized (namespaceDirLock) {
            return resolveJVectorDir(base, hashedDir, options.namespace()).toString();
        }
    }

    /**
     * 在锁内决定 jvector 推导目录：哈希目录已存在则用哈希目录；否则旧版清洗目录
     * 标记归属本命名空间、或无标记但已有索引文件（升级前数据）时原地认领旧目录；
     * 其余情况（全新命名空间，或旧目录已被其他命名空间认领）用哈希目录。
     */
    private Path resolveJVectorDir(Path base, Path hashedDir, String namespace) {
        if (Files.isDirectory(hashedDir)) {
            String owner = readNamespaceMarker(hashedDir);
            if (owner != null && !owner.equals(namespace)) {
                throw new IllegalStateException(
                        "Vector data directory "
                                + hashedDir
                                + " belongs to namespace "
                                + owner
                                + ", refusing to open it as "
                                + namespace);
            }
            claimNamespaceMarker(hashedDir, namespace);
            return hashedDir;
        }
        Path legacyDir = base.resolve(legacyDirName(namespace));
        String legacyOwner = readNamespaceMarker(legacyDir);
        if (namespace.equals(legacyOwner)
                || (legacyOwner == null && hasDataFiles(legacyDir))) {
            claimNamespaceMarker(legacyDir, namespace);
            return legacyDir;
        }
        claimNamespaceMarker(hashedDir, namespace);
        return hashedDir;
    }

    /**
     * drop 时要清理的目录：显式目录只清该目录；推导目录清哈希目录，外加旧版目录——
     * 仅当旧目录标记归属本命名空间，或无标记、旧目录有数据且哈希目录无数据
     * （升级前数据尚未被认领）时才清旧目录，避免误删已认领给其他命名空间的旧目录。
     */
    private List<Path> resolveDropDirs(VectorStoreOptions options) {
        if (options.dataDir() != null && !options.dataDir().isBlank()) {
            return List.of(Path.of(options.dataDir()));
        }
        Path base = Path.of(defaults.getResolvedDataDir());
        Path hashedDir = base.resolve(hashedDirName(options.namespace()));
        Path legacyDir = base.resolve(legacyDirName(options.namespace()));
        synchronized (namespaceDirLock) {
            String legacyOwner = readNamespaceMarker(legacyDir);
            boolean dropLegacy =
                    options.namespace().equals(legacyOwner)
                            || (legacyOwner == null
                                    && hasDataFiles(legacyDir)
                                    && !hasDataFiles(hashedDir));
            return dropLegacy ? List.of(hashedDir, legacyDir) : List.of(hashedDir);
        }
    }

    /** 旧版目录名：非 {@code [a-zA-Z0-9._-]} 连续字符清洗为单个下划线（与升级前算法一致）。 */
    private static String legacyDirName(String namespace) {
        return namespace.replaceAll("[^a-zA-Z0-9._-]+", "_");
    }

    /** 新目录名：清洗前缀（去前导点、限长）+ 命名空间哈希后缀，同清洗结果的不同命名空间互不碰撞。 */
    private static String hashedDirName(String namespace) {
        String prefix = legacyDirName(namespace).replaceFirst("^\\.+", "");
        if (prefix.isEmpty()) {
            prefix = "namespace";
        }
        if (prefix.length() > MAX_DIR_PREFIX_LENGTH) {
            prefix = prefix.substring(0, MAX_DIR_PREFIX_LENGTH);
        }
        return prefix + "-" + namespaceHash(namespace);
    }

    private static String namespaceHash(String namespace) {
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest(namespace.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, HASH_HEX_LENGTH / 2);
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 是 JDK 必备算法；缺失说明运行环境损坏，不能退回可碰撞的弱哈希。
            throw new IllegalStateException("SHA-256 MessageDigest is not available", e);
        }
    }

    private static boolean hasDataFiles(Path dir) {
        return Files.isRegularFile(dir.resolve("hnsw.index"))
                || Files.isRegularFile(dir.resolve("metadata.dat"));
    }

    /**
     * 读取目录归属标记；无标记返回 null。标记存在但读不了时上抛而非猜测归属，
     * 避免把其他命名空间的目录当成自己的打开。
     */
    private static String readNamespaceMarker(Path dir) {
        Path marker = dir.resolve(NAMESPACE_MARKER);
        if (!Files.isRegularFile(marker)) {
            return null;
        }
        try {
            return Files.readString(marker, StandardCharsets.UTF_8).trim();
        } catch (NoSuchFileException e) {
            return null;
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "failed to read vector namespace marker " + marker, e);
        }
    }

    /**
     * 尽力写入归属标记（目录不存在则创建）。写失败只记 WARN 不阻断打开：
     * 只读目录下仍可检索已有索引，代价是该目录的归属隔离降级为靠目录名本身；
     * 正常可写目录下标记保证旧目录只被首个认领的命名空间继续使用。
     */
    private static void claimNamespaceMarker(Path dir, String namespace) {
        Path marker = dir.resolve(NAMESPACE_MARKER);
        try {
            if (Files.isRegularFile(marker)) {
                return;
            }
            Files.createDirectories(dir);
            Files.writeString(marker, namespace + "\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn(
                    "无法写入向量命名空间归属标记，目录隔离降级: dir={}, namespace={}",
                    dir,
                    namespace,
                    e);
        }
    }

    /**
     * 命名空间穿越校验：拒绝空段、纯点段、反斜杠与控制字符。
     * 合法命名空间形如 {@code tenant/1}、{@code knowledge/1/2/3}、{@code global/default}。
     */
    private static void validateNamespace(String namespace) {
        for (int i = 0; i < namespace.length(); i++) {
            char c = namespace.charAt(i);
            if (c == '\\' || Character.isISOControl(c)) {
                throw new IllegalArgumentException(
                        "Illegal vector store namespace (backslash or control character): "
                                + namespace);
            }
        }
        for (String segment : namespace.split("/", -1)) {
            if (segment.isEmpty() || segment.chars().allMatch(c -> c == '.')) {
                throw new IllegalArgumentException(
                        "Illegal vector store namespace (empty or dot segment): " + namespace);
            }
        }
    }

    /**
     * 缓存的 inmemory 实例及其维度，用于复用时校验维度一致。
     */
    private record InMemoryHandle(int dimension, VectorStore store) {}
}
