package com.shiyu.ai.education.implementation.web.dto;

import java.util.List;

/**
 * 趋势图响应：分析服务按日聚合的指标序列，前端折线图消费；
 * dates 与 values 等长且下标对齐。
 *
 * @param dates 日期标签列表，yyyy-MM-dd 字符串，升序
 * @param values 对应日期的指标值，无数据日为 0
 */
public record TrendResponse(List<String> dates, List<Double> values) {}
