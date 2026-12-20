package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.education.implementation.web.dto.ResourceResponse;
import com.shiyu.ai.education.implementation.web.request.ResourceRequest;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 学习资源服务：维护资源条目（类型、学科、年级、难度、封面与访问地址），
 * 供按学科/类型检索、分页浏览，以及推荐逻辑全量取用。状态未填时默认 1。
 */
public interface ResourceService {

    /**
     * 按标识读取单个学习资源。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 资源标识
     * @return 资源详情；不存在或不在本租户时为 null
     */
    ResourceResponse getById(ActorContext actor, Long id);

    /**
     * 列出某学科编码下的全部学习资源，不分页。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param subjectCode 学科编码
     * @return 该学科的资源列表，无匹配时为空列表
     */
    List<ResourceResponse> listBySubjectCode(ActorContext actor, String subjectCode);

    /**
     * 列出指定类型的学习资源，不分页；类型为自由字符串，按原值匹配。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param type 资源类型
     * @return 该类型的资源列表，无匹配时为空列表
     */
    List<ResourceResponse> listByType(ActorContext actor, String type);

    /**
     * 分页列出本租户学习资源。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param pageNum 页码
     * @param pageSize 每页条数
     * @return 当前页资源及总条数
     */
    PageData<ResourceResponse> page(ActorContext actor, int pageNum, int pageSize);

    /**
     * 新建学习资源并落库，状态未填时默认 1。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param resource 资源字段，含 name、type、subjectCode、grade、difficulty、coverUrl、url、description、status
     * @return 落库后的资源，含生成的标识
     */
    ResourceResponse create(ActorContext actor, ResourceRequest resource);

    /**
     * 按请求中的标识覆盖更新资源字段；状态未填时保留原值。
     * 资源不存在时抛业务异常。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param resource 资源字段，id 指定待更新资源
     */
    void update(ActorContext actor, ResourceRequest resource);

    /**
     * 列出本租户全部学习资源，不分页，主要供推荐逻辑在内存中筛选。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @return 全部资源列表，无资源时为空列表
     */
    List<ResourceResponse> listAll(ActorContext actor);

    /**
     * 按标识删除学习资源并级联清理知识点关联；资源不存在时抛业务异常。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param id 待删除的资源标识
     */
    void deleteById(ActorContext actor, Long id);
}
