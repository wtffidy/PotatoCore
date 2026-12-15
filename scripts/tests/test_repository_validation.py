from __future__ import annotations

import json
import re
import unittest
from pathlib import Path

from luaparser import ast


ROOT = Path(__file__).resolve().parents[2]


def read_gradle_property(name: str) -> str:
    properties = (ROOT / "gradle.properties").read_text(encoding="utf-8")
    match = re.search(rf"^{re.escape(name)}=(.+)$", properties, re.MULTILINE)
    if match is None:
        raise AssertionError(f"Missing Gradle property: {name}")
    return match.group(1).strip()


class RepositoryValidationTests(unittest.TestCase):
    def test_pack_manifest_version_matches_mod_version(self) -> None:
        manifest = json.loads(
            (ROOT / "packaging" / "pack-manifest.json").read_text(encoding="utf-8")
        )
        self.assertEqual(manifest["version"], read_gradle_property("mod_version"))
        self.assertEqual(manifest["minecraft"], read_gradle_property("minecraft_version"))

    def test_all_computercraft_lua_files_parse(self) -> None:
        lua_files = sorted((ROOT / "computercraft").rglob("*.lua"))
        self.assertTrue(lua_files, "No ComputerCraft Lua files were found.")

        for path in lua_files:
            with self.subTest(path=path.relative_to(ROOT).as_posix()):
                ast.parse(path.read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()
