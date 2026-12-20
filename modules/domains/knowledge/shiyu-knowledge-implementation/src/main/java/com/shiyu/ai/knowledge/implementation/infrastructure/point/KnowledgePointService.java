package com.shiyu.ai.knowledge.implementation.infrastructure.point;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.model.KnowledgeResponse;
import com.shiyu.ai.knowledge.implementation.web.response.KnowledgeGraphResponse;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

/**
 * 知识点服务：空间内知识点的分页查询、详情、图谱邻居（前置/后续/关联）与增删改；
 * 读操作要求空间查看权限，写操作要求编辑权限。
 */
public interface KnowledgePointService {

    /**
     * 分页列出空间内知识点，可按关键词与分类过滤。
     *
     * @param actor 操作者上下文，提供租户身份并用于空间权限校验
     * @param spaceId 知识空间标识
     * @param pageNum 页码
     * @param pageSize 每页条数（实现侧上限 100）
     * @param keyword 名称等字段的关键词过滤，可为空
     * @param category 分类过滤，可为空
     * @return 当前页知识点视图与总条数
     */
    PageData<PointView> page(
            ActorContext actor,
            Long spaceId,
            int pageNum,
            int pageSize,
            String keyword,
            String category);

    /**
     * 取单个知识点详情。
     *
     * @param actor 操作者上下文，提供租户身份并用于空间权限校验
     * @param pointId 知识点标识
     * @return 知识点视图；不存在或无权查看时抛业务异常
     */
    PointView get(ActorContext actor, Long pointId);

    /**
     * 取单个知识点的对外响应形态（契约模型），字段同详情视图，邻居列表为空。
     *
     * @param actor 操作者上下文，提供租户身份并用于空间权限校验
     * @param pointId 知识点标识
     * @return 知识点契约响应；不存在或无权查看时抛业务异常
     */
    KnowledgeResponse getResponse(ActorContext actor, Long pointId);

    /**
     * 取知识点的图谱视图：自身信息加前置、后续与关联三组邻居。
     *
     * @param actor 操作者上下文，提供租户身份并用于空间权限校验
     * @param pointId 知识点标识
     * @return 图谱响应；知识点不存在或无权查看时抛业务异常
     */
    KnowledgeGraphResponse graph(ActorContext actor, Long pointId);

    /**
     * 在空间内新建知识点，编码在空间内须唯一，新建后登记到知识图。
     *
     * @param actor 操作者上下文，须有空间编辑权限
     * @param spaceId 知识空间标识
     * @param request 编码、名称、描述、难度、分类与标签
     * @return 新建知识点的视图；编码重复时抛业务异常
     */
    PointView create(ActorContext actor, Long spaceId, CreatePointRequest request);

    /**
     * 更新知识点：请求中为 {@code null} 的字段保持原值，名称为空白时亦不覆盖；编码不可改。
     *
     * @param actor 操作者上下文，须有知识点所属空间的编辑权限
     * @param pointId 知识点标识
     * @param request 名称、描述、难度、分类与标签（均可为 {@code null} 表示不改）
     * @return 更新后的知识点视图
     */
    PointView update(ActorContext actor, Long pointId, UpdatePointRequest request);

    /**
     * 删除知识点，并一并清除其全部关系边与文档关联、使知识图缓存失效。
     *
     * @param actor 操作者上下文，须有知识点所属空间的编辑权限
     * @param pointId 知识点标识
     */
    void delete(ActorContext actor, Long pointId);

    /**
     * 知识点视图：标识、所属空间、编码、名称、描述、难度、分类与标签。
     */
    record PointView(
            Long id,
            Long spaceId,
            String code,
            String name,
            String description,
            Integer difficultyLevel,
            String category,
            String tags) {}

    /**
     * 新建知识点请求：编码与名称必填，难度取值 1–100，描述、分类与标签可选。
     */
    record CreatePointRequest(
            @NotBlank String code,
            @NotBlank String name,
            String description,
            @Min(1) @Max(100) Integer difficultyLevel,
            String category,
            String tags) {}

    /**
     * 更新知识点请求：各字段为 {@code null} 表示不修改，难度取值 1–100；不含编码，编码不可改。
     */
    record UpdatePointRequest(
            String name,
            String description,
            @Min(1) @Max(100) Integer difficultyLevel,
            String category,
            String tags) {}
}
