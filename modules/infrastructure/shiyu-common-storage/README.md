# shiyu-common-storage

## 模块职责

存储基础设施默认模块：文件存储契约与本地实现、断点续传上传、租约/幂等/限流的
进程内本地实现、嵌入式备份。不带 AWS S3 SDK 与 Redis 客户端依赖；
S3 兼容后端在 `shiyu-common-storage-s3`、Redis 实现在
`shiyu-common-storage-redis`，按需引入（组合根默认两者都引入）。

## 依赖

- 内部模块：shiyu-common-foundation、shiyu-common-web
- 外部关键依赖：Spring JDBC/Web、Sa-Token
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`FileController`、`FileStorageManager`、`KeyedFileStorage`、
`KeyedFileStorageFactory`、`ResumableUploadService`、`EmbeddedBackupService`、
`StorageCleanupService`

组件经 `AutoConfiguration.imports` 自动装配（`FileStorageConfiguration` /
`RedisFallbackConfiguration`），不靠组合根扫描本包；
Redis `provider=disabled` 时租约/幂等/限流回退进程内实现。
文件后端：`type=local` 本模块自建；非 local 时由 s3 模块装配的
`KeyedFileStorage` Bean 注入 `FileStorageManager`，未引入 s3 模块则
启动明确报错提示引入。存量迁移目标后端经注入的 `KeyedFileStorageFactory`
现场创建，同样需要 s3 模块。

定时清理（`StorageCleanupService`，默认每小时）：清理失败/过期续传会话与孤儿分片、
过期临时文件、失败对象与无元数据引用的对象文件，只删超过保留期且确认无引用的内容。
配置：`shiyu.storage.cleanup.enabled`（默认 true）、
`shiyu.storage.cleanup.retention`（默认 `7d`）、
`shiyu.storage.cleanup.interval-ms`（默认 3600000）。

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
