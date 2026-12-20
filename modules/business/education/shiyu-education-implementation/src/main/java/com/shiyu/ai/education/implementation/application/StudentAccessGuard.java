package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.education.implementation.domain.model.StudentBO;
import com.shiyu.ai.education.implementation.domain.port.repository.StudentRepository;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

/**
 * 学生数据访问守卫：校验调用方传入的 {@code studentId} 与登录用户的绑定关系，
 * 供 Web 控制器在每个携带 {@code studentId} 的入口调用。
 *
 * <p>放行规则：平台管理员（{@code platformAdmin}）与 {@code super}/{@code admin}
 * 角色可代查任意学生（入口另有 {@code @SaCheckPermission} 权限码把关，教师/管理员
 * 代查走此路）；其余登录用户仅当学生档案的 {@code userId}（本人）或
 * {@code parentId}（家长）等于登录用户时放行。学生不存在（含跨租户）与不匹配
 * 统一抛 {@link ServiceException} 拒绝，不区分两种情形，避免借此枚举学生档案。
 *
 * <p>仅约束 HTTP 入口：内部 Agent/服务调用不走控制器，不受此守卫影响。
 */
@Component
@RequiredArgsConstructor
public class StudentAccessGuard {

    /** 学生档案存取端口，按登录租户定位档案核对绑定关系。 */
    private final StudentRepository studentRepository;

    /**
     * 校验登录用户是否有权访问指定学生的数据，无权时抛业务异常拒绝。
     *
     * @param actor 登录上下文，租户与用户取自此处
     * @param studentId 调用方传入的目标学生 ID（查询参数或请求体）
     * @throws ServiceException 学生不存在或与登录用户无绑定关系时
     */
    public void requireAccess(ActorContext actor, Long studentId) {
        if (actor.platformAdmin()
                || "super".equals(actor.activeRoleCode())
                || "admin".equals(actor.activeRoleCode())) {
            return;
        }
        StudentBO student =
                studentId == null
                        ? null
                        : studentRepository.selectById(actor.tenantId(), studentId);
        long userId = actor.userId().value();
        if (student == null
                || (!Long.valueOf(userId).equals(student.getUserId())
                        && !Long.valueOf(userId).equals(student.getParentId()))) {
            throw new ServiceException("无权访问该学生数据");
        }
    }
}
