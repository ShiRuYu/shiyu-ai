package com.shiyu.ai.knowledge.contract.api;

import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.model.KnowledgeResponse;
import java.util.List;

/**
 * 跨域只读获取知识点的端口，含学生辅导用的教育空间知识点列表与单点读取。
 */
public interface KnowledgePointPort {

    /**
     * 查询指定知识点的知识响应。
     *
     * @param actor 提供租户隔离与知识点所在空间的可见性校验
     * @param pointId 知识点 ID
     * @return 知识点响应
     */
    KnowledgeResponse getResponse(ActorContext actor, Long pointId);

    /** 列出租户可见教育空间中的有效知识点，供学生辅导使用。 */
    List<KnowledgeResponse> listStudentEducationPoints(ActorContext actor);

    /** 读取一个租户可见的教育知识点，并拒绝私有或其他租户的知识点。 */
    KnowledgeResponse getStudentEducationPoint(ActorContext actor, Long pointId);
}
