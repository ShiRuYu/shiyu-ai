package com.shiyu.ai.composition.database;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 把 H2 源脚本在启动时转换为 PostgreSQL 方言，仓库只保留 H2 一份脚本。
 *
 * <p>转换规则移植自已删除的离线生成器 {@code generate-postgresql-baseline.py}：双引号标识符转小写、
 * 去掉 {@code PUBLIC.} 前缀、类型映射（CLOB/BLOB/TINYINT/DOUBLE 等）、去掉 H2 专有子句
 * （CACHED、DEFAULT ON NULL、NULLS DISTINCT/FIRST/LAST、ON UPDATE CURRENT_TIMESTAMP、COMMENT），
 * 并为自动更新时间列生成 PostgreSQL 触发器、为显式种子 ID 生成 identity 序列推进脚本。
 *
 * <p>与离线生成器的区别：转换前先把单引号字符串与注释掩码为占位符，规则只作用于代码段，
 * 种子字符串原文不会被误转（例如字符串里出现 CLOB、public. 时保持不变）；COMMENT 子句连同其
 * 字符串占位符一并删除。
 */
final class H2ToPostgresqlConverter {

    /** 字符串/注释占位符的起止标记，选用私用区字符避免与脚本内容冲突。 */
    private static final char MASK_START = '\uE000';

    private static final char MASK_END = '\uE001';

    private static final Pattern QUOTED_IDENTIFIER =
            Pattern.compile("\"([A-Za-z_][A-Za-z0-9_]*)\"");

    private static final Pattern CREATE_TABLE = Pattern.compile(
            "^\\s*CREATE\\s+(?:CACHED\\s+)?TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?"
                    + "(?:\"PUBLIC\"\\.)?\"([A-Za-z_][A-Za-z0-9_]*)\"",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern CREATE_TABLE_ANYWHERE = Pattern.compile(
            "CREATE\\s+(?:CACHED\\s+)?TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?"
                    + "(?:\"PUBLIC\"\\.)?\"([A-Za-z_][A-Za-z0-9_]*)\"",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern ON_UPDATE = Pattern.compile(
            "\\bON\\s+UPDATE\\s+CURRENT_TIMESTAMP\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern LEADING_QUOTED_COLUMN =
            Pattern.compile("^\\s*\"([A-Za-z_][A-Za-z0-9_]*)\"");

    private H2ToPostgresqlConverter() {}

    /** 转换一份 H2 脚本（建表/种子）为 PostgreSQL 方言。 */
    static String convert(String text) {
        List<String> masked = new ArrayList<>();
        String code = maskStringsAndComments(text, masked);
        code = replaceAll(code, QUOTED_IDENTIFIER, match -> "\""
                + match.group(1).toLowerCase(Locale.ROOT) + "\"");
        code = replaceAll(code, Pattern.compile("\"public\"\\.|\\bpublic\\.", Pattern.CASE_INSENSITIVE), "");
        code = replaceAll(code, Pattern.compile("\\bCREATE\\s+CACHED\\s+TABLE\\b", Pattern.CASE_INSENSITIVE), "CREATE TABLE");
        code = replaceAll(code, Pattern.compile("\\bDEFAULT\\s+ON\\s+NULL\\b", Pattern.CASE_INSENSITIVE), "");
        code = replaceAll(code, Pattern.compile("\\bCHARACTER\\s+LARGE\\s+OBJECT\\b", Pattern.CASE_INSENSITIVE), "TEXT");
        code = replaceAll(code, Pattern.compile("\\bBINARY\\s+LARGE\\s+OBJECT\\b", Pattern.CASE_INSENSITIVE), "BYTEA");
        code = replaceAll(code, Pattern.compile("\\bCLOB\\b", Pattern.CASE_INSENSITIVE), "TEXT");
        code = replaceAll(code, Pattern.compile("\\bBLOB\\b", Pattern.CASE_INSENSITIVE), "BYTEA");
        code = replaceAll(code, Pattern.compile("\\bTINYINT\\b", Pattern.CASE_INSENSITIVE), "SMALLINT");
        code = replaceAll(code, Pattern.compile("\\bDOUBLE\\b(?!\\s+PRECISION\\b)", Pattern.CASE_INSENSITIVE), "DOUBLE PRECISION");
        code = replaceAll(code, Pattern.compile("\\bNULLS\\s+DISTINCT\\b", Pattern.CASE_INSENSITIVE), "");
        code = replaceAll(code, Pattern.compile("\\s+NULLS\\s+(?:FIRST|LAST)\\b", Pattern.CASE_INSENSITIVE), "");
        code = replaceAll(code, Pattern.compile("\\s+ON\\s+UPDATE\\s+CURRENT_TIMESTAMP\\b", Pattern.CASE_INSENSITIVE), "");
        code = replaceAll(
                code,
                Pattern.compile(
                        "\\s+COMMENT\\s+" + MASK_START + "\\d+" + MASK_END,
                        Pattern.CASE_INSENSITIVE),
                "");
        // 复习任务同日唯一：仓储判重只看未删行（del_flag=0）。H2 无部分索引，源脚本以
        // del_flag 入键近似；PostgreSQL 改为 del_flag=0 的部分唯一索引，与判重口径一致。
        code = replaceAll(
                code,
                Pattern.compile(
                        "(CREATE\\s+UNIQUE\\s+INDEX\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?"
                                + "\"uk_rt_tenant_student_knowledge_date\"\\s+ON\\s+\"edu_review_task\"\\s*"
                                + "\\(\"tenant_id\",\\s*\"student_id\",\\s*\"knowledge_id\",\\s*\"review_date\"),\\s*\"del_flag\"\\)",
                        Pattern.CASE_INSENSITIVE),
                match -> match.group(1) + ") WHERE \"del_flag\" = 0");
        return unmask(code, masked);
    }

    /** 转换一份增补脚本；含两条与具体存量列相关的特例改写，与离线生成器一致。 */
    static String convertUpdate(String text) {
        String converted = convert(text);
        // PostgreSQL 转换旧字符列时先移除字符默认值，再显式转换并恢复整数默认值。
        converted = converted.replace(
                "ALTER TABLE AGENT_VERSION ALTER COLUMN DEL_FLAG SMALLINT DEFAULT 0;",
                "ALTER TABLE AGENT_VERSION ALTER COLUMN DEL_FLAG DROP DEFAULT;\n"
                        + "ALTER TABLE AGENT_VERSION ALTER COLUMN DEL_FLAG TYPE SMALLINT"
                        + " USING CAST(DEL_FLAG AS SMALLINT);\n"
                        + "ALTER TABLE AGENT_VERSION ALTER COLUMN DEL_FLAG SET DEFAULT 0;");
        return replaceAll(
                converted,
                Pattern.compile(
                        "INSERT INTO AUTH_AUTH_CODE \\(ID, CODE, NAME, STATUS, DEL_FLAG, CREATE_BY, UPDATE_BY\\)\\s*"
                                + "SELECT \\(SELECT COALESCE\\(MAX\\(ID\\), 0\\) \\+ 1 FROM AUTH_AUTH_CODE\\),\\s*",
                        Pattern.CASE_INSENSITIVE),
                "INSERT INTO AUTH_AUTH_CODE (CODE, NAME, STATUS, DEL_FLAG, CREATE_BY, UPDATE_BY)\nSELECT ");
    }

    /**
     * 转换全部建表脚本并在末尾追加自动更新时间触发器。
     *
     * @param schemaSources H2 建表脚本原文，按执行顺序
     * @return 可逐句执行的 PostgreSQL 建表脚本
     */
    static String schemaSql(List<String> schemaSources) {
        StringBuilder sql = new StringBuilder();
        List<String[]> updateColumns = new ArrayList<>();
        for (String source : schemaSources) {
            sql.append(convert(source).stripTrailing()).append("\n\n");
            updateColumns.addAll(autoUpdateColumns(source));
        }
        if (!updateColumns.isEmpty()) {
            sql.append("-- 使用 PostgreSQL 触发器实现 H2 的自动更新时间行为。\n");
            for (String[] tableColumn : updateColumns) {
                String functionName = "shiyu_touch_" + tableColumn[0] + "_" + tableColumn[1];
                sql.append("CREATE OR REPLACE FUNCTION ").append(functionName)
                        .append("() RETURNS trigger LANGUAGE plpgsql AS $$\n")
                        .append("BEGIN\n")
                        .append("    NEW.\"").append(tableColumn[1])
                        .append("\" = CURRENT_TIMESTAMP;\n")
                        .append("    RETURN NEW;\n")
                        .append("END;\n")
                        .append("$$;\n\n")
                        .append("DROP TRIGGER IF EXISTS ").append(functionName)
                        .append(" ON \"").append(tableColumn[0]).append("\";\n")
                        .append("CREATE TRIGGER ").append(functionName)
                        .append(" BEFORE UPDATE ON \"").append(tableColumn[0]).append("\"\n")
                        .append("FOR EACH ROW EXECUTE FUNCTION ").append(functionName)
                        .append("();\n\n");
            }
        }
        return sql.toString();
    }

    /**
     * 生成 identity 序列推进脚本：显式种子 ID 写入后把自增序列向前推进到不小于现有最大值。
     *
     * @param schemaSources H2 建表脚本原文，用于收集表名
     * @return 只向前推进、不回退序列的 DO 块脚本
     */
    static String identitySequenceSql(List<String> schemaSources) {
        Set<String> tableNames = new TreeSet<>();
        for (String source : schemaSources) {
            Matcher matcher = CREATE_TABLE_ANYWHERE.matcher(maskStringsAndComments(source, new ArrayList<>()));
            while (matcher.find()) {
                tableNames.add(matcher.group(1).toLowerCase(Locale.ROOT));
            }
        }
        String values = String.join(
                ", ",
                tableNames.stream()
                        .map(table -> "'" + table.replace("'", "''") + "'")
                        .toList());
        return "-- 显式种子标识写入后把 PostgreSQL 自增序列向前推进到不小于现有最大值（不回退）。\n"
                + "DO $$\n"
                + "DECLARE identity_column record; identity_value bigint;\n"
                + "BEGIN\n"
                + "  FOR identity_column IN\n"
                + "    SELECT table_name, column_name FROM information_schema.columns\n"
                + "    WHERE table_schema = 'public' AND is_identity = 'YES' AND table_name IN ("
                + values + ")\n"
                + "  LOOP\n"
                + "    EXECUTE format('LOCK TABLE %I.%I IN ACCESS EXCLUSIVE MODE',\n"
                + "      'public', identity_column.table_name);\n"
                + "    EXECUTE format('SELECT COALESCE(MAX(%I), 0) + 1 FROM %I.%I',\n"
                + "      identity_column.column_name, 'public', identity_column.table_name)"
                + " INTO identity_value;\n"
                + "    SELECT GREATEST(identity_value, COALESCE(\n"
                + "      (SELECT last_value + 1 FROM pg_sequences\n"
                + "        WHERE schemaname = 'public'\n"
                + "          AND sequencename = split_part(pg_get_serial_sequence(\n"
                + "                'public.' || quote_ident(identity_column.table_name),\n"
                + "                identity_column.column_name), '.', 2)),\n"
                + "      identity_value)) INTO identity_value;\n"
                + "    EXECUTE format('ALTER TABLE %I.%I ALTER COLUMN %I RESTART WITH %s',\n"
                + "      'public', identity_column.table_name, identity_column.column_name,"
                + " identity_value);\n"
                + "  END LOOP;\n"
                + "END;\n"
                + "$$;\n";
    }

    /** 找出 H2 自动更新时间列（表名、列名均为小写），供生成触发器。 */
    private static List<String[]> autoUpdateColumns(String text) {
        String code = maskStringsAndComments(text, new ArrayList<>());
        List<String[]> columns = new ArrayList<>();
        String table = null;
        for (String line : code.split("\n", -1)) {
            Matcher declaration = CREATE_TABLE.matcher(line);
            if (declaration.find()) {
                table = declaration.group(1).toLowerCase(Locale.ROOT);
            }
            if (table != null && ON_UPDATE.matcher(line).find()) {
                Matcher column = LEADING_QUOTED_COLUMN.matcher(line);
                if (column.find()) {
                    columns.add(new String[] {
                        table, column.group(1).toLowerCase(Locale.ROOT)
                    });
                }
            }
        }
        return columns;
    }

    /**
     * 把单引号字符串与注释替换为占位符并收集原文，转换规则因此只作用于代码段。
     * 双引号标识符不掩码：标识符转小写与去 PUBLIC 前缀正是要处理的对象。
     */
    private static String maskStringsAndComments(String text, List<String> masked) {
        StringBuilder code = new StringBuilder(text.length());
        int index = 0;
        while (index < text.length()) {
            char current = text.charAt(index);
            char next = index + 1 < text.length() ? text.charAt(index + 1) : '\0';
            int end;
            if (current == '\'') {
                end = quotedEnd(text, index, '\'');
            } else if (current == '-' && next == '-') {
                int newline = text.indexOf('\n', index);
                end = newline < 0 ? text.length() : newline;
            } else if (current == '/' && next == '*') {
                end = blockCommentEnd(text, index);
            } else {
                code.append(current);
                index++;
                continue;
            }
            code.append(MASK_START).append(masked.size()).append(MASK_END);
            masked.add(text.substring(index, end));
            index = end;
        }
        return code.toString();
    }

    /** 返回单引号字符串的结束位置（不含），处理 '' 转义；未闭合时到文本末尾。 */
    private static int quotedEnd(String text, int start, char quote) {
        int index = start + 1;
        while (index < text.length()) {
            if (text.charAt(index) == quote) {
                if (index + 1 < text.length() && text.charAt(index + 1) == quote) {
                    index += 2;
                } else {
                    return index + 1;
                }
            } else {
                index++;
            }
        }
        return text.length();
    }

    /** 返回块注释的结束位置（不含），支持嵌套；未闭合时到文本末尾。 */
    private static int blockCommentEnd(String text, int start) {
        int depth = 1;
        int index = start + 2;
        while (index + 1 < text.length() && depth > 0) {
            if (text.charAt(index) == '/' && text.charAt(index + 1) == '*') {
                depth++;
                index += 2;
            } else if (text.charAt(index) == '*' && text.charAt(index + 1) == '/') {
                depth--;
                index += 2;
            } else {
                index++;
            }
        }
        return depth == 0 ? index : text.length();
    }

    /** 把占位符还原为字符串/注释原文；已被规则删除的占位符直接消失。 */
    private static String unmask(String code, List<String> masked) {
        StringBuilder restored = new StringBuilder(code.length());
        int index = 0;
        while (index < code.length()) {
            char current = code.charAt(index);
            if (current == MASK_START) {
                int end = code.indexOf(MASK_END, index);
                int ordinal = Integer.parseInt(code.substring(index + 1, end));
                restored.append(masked.get(ordinal));
                index = end + 1;
            } else {
                restored.append(current);
                index++;
            }
        }
        return restored.toString();
    }

    private static String replaceAll(String text, Pattern pattern, String replacement) {
        return pattern.matcher(text).replaceAll(Matcher.quoteReplacement(replacement));
    }

    private static String replaceAll(
            String text, Pattern pattern, java.util.function.Function<Matcher, String> replacement) {
        Matcher matcher = pattern.matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement.apply(matcher)));
        }
        matcher.appendTail(result);
        return result.toString();
    }
}
