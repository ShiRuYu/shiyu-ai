"""验证错误可定位性护栏：长度型日志与无日志 catch-to-default 的检出、豁免与基线棘轮。"""

import contextlib
import importlib.util
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

SCRIPT = Path(__file__).resolve().parents[1] / "check_error_locatability.py"
SPEC = importlib.util.spec_from_file_location("error_locatability", SCRIPT)
scanner = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(scanner)

MAIN = "modules/domains/orders/src/main/java"


class ErrorLocatabilityTests(unittest.TestCase):
    def run_scan(self, files, baseline=None):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for name, content in files.items():
                source = root / name
                source.parent.mkdir(parents=True, exist_ok=True)
                source.write_text(content, encoding="utf-8")
            baseline_file = root / "baseline.json"
            baseline_file.write_text(json.dumps(baseline or {}), encoding="utf-8")
            output = io.StringIO()
            with (
                patch.object(scanner, "ROOT", root),
                patch.object(scanner, "BASELINE", baseline_file),
                contextlib.redirect_stdout(output),
                contextlib.redirect_stderr(output),
            ):
                status = scanner.main([])
            return status, output.getvalue()

    def test_length_log_is_rejected(self):
        status, output = self.run_scan(
            {f"{MAIN}/A.java": 'class A { void f(Exception e) { log.warn("x errorMessageLength={}", 3); } }'}
        )
        self.assertEqual(1, status)
        self.assertIn("lengthLog", output)

    def test_value_length_helper_is_rejected(self):
        status, _ = self.run_scan(
            {f"{MAIN}/A.java": "class A { int f(String s) { return valueLength(s); } }"}
        )
        self.assertEqual(1, status)

    def test_silent_catch_to_default_is_rejected(self):
        source = """
            class A {
                Object f() {
                    try { return load(); } catch (Exception e) { return null; }
                }
            }
            """
        status, output = self.run_scan({f"{MAIN}/A.java": source})
        self.assertEqual(1, status)
        self.assertIn("catchDefault", output)

    def test_logged_or_throwing_catch_passes(self):
        source = """
            class A {
                Object f() {
                    try { return load(); } catch (Exception e) { log.warn("load failed", e); return null; }
                }
                Object g() {
                    try { return load(); } catch (Exception e) { throw new IllegalStateException(e); }
                }
            }
            """
        status, _ = self.run_scan({f"{MAIN}/A.java": source})
        self.assertEqual(0, status)

    def test_number_format_tolerance_is_exempt(self):
        source = """
            class A {
                int f(String s) {
                    try { return Integer.parseInt(s); } catch (NumberFormatException e) { return 0; }
                }
            }
            """
        status, _ = self.run_scan({f"{MAIN}/A.java": source})
        self.assertEqual(0, status)

    def test_test_sources_are_ignored(self):
        status, _ = self.run_scan(
            {
                "modules/domains/orders/src/test/java/ATest.java": 'class ATest { void f() { log.warn("errorMessageLength={}", 1); } }'
            }
        )
        self.assertEqual(0, status)

    def test_baseline_ratchet_allows_stock_but_not_growth(self):
        source = 'class A { void f(Exception e) { log.warn("x errorMessageLength={}", 3); } }'
        baseline = {f"{MAIN}/A.java": {"lengthLog": 1}}
        status, _ = self.run_scan({f"{MAIN}/A.java": source}, baseline)
        self.assertEqual(0, status)
        grown = source + '\nclass B { void g() { log.warn("y messageLength={}", 1); } }'
        status, _ = self.run_scan({f"{MAIN}/A.java": grown}, baseline)
        self.assertEqual(1, status)

    def test_repository_baseline_holds(self):
        output = io.StringIO()
        with contextlib.redirect_stdout(output), contextlib.redirect_stderr(output):
            status = scanner.main([])
        self.assertEqual(0, status, output.getvalue())


if __name__ == "__main__":
    unittest.main()
