package com.shiyu.ai.common.foundation.api;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 分页查询结果：当前页数据列表与满足条件的总记录数。
 *
 * @param <T> 列表元素类型
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("serial")
public class PageData<T> implements Serializable {
    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 列表数据 */
    private List<T> items;

    /** 总记录数 */
    private long total;
}
