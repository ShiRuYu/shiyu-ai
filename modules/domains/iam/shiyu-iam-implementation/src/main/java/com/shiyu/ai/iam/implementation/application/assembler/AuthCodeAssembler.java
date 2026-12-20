package com.shiyu.ai.iam.implementation.application.assembler;

import com.shiyu.ai.iam.implementation.api.request.AuthCodeRequest;
import com.shiyu.ai.iam.implementation.api.response.AuthCodeResponse;
import com.shiyu.ai.iam.implementation.domain.model.AuthCodeBO;

/**
 * 权限码（AuthCode）在接口层与领域层之间的字段转换：请求转 BO 时只取
 * code、name，BO 转响应时带回 id、status 与创建/更新时间。无状态工具类，
 * 入参为 {@code null} 时返回 {@code null}。
 */
public final class AuthCodeAssembler {
    private AuthCodeAssembler() {}

    /**
     * 把权限码新增/编辑请求转换为领域对象，只拷贝 code 与 name，
     * id、status、时间戳等由持久化层填充。
     *
     * @param request 权限码请求，可为 {@code null}
     * @return 仅含 code、name 的权限码 BO；request 为 {@code null} 时返回 {@code null}
     */
    public static AuthCodeBO toBO(AuthCodeRequest request) {
        if (request == null) return null;
        AuthCodeBO bo = new AuthCodeBO();
        bo.setCode(request.getCode());
        bo.setName(request.getName());
        return bo;
    }

    /**
     * 把权限码领域对象转换为接口响应，拷贝 id、code、name、status
     * 与创建/更新时间。
     *
     * @param bo 权限码领域对象，可为 {@code null}
     * @return 权限码响应对象；bo 为 {@code null} 时返回 {@code null}
     */
    public static AuthCodeResponse toResponse(AuthCodeBO bo) {
        if (bo == null) return null;
        AuthCodeResponse response = new AuthCodeResponse();
        response.setId(bo.getId());
        response.setCode(bo.getCode());
        response.setName(bo.getName());
        response.setStatus(bo.getStatus());
        response.setCreateTime(bo.getCreateTime());
        response.setUpdateTime(bo.getUpdateTime());
        return response;
    }
}
