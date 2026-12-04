"""Unit tests for Stage-1 pre-long-press anchor timing, drift decisions, and single-package rule parsing."""
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


class CaptureTimingTests(unittest.TestCase):
    def test_anchor_timing_drift_and_rule_parser(self):
        with tempfile.TemporaryDirectory(prefix="hyperportal-timing-") as directory:
            subprocess.run([
                "javac", "-encoding", "utf-8", "--release", "11", "-d", directory,
                str(ROOT / "aes/src/dev/dragshare/catcher/CaptureTiming.java"),
                str(ROOT / "tests/java/dev/dragshare/catcher/CaptureTimingTest.java"),
            ], check=True, capture_output=True, text=True)
            result = subprocess.run([
                "java", "-cp", directory, "dev.dragshare.catcher.CaptureTimingTest",
            ], check=True, capture_output=True, text=True, timeout=15)
            self.assertIn("CaptureTimingTest PASSED", result.stdout)
