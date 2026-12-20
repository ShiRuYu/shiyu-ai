package com.shiyu.ai.education.implementation.domain;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 题目难度档位：1 基础、2 中等、3 困难、4 竞赛，与 QuestionBO.difficulty 的落库值一致。
 * 练习出题按学生掌握度选档，掌握度越高档位越难。
 */
@Getter
@AllArgsConstructor
public enum DifficultyLevel {
    BASIC(1, "基础", 0.40),
    MEDIUM(2, "中等", 0.40),
    HARD(3, "困难", 0.15),
    COMPETITION(4, "竞赛", 0.05);

    /** 难度编码，落库值 1-4，数值越大越难。 */
    private final int level;
    /** 中文名称，展示用。 */
    private final String name;
    /** 该档位在题量中的预设占比，四档合计为 1.0。 */
    private final double ratio;

    /**
     * 按难度编码反查档位。编码不在 1-4 内时抛 IllegalArgumentException。
     *
     * @param level 难度编码，取值 1-4。
     * @return 编码对应的难度档位。
     */
    public static DifficultyLevel fromLevel(int level) {
        for (DifficultyLevel d : values()) {
            if (d.level == level) return d;
        }
        throw new IllegalArgumentException("Invalid difficulty level: " + level);
    }
}
