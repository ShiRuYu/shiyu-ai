package com.shiyu.ai.model.implementation.application.assembler;

import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.model.implementation.domain.model.AiModelBO;
import com.shiyu.ai.model.implementation.web.request.AiModelRequest;
import com.shiyu.ai.model.implementation.web.response.AiModelResponse;

/**
 * AI 模型在 Web 请求/响应与领域对象之间的同名属性转换工具，无状态、不可实例化。
 */
public final class AiModelAssembler {
    private AiModelAssembler() {}

    /**
     * 把创建/更新请求转换为领域对象，同名字段直接映射。
     *
     * @param request AI 模型请求参数
     * @return 待落库的AI 模型领域对象
     */
    public static AiModelBO toBO(AiModelRequest request) {
        return MapstructUtils.convert(request, AiModelBO.class);
    }

    /**
     * 把领域对象转换为响应数据，同名字段直接映射。
     *
     * @param bo AI 模型领域对象
     * @return 返回给调用方的AI 模型响应
     */
    public static AiModelResponse toResponse(AiModelBO bo) {
        return MapstructUtils.convert(bo, AiModelResponse.class);
    }
}
