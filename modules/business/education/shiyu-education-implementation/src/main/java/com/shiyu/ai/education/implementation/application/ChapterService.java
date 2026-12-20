package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.education.implementation.web.dto.ChapterResponse;
import com.shiyu.ai.education.implementation.web.request.ChapterRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 教材章节服务：维护章节树（parentId 为 0 表示根章节）及章节与知识点的关联。
 * 删除章节前必须先删其子章节；替换知识点关联为全量覆盖而非增量追加。
 */
public interface ChapterService {

    /**
     * 按标识读取单个章节。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 章节标识
     * @return 章节详情；不存在或不在本租户时为 null
     */
    ChapterResponse getById(ActorContext actor, Long id);

    /**
     * 列出某教材下的全部章节（各层级平铺，不组装成树）。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param textbookId 教材标识
     * @return 该教材的章节列表，无章节时为空列表
     */
    List<ChapterResponse> listByTextbookId(ActorContext actor, Long textbookId);

    /**
     * 列出某教材的根章节（parentId 为 0），按章节顺序升序。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param textbookId 教材标识
     * @return 根章节列表，无根章节时为空列表
     */
    List<ChapterResponse> listRootChapters(ActorContext actor, Long textbookId);

    /**
     * 取某教材的完整章节树：按 parentId 递归组装全部层级，同级按章节顺序升序。
     * 父章节不在本教材章节集合内（含 parentId 为 0 或为空）的节点作为根节点返回，不丢弃；
     * parentId 构成环时已访问节点不再重复展开，避免无限递归。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param textbookId 教材标识
     * @return 根章节列表，每个节点含其全部子孙章节（children）
     */
    List<ChapterResponse> getChapterTree(ActorContext actor, Long textbookId);

    /**
     * 列出某章节的直接子章节，不递归展开下级。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param parentId 父章节标识
     * @return 直接子章节列表，无子章节时为空列表
     */
    List<ChapterResponse> listByParentId(ActorContext actor, Long parentId);

    /**
     * 新建章节并落库。parentId、章节顺序、状态未填时分别默认 0（根章节）、0、1。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param request 章节字段，含 textbookId、name、parentId、chapterOrder、status
     * @return 落库后的章节，含生成的标识
     */
    ChapterResponse create(ActorContext actor, ChapterRequest request);

    /**
     * 覆盖更新章节的教材、名称、父章节、顺序与状态，缺省值规则与新建一致。
     * 章节不存在时抛业务异常，不会静默跳过。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 待更新的章节标识
     * @param request 更新后的章节字段
     */
    void update(ActorContext actor, Long id, ChapterRequest request);

    /**
     * 删除章节，并一并清除其知识点关联。
     * 章节不存在时抛业务异常；仍有子章节时拒绝删除并抛业务异常，须先逐层删子章节。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 待删除的章节标识
     */
    void delete(ActorContext actor, Long id);

    /**
     * 列出某章节关联的知识点标识，去重且剔除空值。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param chapterId 章节标识
     * @return 关联知识点标识列表，未关联时为空列表
     */
    List<Long> listKnowledgeIds(ActorContext actor, Long chapterId);

    /**
     * 全量替换某章节的知识点关联：先删旧关联，再按入参逐条重建（状态置 1，教材取章节所属教材）。
     * 入参为 null 表示只清空不重建；重复与 null 标识会被忽略。章节不存在时抛业务异常。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param chapterId 章节标识
     * @param knowledgeIds 替换后的知识点标识集合，可为 null 或空
     */
    void replaceKnowledgeIds(ActorContext actor, Long chapterId, List<Long> knowledgeIds);
}
