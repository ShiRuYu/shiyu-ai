"""错误可定位性护栏：禁止新增长度型脱敏日志与无日志 catch-to-default。

规则（只扫 modules/**/src/main/java 生产源码）：
1. 长度型日志模式 ``errorMessageLength`` / ``messageLength=`` / ``valueLength(``：
   只记消息长度等于把根因脱掉，失败日志应记实际 ID、消息原文或异常堆栈
   （密钥/密码/prompt 等敏感内容仍须脱敏，但不能用长度代替根因）。
2. 无日志 catch-to-default：catch 块内直接 ``return null/false/true/0/空集合``
   且块内无日志、无 throw，把系统故障伪装成正常结果。解析容错
   （NumberFormatException）豁免；其余存量走基线白名单。

存量以 ``error-locatability-baseline.json`` 按文件计数棘轮管理：计数只许
减少（修掉后可 ``--update-baseline`` 收紧），新增或增加即失败。
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BASELINE = Path(__file__).resolve().parent / "error-locatability-baseline.json"
EXCLUDED = {"target", "build", "generated", "generated-sources", "test", "tests"}

LENGTH_LOG = re.compile(r"errorMessageLength|messageLength\s*=|valueLength\s*\(")
CATCH = re.compile(r"\bcatch\s*\(\s*(?:final\s+)?([\w.]+(?:\s*\|\s*[\w.]+)*)\s+\w+\s*\)\s*\{")
DEFAULT_RETURN = re.compile(
    r"\breturn\s+(?:null|false|true|0|0L|\"\"|"
    r"(?:List|Set|Map|Collection)\.of\(\)|Collections\.empty\w+\(\)|"
    r"Optional\.empty\(\)|new\s+(?:ArrayList|HashMap|HashSet)<>\(\))\s*;"
)
LOG_CALL = re.compile(r"\b(?:log|logger|LOGGER|LoggerUtil\.\w+)\s*\.\s*(?:error|warn|info|debug|trace)\s*\(")
THROW = re.compile(r"\bthrow\b")
EXEMPT_CATCH_TYPES = {"NumberFormatException"}


def java_sources(root: Path):
    """枚举所有模块的 Java 生产源码，排除测试与构建目录。"""
    modules = root / "modules"
    if not modules.is_dir():
        return
    for source in sorted(modules.rglob("*.java")):
        parts = source.relative_to(modules).parts
        if any(part in EXCLUDED for part in parts):
            continue
        if any(parts[i : i + 3] == ("src", "main", "java") for i in range(len(parts) - 3)):
            yield source


def strip_comments_and_strings(text: str) -> str:
    """抹掉注释与字符串/字符字面量（保留换行与长度），避免误检文本内容。"""
    out = []
    i, n = 0, len(text)
    while i < n:
        if text.startswith("//", i):
            end = text.find("\n", i)
            end = n if end < 0 else end
            out.append(" " * (end - i))
            i = end
        elif text.startswith("/*", i):
            end = text.find("*/", i + 2)
            end = n if end < 0 else end + 2
            out.append("".join("\n" if c == "\n" else " " for c in text[i:end]))
            i = end
        elif text.startswith('"""', i):
            end = text.find('"""', i + 3)
            end = n if end < 0 else end + 3
            out.append("".join("\n" if c == "\n" else " " for c in text[i:end]))
            i = end
        elif text[i] in "\"'":
            quote = text[i]
            j = i + 1
            while j < n and text[j] != quote and text[j] != "\n":
                j += 2 if text[j] == "\\" else 1
            j = min(j + 1, n)
            out.append(" " * (j - i))
            i = j
        else:
            out.append(text[i])
            i += 1
    return "".join(out)


def catch_blocks(code: str):
    """产出 (异常类型文本, 块起始偏移, 块体文本)，块体按括号配平提取。"""
    for match in CATCH.finditer(code):
        depth = 1
        i = match.end()
        while i < len(code) and depth:
            if code[i] == "{":
                depth += 1
            elif code[i] == "}":
                depth -= 1
            i += 1
        yield match.group(1), match.start(), code[match.end() : i - 1]


def scan_file(text: str) -> dict[str, list[int]]:
    """返回单文件两类违规的行号列表：lengthLog 与 catchDefault。"""
    # 长度型日志模式出现在日志模板字符串里，故在原文上检（注释除外近似：
    # 注释中提及模式名会误报，基线可吸收，新增注释请勿写模式名）。
    length_lines = [
        text.count("\n", 0, m.start()) + 1 for m in LENGTH_LOG.finditer(text)
    ]
    code = strip_comments_and_strings(text)
    catch_lines = []
    for types, start, body in catch_blocks(code):
        type_names = {t.strip().rsplit(".", 1)[-1] for t in types.split("|")}
        if type_names <= EXEMPT_CATCH_TYPES:
            continue
        if DEFAULT_RETURN.search(body) and not LOG_CALL.search(body) and not THROW.search(body):
            catch_lines.append(code.count("\n", 0, start) + 1)
    return {"lengthLog": length_lines, "catchDefault": catch_lines}


def scan(root: Path) -> dict[str, dict[str, list[int]]]:
    """扫描全仓生产源码，返回 {相对路径: {规则: [行号]}}（仅含违规文件）。"""
    findings = {}
    for source in java_sources(root):
        result = scan_file(source.read_text(encoding="utf-8", errors="replace"))
        if result["lengthLog"] or result["catchDefault"]:
            findings[source.relative_to(root).as_posix()] = result
    return findings


def counts(findings: dict) -> dict[str, dict[str, int]]:
    """把行号列表压成基线计数。"""
    return {
        path: {rule: len(lines) for rule, lines in rules.items() if lines}
        for path, rules in sorted(findings.items())
    }


def main(argv=None) -> int:
    """入口：与基线比对，任一文件任一规则计数增加即失败并逐条报行号。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--update-baseline", action="store_true", help="以当前计数重写基线")
    args = parser.parse_args(argv)

    findings = scan(ROOT)
    current = counts(findings)
    if args.update_baseline:
        BASELINE.write_text(
            json.dumps(current, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
            encoding="utf-8",
        )
        total = sum(sum(rules.values()) for rules in current.values())
        print(f"基线已更新：{len(current)} 个文件、{total} 处存量。")
        return 0

    baseline = {}
    if BASELINE.is_file():
        baseline = json.loads(BASELINE.read_text(encoding="utf-8"))

    failures = []
    for path, rules in current.items():
        for rule, count in rules.items():
            allowed = baseline.get(path, {}).get(rule, 0)
            if count > allowed:
                lines = findings[path][rule]
                failures.append(
                    f"{path}: {rule} {count} 处超过基线 {allowed} 处，行号 {lines}"
                )
    if failures:
        print("错误可定位性护栏失败：禁止新增长度型日志与无日志 catch-to-default。", file=sys.stderr)
        for failure in failures:
            print(f"  {failure}", file=sys.stderr)
        print(
            "修法：失败日志记实际 ID/消息原文/异常堆栈；catch 转默认值前先记日志"
            "或区分业务拒绝与系统故障上抛。存量修复后用 --update-baseline 收紧基线。",
            file=sys.stderr,
        )
        return 1
    total = sum(sum(rules.values()) for rules in current.values())
    print(f"错误可定位性护栏通过：存量 {total} 处未增加（基线棘轮）。")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
