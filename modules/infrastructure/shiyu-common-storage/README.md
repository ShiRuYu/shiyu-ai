# shiyu-common-storage

## 模块职责

存储基础设施：文件服务、断点续传上传、S3/Redis 可选后端、嵌入式备份。

## 依赖

- 内部模块：shiyu-common-foundation、shiyu-common-web
- 外部关键依赖：AWS S3 SDK、Spring Data Redis/Lettuce、Sa-Token
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`FileController`、`ResumableUploadService`、`EmbeddedBackupService`

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
