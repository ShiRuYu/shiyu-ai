package com.shiyu.ai.agent.contract.runtime;

/**
 * 上下文片段的引用出处：随检索结果一并返回，供回答标注来源、前端跳转原文。
 *
 * @param title 来源标题，可为 null
 * @param uri 来源地址或内部定位 URI，可为 null
 * @param locator 文档内定位（如页码、章节、块序号），可为 null
 * @param checksum 来源内容校验和，用于判断引用是否已过期，可为 null
 */
public record ContextCitation(String title, String uri, String locator, String checksum) {}
