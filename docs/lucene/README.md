# Lucene

版本：10.6.1（根 `pom.xml` 的 `lucene.version`，含 backward-codecs）

## 作用

Java 全文检索库：倒排索引 + 相关性打分。核心概念：`Analyzer`（分词，中文用 SmartChineseAnalyzer）、`Document` / `Field`（索引文档与字段）、`IndexWriter`（写索引、commit 刷盘）、`Directory`（索引存储，NIOFSDirectory 落盘）、`IndexSearcher` + `Query`（TermQuery/BooleanQuery 等检索）、BM25Similarity（默认打分）、高亮（Highlighter 生成命中片段）。

## 怎么使用

- 建索引：`IndexWriterConfig(analyzer)` 打开 IndexWriter，`addDocument(doc)` 后 `commit()`；更新用 `updateDocument(term, doc)`，删除用 `deleteDocuments(term)`。
- 检索：`DirectoryReader.open(directory)` → `IndexSearcher`，`search(query, topK)` 返回 ScoreDoc（docId + BM25 分）。
- 分词一致性：索引与查询必须用同一 Analyzer，中文场景 SmartChineseAnalyzer 做词切分。
- 索引版本管理：新索引写暂存目录，校验后原子切换目录指针，旧版本保留回滚。

## 项目中哪里引用

仅 `shiyu-knowledge-implementation`：

- `infrastructure/index/adapter/HybridSearchEngine.java`：混合检索引擎，Lucene 全文召回（SmartChineseAnalyzer + BM25 + 高亮片段）与向量召回做 RRF 融合（k=60，见 `application.yml` 的 `shiyu.knowledge.index.rrf-k`），可选重排。
- `infrastructure/index/adapter/EmbeddedIndexStorage.java`：索引目录管理（按租户/空间/版本隔离、staging 暂存、原子切换、空闲关闭）。

## 起到的功能

1. **关键词召回**：知识块标题+正文中文分词索引，BM25 打分召回，补向量检索对专名/术语/精确词的短板。
2. **混合检索**：KEYWORD / VECTOR / HYBRID 三种模式，HYBRID 默认；两路结果 RRF 融合后截断，生成带 `[cN]` 编号的引用上下文供 LLM 回答溯源。
3. **命中高亮**：返回高亮片段，前端安全渲染为 `<mark>`。
4. **索引生命周期**：文档发布/删除增量更新、全量重建走 staging + 原子切换、索引文件缺失时降级为纯向量召回不中断 Agent 链。
