# shiyu-common-storage

## 模块职责

存储基础设施：文件服务、断点续传上传、S3/Redis 可选后端、嵌入式备份。

## 依赖

- 内部模块：shiyu-common-foundation、shiyu-common-web
- 外部关键依赖：AWS S3 SDK、Spring Data Redis/Lettuce、Sa-Token
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`FileController`、`ResumableUploadService`、`EmbeddedBackupService`、`StorageCleanupService`

组件经 `AutoConfiguration.imports` 自动装配（`FileStorageConfiguration` /
`RedisInfrastructureConfiguration` / `RedisFallbackConfiguration`），不靠组合根扫描本包；
Redis `provider=disabled` 时租约/幂等/限流回退进程内实现。

定时清理（`StorageCleanupService`，默认每小时）：清理失败/过期续传会话与孤儿分片、
过期临时文件、失败对象与无元数据引用的对象文件，只删超过保留期且确认无引用的内容。
配置：`shiyu.storage.cleanup.enabled`（默认 true）、
`shiyu.storage.cleanup.retention`（默认 `7d`）、
`shiyu.storage.cleanup.interval-ms`（默认 3600000）。

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
