# JVector

版本：4.0.1（根 `pom.xml` 的 `jvector.version`，`io.github.jbellis:jvector`）

## 作用

纯 Java 的向量近似最近邻（ANN）检索库，基于图索引（DiskANN/HNSW 家族）：把高维向量建成近邻图，查询时图上贪心搜索，以少量精度换大幅速度，支持磁盘驻留与量化压缩。核心概念：`GraphIndexBuilder`（建图）、`ImmutableGraphIndex`（只读索引）、`GraphSearcher`（搜索）、`VectorSimilarityFunction`（余弦/点积/欧氏）、`ListRandomAccessVectorValues`（向量数据源抽象）。

## 怎么使用

- 建索引：准备向量集合（RandomAccessVectorValues），`GraphIndexBuilder` 设最大连接数、beamWidth 等参数 `build()`。
- 搜索：`GraphSearcher.search(queryVector, topK, index, similarityFunction)` 返回 SearchResult（节点 id + 相似度分）。
- 持久化：索引序列化落盘，重启加载；增量更新通常重建或分段合并。
- 维度与归一化：查询与索引向量维度一致，余弦相似度先归一化。

## 项目中哪里引用

- `shiyu-common-vector-jvector` 的 `implementation/JVectorStore.java` 是全仓唯一直接引用点；上层只依赖 `VectorStore` / `VectorStoreProvider` 公共接口。
- provider 可切换：`jvector`（默认）/ `inmemory`（测试轻量）/ `pgvector`（PostgreSQL），配置 `shiyu.vector-store.type`（`SHIYU_VECTOR_STORE_TYPE`），维度默认 512，数据目录 `${app.home}/data/vector`。
- 使用方：knowledge 域（文档块向量）、memory 域（MAGMA 记忆事件向量）。

## 起到的功能

1. **语义召回**：知识块 embedding 的近邻检索，与 Lucene BM25 组成混合检索的向量一路。
2. **空间隔离**：按租户、知识空间、索引版本打开独立命名空间，索引文件原子写（临时文件 + fsync + 原子移动），损坏时隔离重建。
3. **零外部依赖部署**：纯 Java 内嵌，H2 单机/魔搭单容器形态无需额外向量数据库；规模上来后可切 pgvector 不改上层代码。
4. **记忆召回**：MAGMA 记忆的语义锚点检索，与关键词/时间锚点联合召回带来源路径的上下文。
