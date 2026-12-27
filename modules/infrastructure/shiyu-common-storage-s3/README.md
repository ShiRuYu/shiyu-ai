# shiyu-common-storage-s3

## 模块职责

S3 兼容文件存储实现：S3 / MinIO / 阿里云 OSS / 腾讯云 COS 共用一套
AWS SDK v2 适配器，仅 endpoint/region/凭证/path-style 配置不同。
引入本模块且生效 type/provider 为 `s3`/`minio`/`aliyun-oss`/`tencent-cos`
时装配 `KeyedFileStorage` 后端并注入默认模块的 `FileStorageManager`；
`type=local` 时不装配后端。工厂 Bean 引入即注册，供存量文件迁移
按目标 type 现场建后端。

## 依赖

- 内部模块：shiyu-common-storage
- 外部关键依赖：AWS S3 SDK（`software.amazon.awssdk:s3`，非 optional）、
  Spring Context / Boot Autoconfigure
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`S3FileStorageAutoConfiguration`、`S3CompatibleFileStorage`、
`S3CompatibleFileStorageFactory`

组件经 `AutoConfiguration.imports` 自动装配，不靠组合根扫描本包。
配置：`shiyu.storage.type`（或 `shiyu.infrastructure.file.provider`）选后端，
各 provider 的 endpoint/bucket/凭证在 `shiyu.storage.providers.*`。

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
