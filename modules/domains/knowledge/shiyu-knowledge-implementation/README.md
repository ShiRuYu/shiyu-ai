# shiyu-knowledge-implementation

## 模块职责

知识引擎实现：知识空间、文档摄入/解析/分块、混合检索（向量+BM25+RRF）、评测、索引重建。

## 依赖

- 内部模块：shiyu-knowledge-contract、shiyu-shared-kernel、shiyu-agent-contract、shiyu-model-contract、shiyu-common-foundation、shiyu-common-web、shiyu-common-mybatis、shiyu-common-storage、shiyu-common-thread、shiyu-common-vector
- 外部关键依赖：Lucene（含 SmartCN）、PDFBox、POI、Jsoup、Caffeine、Sa-Token
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`KnowledgeSpaceService`、`DocumentIngestionService`、`KnowledgeEvaluationService`、`EmbeddingProvider`、`RerankProvider`

## 相关文档

- [项目根 README](../../../../README.md)
- [项目文档 docs](../../../../docs/)
