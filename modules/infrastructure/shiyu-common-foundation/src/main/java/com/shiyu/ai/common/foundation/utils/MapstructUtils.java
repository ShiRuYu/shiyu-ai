package com.shiyu.ai.common.foundation.utils;

import io.github.linpeilie.Converter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Bean 映射工具：经 Spring 容器中的 linpeilie Converter 做对象/集合/Map 互转，
 * Converter 首次使用时懒加载并缓存；源或目标为空时返回 null。
 */
public class MapstructUtils {

    /** 懒加载并缓存的 Bean 映射转换器。 */
    private static volatile Converter CONVERTER;

    private static Converter getConverter() {
        if (CONVERTER == null) {
            synchronized (MapstructUtils.class) {
                if (CONVERTER == null) {
                    CONVERTER = SpringUtils.getBean(Converter.class);
                }
            }
        }
        return CONVERTER;
    }

    /**
     * 将 T 类型对象，转换为 desc 类型的对象并返回
     *
     * @param source 数据来源实体
     * @param desc 描述对象 转换后的对象
     * @return desc
     */
    public static <T, V> V convert(T source, Class<V> desc) {
        if (ObjectUtils.isNull(source)) {
            return null;
        }
        if (ObjectUtils.isNull(desc)) {
            return null;
        }
        return getConverter().convert(source, desc);
    }

    /**
     * 将 T 类型对象，按照配置的映射字段规则，给 desc 类型的对象赋值并返回 desc 对象
     *
     * @param source 数据来源实体
     * @param desc 转换后的对象
     * @return desc
     */
    public static <T, V> V convert(T source, V desc) {
        if (ObjectUtils.isNull(source)) {
            return null;
        }
        if (ObjectUtils.isNull(desc)) {
            return null;
        }
        return getConverter().convert(source, desc);
    }

    /**
     * 将 T 类型的集合，转换为 desc 类型的集合并返回
     *
     * @param sourceList 数据来源实体列表
     * @param desc 描述对象 转换后的对象
     * @return desc
     */
    public static <T, V> List<V> convert(List<T> sourceList, Class<V> desc) {
        if (ObjectUtils.isNull(sourceList)) {
            return null;
        }
        if (sourceList.isEmpty()) {
            return new ArrayList<>();
        }
        return getConverter().convert(sourceList, desc);
    }

    /**
     * 将 Map 转换为 beanClass 类型的集合并返回
     *
     * @param map 数据来源
     * @param beanClass bean类
     * @return bean对象
     */
    public static <T> T convert(Map<String, Object> map, Class<T> beanClass) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        if (ObjectUtils.isNull(beanClass)) {
            return null;
        }
        return getConverter().convert(map, beanClass);
    }
}
