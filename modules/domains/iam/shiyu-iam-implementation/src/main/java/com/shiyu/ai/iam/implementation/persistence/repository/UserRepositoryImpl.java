package com.shiyu.ai.iam.implementation.persistence.repository;

import static com.mybatisflex.core.query.QueryMethods.column;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.mybatis.tenant.TenantQueryExecutor;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.iam.implementation.domain.model.RoleBO;
import com.shiyu.ai.iam.implementation.domain.model.UserBO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.RoleDO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.UserDO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.UserScopeRoleDO;
import com.shiyu.ai.iam.implementation.persistence.mapper.RoleMapper;
import com.shiyu.ai.iam.implementation.persistence.mapper.UserMapper;
import com.shiyu.ai.iam.implementation.persistence.mapper.UserScopeRoleMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 用户仓储实现：经 UserMapper 按用户名/邮箱/ID 查账号（另有只取启用账号的登录查询）、增改删用户，
 * 经用户-角色与角色表查用户拥有的角色，并判断用户是否在当前租户作用域内可见。
 */
@Component
public class UserRepositoryImpl
        implements com.shiyu.ai.iam.implementation.port.repository.UserRepository {

    /**
     * 用户表 MyBatis 映射器。
     */
    @Resource private UserMapper userMapper;

    /**
     * 用户-角色范围关系表 MyBatis 映射器。
     */
    @Resource private UserScopeRoleMapper userScopeRoleMapper;

    /**
     * 角色表 MyBatis 映射器。
     */
    @Resource private RoleMapper roleMapper;

    /** 分页查询用户列表 */
    public PageData<UserBO> selectPage(
            TenantId tenantId, Number pageNo, Number pageSize, String username) {
        if (tenantId == null || tenantId.value() <= 0) {
            throw new IllegalArgumentException("tenantId is required for user pagination");
        }
        QueryWrapper countWrapper = new QueryWrapper();
        countWrapper
                .from(UserDO.class)
                .in(UserDO::getId, buildVisibleUserIdsQuery(tenantId.value()));
        if (username != null && !username.isEmpty()) {
            countWrapper.like("username", username);
        }
        long total = userMapper.selectCountByQuery(countWrapper);

        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper
                .from(UserDO.class)
                .in(UserDO::getId, buildVisibleUserIdsQuery(tenantId.value()));
        if (username != null && !username.isEmpty()) {
            queryWrapper.like("username", username);
        }
        if (pageNo != null && pageSize != null) {
            queryWrapper.limit(
                    (pageNo.longValue() - 1) * pageSize.longValue(), pageSize.longValue());
        }

        List<UserDO> userDOs = userMapper.selectListByQuery(queryWrapper);
        List<UserBO> userBOs = MapstructUtils.convert(userDOs, UserBO.class);

        return new PageData<>(userBOs, total);
    }

    /**
     * 使用用户 ID 子查询代替直接 join 用户角色关系表。 一个用户在当前租户下有多个角色时，join 会把同一用户展开成多行， 进而导致列表重复、总数错误以及分页被重复记录占用。
     */
    private QueryWrapper buildVisibleUserIdsQuery(Long currentTenantId) {
        return QueryWrapper.create()
                .select(column(UserScopeRoleDO::getUserId))
                .from(UserScopeRoleDO.class)
                .where(UserScopeRoleDO::getTenantId)
                .eq(currentTenantId)
                .and(UserScopeRoleDO::getStatus)
                .eq(1)
                .and(UserScopeRoleDO::getDelFlag)
                .eq(0);
    }

    /** 根据用户名查询用户 */
    public UserBO selectByUsername(String username) {
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq(UserDO::getUsername, username);
        UserDO userDO = userMapper.selectOneByQuery(queryWrapper);
        return MapstructUtils.convert(userDO, UserBO.class);
    }

    /** 根据ID查询用户 */
    public UserBO selectById(Long id) {
        UserDO userDO = userMapper.selectOneById(id);
        return MapstructUtils.convert(userDO, UserBO.class);
    }

    /** 创建用户 */
    public UserBO insert(UserBO userBO) {
        UserDO userDO = MapstructUtils.convert(userBO, UserDO.class);

        // 使用 insertSelective 忽略 null 值，让数据库 DEFAULT 生效
        userMapper.insertSelective(userDO);
        userBO.setId(userDO.getId());
        return userBO;
    }

    /** 更新用户 */
    public boolean update(UserBO userBO) {
        UserDO userDO = MapstructUtils.convert(userBO, UserDO.class);
        userDO.setUpdateTime(LocalDateTime.now());
        return userMapper.update(userDO) > 0;
    }

    /** 删除用户 */
    public boolean deleteById(Long id) {
        // 用户行全局删除，其在各租户的角色分配须一并清理，不能被当前租户条件截断。
        return TenantQueryExecutor.readAcrossTenants(
                () -> {
                    userScopeRoleMapper.deleteByQuery(
                            QueryWrapper.create().where(UserScopeRoleDO::getUserId).eq(id));
                    return userMapper.deleteById(id) > 0;
                });
    }

    /** 根据用户ID查询角色列表（从 user_scope_role 去重获取） */
    public List<RoleBO> selectRolesByUserId(Long userId) {
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("userId is required for identity role lookup");
        }
        QueryWrapper qw =
                QueryWrapper.create()
                        .from(RoleDO.class)
                        .innerJoin(UserScopeRoleDO.class)
                        .on(column(RoleDO::getId).eq(column(UserScopeRoleDO::getRoleId)))
                        .where(UserScopeRoleDO::getUserId)
                        .eq(userId)
                        .and(RoleDO::getStatus)
                        .eq(1)
                        .and(RoleDO::getDelFlag)
                        .eq(0);
        qw.orderBy(RoleDO::getId);
        // 身份查询仅读取指定用户的有效角色；过滤豁免不传播到登录持久化和 Session 操作。
        List<RoleDO> roleDOs =
                TenantQueryExecutor.readAcrossTenants(() -> roleMapper.selectListByQuery(qw));
        return MapstructUtils.convert(roleDOs, RoleBO.class);
    }

    /** 根据邮箱查询用户 */
    public UserBO selectByEmail(String email) {
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq(UserDO::getEmail, email);
        UserDO userDO = userMapper.selectOneByQuery(queryWrapper);
        return MapstructUtils.convert(userDO, UserBO.class);
    }

    /** 根据用户名查询活跃用户（不含角色关联信息，方法名避免误导） 如需角色信息请额外调用 selectRolesByUserId() */
    public UserBO selectActiveUserByUsername(String username) {
        QueryWrapper qw =
                QueryWrapper.create()
                        .from(UserDO.class)
                        .where(UserDO::getUsername)
                        .eq(username)
                        .and(UserDO::getStatus)
                        .eq(1)
                        .and(UserDO::getDelFlag)
                        .eq(0);
        UserDO userDO = userMapper.selectOneByQuery(qw);
        return MapstructUtils.convert(userDO, UserBO.class);
    }

    /** 校验用户是否属于当前租户作用域。 该校验用于角色分配等写操作，不能只依赖前端传入的 userId。 */
    public boolean isUserInScope(Long userId, TenantId currentTenantId) {
        if (userId == null || currentTenantId == null || currentTenantId.value() <= 0) {
            return false;
        }
        QueryWrapper qw = QueryWrapper.create().where(UserDO::getId).eq(userId);
        qw.and(UserDO::getStatus).eq(1).and(UserDO::getDelFlag).eq(0);
        QueryWrapper assignmentQuery =
                QueryWrapper.create()
                        .from(UserScopeRoleDO.class)
                        .where(UserScopeRoleDO::getUserId)
                        .eq(userId)
                        .and(UserScopeRoleDO::getTenantId)
                        .eq(currentTenantId.value())
                        .and(UserScopeRoleDO::getStatus)
                        .eq(1)
                        .and(UserScopeRoleDO::getDelFlag)
                        .eq(0);
        return userMapper.selectCountByQuery(qw) > 0
                && userScopeRoleMapper.selectCountByQuery(assignmentQuery) > 0;
    }
}
