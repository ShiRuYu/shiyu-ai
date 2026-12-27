# S3 对象存储

版本：AWS SDK for Java v2 `software.amazon.awssdk:s3` 2.61.4（根 `pom.xml` 的 `s3.version`）

## 作用

Amazon S3 是对象存储服务：以桶（Bucket）+ 键（Key）存任意文件对象，带元数据、版本与生命周期策略，天然高可用、可扩展，适合用户上传文件、文档、备份等非结构化数据。S3 API 已成事实标准，MinIO、阿里云 OSS、腾讯云 COS 等均提供 S3 兼容接口，同一套 SDK 换 endpoint/region/凭证即可切换。访问风格分 virtual-hosted（bucket 作子域名）与 path-style（bucket 在路径中，MinIO 等自建服务常用）。

## 怎么使用

- 建客户端：`S3Client.builder().region(...).endpointOverride(...).credentialsProvider(StaticCredentialsProvider.create(...)).serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build()).build()`。
- 上传/下载/删除：`putObject(PutObjectRequest, RequestBody)`、`getObject(GetObjectRequest)`、`deleteObject(...)`；列举 `listObjectsV2` 分页。
- 大文件用分片上传（Multipart）或预签名 URL（`S3Presigner`）让前端直传；原始文件名等存对象 metadata。
- 异常统一处理 `S3Exception`（含 NoSuchKey 等子类）；客户端用完 `close()` 释放连接池。

## 项目中哪里引用

- 依赖：`modules/infrastructure/shiyu-common-storage-s3/pom.xml` 非 optional 引入 `software.amazon.awssdk:s3`，默认 `shiyu-common-storage` 不再带 SDK；`shiyu-platform-composition` 已引入 s3 模块，故应用包内恒含 SDK、按 type 决定是否装配后端（bootstrap 的 Maven profile `s3` 保留兼容、非必需）。
- 实现：s3 模块 `common/storage/file/adapter/S3CompatibleFileStorage.java`——单 bucket、静态凭证、endpoint 可覆盖、支持 path-style，原始名存对象 metadata，`S3Exception` 统一转 `IOException`；`S3FileStorageAutoConfiguration` 在生效 type 为 S3 兼容类型时注册 `KeyedFileStorage` 后端并注入默认模块的 `FileStorageManager`（另注册 `KeyedFileStorageFactory` 供存量迁移按目标 type 建后端），支持类型 `local / s3 / minio / aliyun-oss / tencent-cos`，后四者共用此 S3 兼容实现、仅配置不同；未引入 s3 模块而配置非 local 时管理器明确报错提示引入。
- 配置开关：`application.yml` 中 `shiyu.storage.type` 默认 `local`（环境变量 `SHIYU_STORAGE_TYPE`）；各 provider 配置在 `shiyu.storage.providers.*`：s3 用 `SHIYU_STORAGE_S3_ENDPOINT/REGION/BUCKET/ACCESS_KEY/SECRET_KEY/PUBLIC_BASE_URL`（region 默认 `us-east-1`，path-style 关），minio 默认 endpoint `http://127.0.0.1:9000` 且 path-style 开，aliyun-oss region 默认 `cn-hangzhou`，tencent-cos region 默认 `ap-guangzhou`。另有存储迁移开关 `SHIYU_STORAGE_MIGRATION_ENABLED`（默认 false）。

## 起到的功能

1. **文件存储可插拔**：默认本地磁盘（`app.home/data/files`）零依赖；生产切 `SHIYU_STORAGE_TYPE=s3|minio|aliyun-oss|tencent-cos`，上传文档、知识库源文件等改存对象存储，多实例共享同一份文件，业务代码不变。
2. **一家实现四家服务**：AWS S3、MinIO 自建、阿里云 OSS、腾讯云 COS 共用 S3 兼容适配器，切换只改环境变量，避免厂商锁定。
3. **元数据保真**：原始文件名存对象 metadata，下载时还原；异常统一转 `IOException`，上层文件服务不感知 S3 细节。
4. **存量迁移**：迁移开关开启后可把本地存量文件搬到目标 provider，支撑从单机到对象存储的平滑切换。
