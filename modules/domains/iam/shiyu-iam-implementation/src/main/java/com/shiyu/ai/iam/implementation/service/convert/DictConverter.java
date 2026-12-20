package com.shiyu.ai.iam.implementation.service.convert;

import com.shiyu.ai.iam.implementation.domain.model.DictBO;
import com.shiyu.ai.iam.implementation.vo.DictVO;

import org.mapstruct.Mapper;
import org.mapstruct.factory.Mappers;

import java.util.List;

/**
 * 字典 BO 到 VO 的 MapStruct 转换器，只做同名字段映射
 * （status 由 Integer 转为 String），不做业务校验与租户过滤，数据范围由调用方保证。
 */
@Mapper
public interface DictConverter {

    DictConverter INSTANCE = Mappers.getMapper(DictConverter.class);

    /**
     * 把单个字典 BO 转为 VO；BO 无创建时间/更新时间，VO 对应字段为空。
     *
     * @param bo 字典业务对象，为 null 时返回 null
     * @return 字典视图对象
     */
    DictVO toVO(DictBO bo);

    /**
     * 把字典 BO 列表逐个转为 VO，保持原顺序。
     *
     * @param boList 字典业务对象列表，为 null 时返回 null
     * @return 字典视图对象列表
     */
    List<DictVO> toVOList(List<DictBO> boList);
}
