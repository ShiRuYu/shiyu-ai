package com.shiyu.ai.knowledge.implementation.infrastructure.rag;

import com.shiyu.ai.knowledge.implementation.application.port.rag.ChunkSplitter;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 中文文本分块器：先按标题行（Markdown 标题、第X章/节、数字与中文序号）切节，无标题时
 * 按空行切段；超限段落再按句切、单句仍超限时按 token 上限硬切；最后把小段合并到
 * 300–800 token 的分块，相邻块保留约 50 token 重叠。token 估算口径：汉字计 1，
 * ASCII 词计 1，词内字符与空白计 0。
 */
@Slf4j
@Component
public class ChineseChunkSplitter implements ChunkSplitter {

    /**
     * 单块 token 上限：段落合并与硬切都以此为界。
     */
    private static final int MAX_TOKENS = 800;
    /**
     * 单块 token 下限：合并时未达下限的块不提前收尾，继续并入后续段落。
     */
    private static final int MIN_TOKENS = 300;
    /**
     * 相邻分块的重叠 token 预算：下一块开头带上上一块尾部约此量的文本。
     */
    private static final int OVERLAP_TOKENS = 50;

    private static final Pattern HEADING_PATTERN =
            Pattern.compile(
                    "^(#{1,6}\\s+|第[一二三四五六七八九十百千]+[章节篇部]|\\d+\\.\\s+|[一二三四五六七八九十]+[、\\.])",
                    Pattern.MULTILINE);

    private static final Pattern PARAGRAPH_PATTERN = Pattern.compile("\\n\\s*\\n|\\r\\n\\s*\\r\\n");

    /**
     * 把文本切成带重叠的分块：先按标题切节（切不出多节时按空行切段），超限段落按句或
     * 硬切到上限内，再合并小段到 300–800 token 并为相邻块添加约 50 token 重叠。
     *
     * @param text 待分块文本，可为 {@code null} 或空白（此时返回空列表）
     * @return 分块列表，每块含文本、序号与在原文中的起止位置
     */
    @Override
    public List<Chunk> split(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }

        List<String> paragraphs = splitByHeadings(text);
        if (paragraphs.size() <= 1) {
            paragraphs = splitByParagraphs(text);
        }

        return mergeChunks(splitOversizedParagraphs(paragraphs));
    }

    /**
     * 超大段落必须先切小：否则单个段落会原样成为一个超大分块，无论它有多少 token。
     * 按句切分，单句仍超限时按 token 上限硬切；不超过上限的段落原样保留。
     */
    private List<String> splitOversizedParagraphs(List<String> paragraphs) {
        List<String> pieces = new ArrayList<>();
        for (String para : paragraphs) {
            if (estimateTokens(para) <= MAX_TOKENS) {
                pieces.add(para);
                continue;
            }
            pieces.addAll(splitOversizedParagraph(para));
        }
        return pieces;
    }

    private static final Pattern SENTENCE_PATTERN =
            Pattern.compile("[^。！？；.!?;\n]+[。！？；.!?;\n]?");

    private List<String> splitOversizedParagraph(String para) {
        List<String> pieces = new ArrayList<>();
        Matcher sentences = SENTENCE_PATTERN.matcher(para);
        StringBuilder current = new StringBuilder();
        while (sentences.find()) {
            String sentence = sentences.group();
            if (estimateTokens(sentence) > MAX_TOKENS) {
                if (!current.isEmpty()) {
                    pieces.add(current.toString());
                    current = new StringBuilder();
                }
                pieces.addAll(hardSplitByTokens(sentence));
                continue;
            }
            if (!current.isEmpty()
                    && estimateTokens(current.toString()) + estimateTokens(sentence)
                            > MAX_TOKENS) {
                pieces.add(current.toString());
                current = new StringBuilder();
            }
            current.append(sentence);
        }
        if (!current.isEmpty()) {
            pieces.add(current.toString());
        }
        if (pieces.isEmpty()) {
            pieces.addAll(hardSplitByTokens(para));
        }
        return pieces;
    }

    /**
     * 单句仍超限时按字符硬切，每片的 token 估算不超过上限；与 estimateTokens 共用同一计价口径。
     */
    private List<String> hardSplitByTokens(String text) {
        List<String> pieces = new ArrayList<>();
        int start = 0;
        int tokens = 0;
        boolean inWord = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            int cost = tokenCost(c, inWord);
            if (tokens + cost > MAX_TOKENS && i > start) {
                pieces.add(text.substring(start, i));
                start = i;
                tokens = 0;
                inWord = false;
                cost = tokenCost(c, false);
            }
            tokens += cost;
            inWord = nextInWord(c, inWord);
        }
        if (start < text.length()) {
            pieces.add(text.substring(start));
        }
        return pieces;
    }

    /** 与 estimateTokens 同口径的单字符 token 价：中文 1，ASCII 词首 1，词内与空白 0。 */
    private static int tokenCost(char c, boolean inWord) {
        if (c >= 0x4E00 && c <= 0x9FFF) return 1;
        if (Character.isWhitespace(c)) return 0;
        return inWord ? 0 : 1;
    }

    private static boolean nextInWord(char c, boolean inWord) {
        if (c >= 0x4E00 && c <= 0x9FFF) return false;
        if (Character.isWhitespace(c)) return false;
        return true;
    }

    private List<String> splitByHeadings(String text) {
        List<String> sections = new ArrayList<>();
        Matcher matcher = HEADING_PATTERN.matcher(text);
        int lastEnd = 0;
        String lastHeading = "";

        while (matcher.find()) {
            if (matcher.start() > lastEnd) {
                String body = text.substring(lastEnd, matcher.start()).trim();
                if (!body.isEmpty()) {
                    sections.add(lastHeading + body);
                }
            }
            lastHeading = matcher.group().trim() + "\n";
            lastEnd = matcher.start();
        }

        if (lastEnd < text.length()) {
            String body = text.substring(lastEnd).trim();
            if (!body.isEmpty()) {
                sections.add(lastHeading + body);
            }
        }

        return sections;
    }

    private List<String> splitByParagraphs(String text) {
        List<String> paragraphs = new ArrayList<>();
        String[] parts = PARAGRAPH_PATTERN.split(text);
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                paragraphs.add(trimmed);
            }
        }
        if (paragraphs.isEmpty()) {
            paragraphs.add(text.trim());
        }
        return paragraphs;
    }

    private List<Chunk> mergeChunks(List<String> paragraphs) {
        List<Chunk> chunks = new ArrayList<>();
        int pos = 0;
        int index = 0;
        StringBuilder current = new StringBuilder();
        int chunkStart = 0;

        for (String para : paragraphs) {
            int paraTokens = estimateTokens(para);

            if (current.length() > 0
                    && estimateTokens(current.toString()) + paraTokens > MAX_TOKENS) {
                if (estimateTokens(current.toString()) >= MIN_TOKENS || chunks.isEmpty()) {
                    chunks.add(new Chunk(current.toString().trim(), index++, chunkStart, pos));
                    chunkStart = Math.max(0, pos - getOverlapChars(current.toString()));
                    current = new StringBuilder();
                    if (chunkStart > 0) {
                        String overlap =
                                trimOverlapToTokenBudget(
                                        getOverlapText(paragraphs, chunkStart, pos));
                        current.append(overlap);
                    }
                }
            }

            if (current.length() == 0) {
                chunkStart = pos;
            }
            current.append(para).append("\n");
            pos += para.length() + 1;
        }

        if (!current.isEmpty()) {
            chunks.add(new Chunk(current.toString().trim(), index, chunkStart, pos));
        }

        log.debug("ChunkSplitter: {} chars → {} chunks", pos, chunks.size());
        return chunks;
    }

    private int getOverlapChars(String text) {
        int totalTokens = estimateTokens(text);
        if (totalTokens <= 0) return 0;
        int charsPerToken = text.length() / totalTokens;
        return Math.min(OVERLAP_TOKENS * charsPerToken, text.length() / 2);
    }

    /**
     * 取上一分块尾部 [startPos, endPos) 这一段作为下一块的重叠区。
     * 注意只能取已处理部分的切片：整片追加会把结束位置在 startPos 之后的片（含尚未处理到的后续片）
     * 整个塞回来，导致分块比原段落还大、内容重复。
     */
    private String getOverlapText(List<String> paragraphs, int startPos, int endPos) {
        int pos = 0;
        StringBuilder overlap = new StringBuilder();
        for (String p : paragraphs) {
            int end = pos + p.length();
            if (end > startPos && pos < endPos) {
                int from = Math.max(startPos - pos, 0);
                int to = Math.min(p.length(), endPos - pos);
                if (to > from) {
                    overlap.append(p, from, to).append("\n");
                }
            }
            pos += p.length() + 1;
        }
        return overlap.toString();
    }

    /**
     * 把重叠区裁到不超过 OVERLAP_TOKENS：按字符数估算的重叠区在中英文混排时可能超过预算
     * （整块平均每个 token 多个字符，但尾部恰好是中文密集区），这里按实际 token 价从前往后裁掉多余部分。
     */
    private String trimOverlapToTokenBudget(String overlap) {
        int start = 0;
        while (start < overlap.length()
                && estimateTokens(overlap.substring(start)) > OVERLAP_TOKENS) {
            start++;
        }
        return overlap.substring(start);
    }

    @Override
    public int estimateTokens(String text) {
        if (text == null || text.isEmpty()) return 0;
        int tokens = 0;
        boolean inWord = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            tokens += tokenCost(c, inWord);
            inWord = nextInWord(c, inWord);
        }
        return tokens;
    }
}
