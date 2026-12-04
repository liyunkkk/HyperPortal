"""Verify SystemUI task isolation and hot-reload shutdown with real threads."""
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


class TransferDockIoTests(unittest.TestCase):
    def test_worker_failure_and_disposal(self):
        with tempfile.TemporaryDirectory(prefix="hyperportal-dock-") as directory:
            subprocess.run([
                "javac", "-encoding", "utf-8", "--release", "11", "-d", directory,
                str(ROOT / "bridge/src/main/java/com/github/leaf/hyperportal/transferdock/TransferDockIo.java"),
                str(ROOT / "tests/java/com/github/leaf/hyperportal/transferdock/TransferDockIoTest.java"),
            ], check=True, capture_output=True, text=True)
            result = subprocess.run([
                "java", "-cp", directory, "com.github.leaf.hyperportal.transferdock.TransferDockIoTest",
            ], check=True, capture_output=True, text=True, timeout=20)
            self.assertIn("Transfer dock worker regression checks passed", result.stdout)
