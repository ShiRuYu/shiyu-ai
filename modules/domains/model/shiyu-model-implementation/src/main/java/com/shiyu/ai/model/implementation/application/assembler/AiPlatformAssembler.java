package com.shiyu.ai.model.implementation.application.assembler;

import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.model.implementation.domain.model.AiPlatformBO;
import com.shiyu.ai.model.implementation.web.request.AiPlatformRequest;
import com.shiyu.ai.model.implementation.web.response.AiPlatformResponse;

/**
 * AI 平台在 Web 请求/响应与领域对象之间的同名属性转换工具，无状态、不可实例化。
 */
public final class AiPlatformAssembler {
    private AiPlatformAssembler() {}

    /**
     * 把创建/更新请求转换为领域对象，同名字段直接映射。
     *
     * @param request AI 平台请求参数
     * @return 待落库的AI 平台领域对象
     */
    public static AiPlatformBO toBO(AiPlatformRequest request) {
        return MapstructUtils.convert(request, AiPlatformBO.class);
    }

    /**
     * 把领域对象转换为响应数据，同名字段直接映射。
     *
     * @param bo AI 平台领域对象
     * @return 返回给调用方的AI 平台响应
     */
    public static AiPlatformResponse toResponse(AiPlatformBO bo) {
        return MapstructUtils.convert(bo, AiPlatformResponse.class);
    }
}
