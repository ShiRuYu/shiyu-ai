package com.shiyu.ai.common.foundation;

/**
 * 常用字符、空白符、编码名与协议前缀的字符串常量集合，不可实例化。
 *
 * <p>供字符串拼接、拆分与替换时引用，避免散落的字面量。
 */
public class CharConstants {

    private CharConstants() {
        // 私有构造，防止实例化
    }

    // ========================= 标点符号 =========================
    /** 空字符串。 */
    public static final String EMPTY = "";
    /** 逗号。 */
    public static final String COMMA = ",";
    /** 句号。 */
    public static final String PERIOD = ".";
    /** 分号。 */
    public static final String SEMICOLON = ";";
    /** 冒号。 */
    public static final String COLON = ":";
    /** 感叹号。 */
    public static final String EXCLAMATION = "!";
    /** 问号。 */
    public static final String QUESTION = "?";
    /** 破折号。 */
    public static final String DASH = "-";
    /** 下划线。 */
    public static final String UNDERSCORE = "_";
    /** 斜杠。 */
    public static final String SLASH = "/";
    /** 反斜杠。 */
    public static final String BACKSLASH = "\\";
    /** 竖线。 */
    public static final String PIPE = "|";
    /** @符号。 */
    public static final String AT = "@";
    /** #符号。 */
    public static final String HASH = "#";
    /** $符号。 */
    public static final String DOLLAR = "$";
    /** %符号。 */
    public static final String PERCENT = "%";
    /** &符号。 */
    public static final String AMPERSAND = "&";
    /** *符号。 */
    public static final String ASTERISK = "*";
    /** 左括号。 */
    public static final String LEFT_PAREN = "(";
    /** 右括号。 */
    public static final String RIGHT_PAREN = ")";
    /** 左大括号。 */
    public static final String LEFT_BRACE = "{";
    /** 右大括号。 */
    public static final String RIGHT_BRACE = "}";
    /** 左中括号。 */
    public static final String LEFT_BRACKET = "[";
    /** 右中括号。 */
    public static final String RIGHT_BRACKET = "]";
    /** 双引号。 */
    public static final String QUOTE = "\"";
    /** 单引号。 */
    public static final String SINGLE_QUOTE = "'";
    /** 小于号。 */
    public static final String LESS_THAN = "<";
    /** 大于号。 */
    public static final String GREATER_THAN = ">";
    /** 波浪号。 */
    public static final String TILDE = "~";
    /** 反引号。 */
    public static final String BACKTICK = "`";
    /** 省略号。 */
    public static final String ELLIPSIS = "…";

    // ========================= 空白符 =========================
    /** 空格。 */
    public static final String SPACE = " ";
    /** 制表符。 */
    public static final String TAB = "\t";
    /** 换行符。 */
    public static final String NEWLINE = "\n";
    /** 回车符。 */
    public static final String CARRIAGE_RETURN = "\r";

    // ========================= 字符编码 =========================
    /** UTF-8 编码名。 */
    public static final String UTF8 = "UTF-8";
    /** GBK 编码名。 */
    public static final String GBK = "GBK";

    // ========================= URL / 协议 =========================
    /** www. 前缀。 */
    public static final String WWW = "www.";
    /** http:// 前缀。 */
    public static final String HTTP = "http://";
    /** https:// 前缀。 */
    public static final String HTTPS = "https://";

    // ========================= 通用标识 =========================
    /** 成功标识 "0"。 */
    public static final String SUCCESS = "0";
    /** 失败标识 "1"。 */
    public static final String FAIL = "1";
}
