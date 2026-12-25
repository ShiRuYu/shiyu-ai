# shiyu-education-implementation

## 模块职责

智能教育业务实现：课程/章节/题目/考试/练习/学习分析/推荐/资源/复习与 AI 辅学。

## 依赖

- 内部模块：shiyu-education-contract、shiyu-shared-kernel、shiyu-agent-contract、shiyu-model-contract、shiyu-knowledge-contract、shiyu-common-foundation、shiyu-common-web、shiyu-common-mybatis、shiyu-common-storage
- 外部关键依赖：Sa-Token、Spring Web
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`CourseService`、`ChapterService`、`QuestionService`、`ExamService`、`ExamTakingService`、`StudentLearningService`、`AnalyticsService`、`RecommendationService`

## 相关文档

- [项目根 README](../../../../README.md)
- [项目文档 docs](../../../../docs/)
