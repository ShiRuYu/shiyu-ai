package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.education.implementation.web.dto.TextbookResponse;
import com.shiyu.ai.education.implementation.web.request.TextbookRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 教材服务：维护教材条目（学科、年级、出版社、ISBN），章节树挂在教材之下。
 * 状态未填时默认 1；更新时状态未填保留原值。
 */
public interface TextbookService {

    /**
     * 按标识读取单本教材。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 教材标识
     * @return 教材详情；不存在或不在本租户时为 null
     */
    TextbookResponse getById(ActorContext actor, Long id);

    /**
     * 列出同时匹配学科与年级的教材，不分页。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param subjectCode 学科编码
     * @param grade 年级
     * @return 匹配的教材列表，无匹配时为空列表
     */
    List<TextbookResponse> listBySubjectAndGrade(
            ActorContext actor, String subjectCode, Integer grade);

    /**
     * 分页列出本租户教材。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param pageNum 页码
     * @param pageSize 每页条数
     * @return 当前页教材及总条数
     */
    PageData<TextbookResponse> page(ActorContext actor, int pageNum, int pageSize);

    /**
     * 新建教材并落库，状态未填时默认 1。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param textbook 教材字段，含 name、subjectCode、grade、publisher、isbn、status
     * @return 落库后的教材，含生成的标识
     */
    TextbookResponse create(ActorContext actor, TextbookRequest textbook);

    /**
     * 按请求中的标识覆盖更新教材字段；状态未填时保留原值。
     * 教材不存在时抛业务异常。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param textbook 教材字段，id 指定待更新教材
     */
    void update(ActorContext actor, TextbookRequest textbook);

    /**
     * 按标识删除教材并级联清理知识点关联；教材不存在、或仍有章节/课程引用时抛业务异常拒绝删除。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 待删除的教材标识
     */
    void deleteById(ActorContext actor, Long id);
}
