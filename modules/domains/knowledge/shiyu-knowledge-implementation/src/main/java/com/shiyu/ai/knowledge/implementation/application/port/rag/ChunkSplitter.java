package com.shiyu.ai.knowledge.implementation.application.port.rag;

import java.util.List;

/**
 * 文本分块端口：把解析后的文档正文切成带原文偏移的片段供向量化入库，并提供与分块决策同一口径的 token
 * 估算。
 */
public interface ChunkSplitter {

    /**
     * 把正文切成片段序列，每片带序号与在原文中的起止偏移；实现按段落/句子边界切分并控制单片 token 上
     * 限与相邻重叠。
     *
     * @param text 待分块的文档正文
     * @return 片段列表，按原文顺序排列
     */
    List<Chunk> split(String text);

    /**
     * 按与分块相同的口径估算文本的 token 数；分块决策与入库 tokenCount 必须共用该口径，不得各自另算。
     *
     * @param text 待估算的文本
     * @return 文本的估算 token 数
     */
    int estimateTokens(String text);

    /**
     * 文本片段：片段内容、序号及在原文中的起止偏移。
     */
    record Chunk(String content, int index, int startPos, int endPos) {}
}
