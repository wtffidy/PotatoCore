from __future__ import annotations

import importlib.util
import unittest
from pathlib import Path
from unittest.mock import patch
from urllib.parse import parse_qs, urlparse


ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "scripts" / "build-curseforge-pack.py"
SPEC = importlib.util.spec_from_file_location("curseforge_pack_builder", SCRIPT)
assert SPEC is not None and SPEC.loader is not None
PACK = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(PACK)


class CurseForgePackBuilderTests(unittest.TestCase):
    def test_version_comparison_ignores_game_build_suffix(self) -> None:
        self.assertTrue(PACK.version_at_least("0.170.0+26.3", "0.169.0+26.3"))
        self.assertTrue(PACK.version_at_least("0.169.0+26.3", "0.169.0"))
        self.assertFalse(PACK.version_at_least("0.168.9+26.3", "0.169.0+26.3"))
        self.assertFalse(PACK.version_at_least("invalid", "0.169.0"))

    def test_finds_newest_stable_compatible_fabric_api(self) -> None:
        older_file = {
            "url": "https://cdn.example/older.jar",
            "filename": "fabric-api-0.169.0.jar",
            "hashes": {"sha512": "a" * 128},
            "primary": True,
        }
        latest_file = {
            "url": "https://cdn.example/latest.jar",
            "filename": "fabric-api-0.170.0.jar",
            "hashes": {"sha512": "b" * 128},
            "primary": True,
        }
        versions = [
            {
                "version_number": "0.170.0+26.3",
                "version_type": "release",
                "files": [latest_file],
            },
            {
                "version_number": "0.999.0+26.3",
                "version_type": "beta",
                "files": [latest_file],
            },
            {
                "version_number": "0.169.0+26.3",
                "version_type": "release",
                "files": [older_file],
            },
        ]

        with patch.object(PACK, "request_json", return_value=versions) as request:
            result = PACK.fetch_fabric_api("0.169.0+26.3")

        self.assertEqual(result, latest_file)
        query = parse_qs(urlparse(request.call_args.args[0]).query)
        self.assertEqual(query["game_versions"], ['["26.3"]'])
        self.assertEqual(query["loaders"], ['["fabric"]'])

    def test_rejects_when_no_stable_release_meets_minimum(self) -> None:
        versions = [
            {
                "version_number": "0.168.0+26.3",
                "version_type": "release",
                "files": [],
            },
            {
                "version_number": "0.999.0+26.3",
                "version_type": "beta",
                "files": [],
            },
        ]
        with patch.object(PACK, "request_json", return_value=versions):
            with self.assertRaisesRegex(RuntimeError, "No stable Fabric API release"):
                PACK.fetch_fabric_api("0.169.0+26.3")


if __name__ == "__main__":
    unittest.main()
