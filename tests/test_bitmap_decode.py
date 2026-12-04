"""Exercise allocation bounds without allocating pathological Android bitmaps."""
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


class BitmapDecodeTests(unittest.TestCase):
    def test_sampling_handles_large_and_malformed_headers(self):
        with tempfile.TemporaryDirectory(prefix="hyperportal-bitmap-") as directory:
            subprocess.run([
                "javac", "-encoding", "utf-8", "--release", "11", "-d", directory,
                str(ROOT / "bridge/src/main/java/com/github/leaf/hyperportal/util/BitmapDecodePolicy.java"),
                str(ROOT / "tests/java/com/github/leaf/hyperportal/util/BitmapDecodePolicyTest.java"),
            ], check=True, capture_output=True, text=True)
            result = subprocess.run([
                "java", "-cp", directory, "com.github.leaf.hyperportal.util.BitmapDecodePolicyTest",
            ], check=True, capture_output=True, text=True, timeout=15)
            self.assertIn("Bitmap allocation regression checks passed", result.stdout)
