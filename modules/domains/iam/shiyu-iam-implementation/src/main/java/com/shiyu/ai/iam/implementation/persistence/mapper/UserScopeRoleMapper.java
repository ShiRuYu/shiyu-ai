package com.shiyu.ai.iam.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.mybatis.datasource.DataSourceConfig;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;
import com.shiyu.ai.iam.implementation.persistence.dataobject.UserScopeRoleDO;

import org.apache.ibatis.annotations.Mapper;

import java.util.List;

/**
 * 用户-角色关系表 {@code auth_user_scope_role} 的 MyBatis-Flex Mapper（AGENT 数据源），
 * 在 BaseMapperFlex 通用增删改查之外提供按单个/多个 userId 查角色归属的默认方法。
 */
@Mapper
@UseDataSource(DataSourceConfig.AGENT)
public interface UserScopeRoleMapper extends BaseMapperFlex<UserScopeRoleDO> {

    /**
     * 按 user_id 查询该用户的全部角色归属行，不限租户作用域
     * （是否绕过租户过滤由调用方决定），未过滤状态与删除标记，也无显式排序。
     *
     * @param userId 用户 ID。
     * @return 匹配的用户-角色归属行，含其在各租户下的归属；无匹配时为空列表。
     */
    default List<UserScopeRoleDO> selectByUserId(Long userId) {
        QueryWrapper qw = QueryWrapper.create().eq(UserScopeRoleDO::getUserId, userId);
        return selectListByQuery(qw);
    }

    /**
     * 按多个用户 ID 批量查角色归属：以 user_id IN (userIds) 为条件，不限租户作用域，
     * 返回这些用户在各租户下的全部归属行。
     *
     * @param userIds 用户 ID 集合；为 null 或空时直接返回空列表、不查库。
     * @return 匹配的用户-角色归属行；无匹配时为空列表。
     */
    default List<UserScopeRoleDO> selectByUserIds(List<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) return List.of();
        QueryWrapper qw = QueryWrapper.create().in(UserScopeRoleDO::getUserId, userIds);
        return selectListByQuery(qw);
    }
}
