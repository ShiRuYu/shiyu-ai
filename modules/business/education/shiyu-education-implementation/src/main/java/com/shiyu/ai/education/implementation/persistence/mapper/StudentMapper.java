package com.shiyu.ai.education.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;
import com.shiyu.ai.education.implementation.persistence.dataobject.StudentDO;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * {@code edu_student} 的 MyBatis-Flex Mapper，操作 StudentDO，走 agent 数据源。
 * 通用增删改查由 BaseMapperFlex 提供；另声明 lockForStudentWrite，
 * 以 SELECT ... FOR UPDATE 在当前租户内锁定学生行，串行化同一学生的并发写入。
 */
@Mapper
@UseDataSource("agent")
public interface StudentMapper extends BaseMapperFlex<StudentDO> {
    /** 锁定当前租户的学生记录，直至所属事务结束。 */
    @Select("SELECT id FROM edu_student WHERE tenant_id = #{tenantId} AND id = #{id} FOR UPDATE")
    Long lockForStudentWrite(@Param("tenantId") long tenantId, @Param("id") long id);
}
