"""有限水源の実列算定と制作物の一致。"""
import copy
import json
import shutil
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from generate import ROOT, MAP_RESOURCES, sha
from generate_water import generate


class WaterSourcesTests(unittest.TestCase):
    def setUp(self):
        self.source = ROOT / "tools/fixed-map/input/earth_002"
        self.bundle = ROOT / MAP_RESOURCES / "earth_002"

    def test_census_and_canonical_generation_match(self):
        census = json.loads((self.source / "water_census.json").read_text(encoding="utf-8"))
        layout = census["layout"]
        for definition, row in zip(layout["aquifers"], census["aquifers"]):
            self.assertLess(row["effective_area_B2"], definition["envelope_area_B2"])
            self.assertLessEqual(row["initial_mg"], row["capacity_mg"])
        self.assertEqual(census["glacier_ice_blocks"], 314663)
        self.assertEqual(sum(s["liquid_blocks"] for s in census["surface"].values()), 6142223)
        with tempfile.TemporaryDirectory() as tmp:
            output = Path(tmp) / "map"
            shutil.copytree(self.bundle, output)
            write_text = Path.write_text

            def windows_write_text(path, data, *args, **kwargs):
                kwargs.setdefault("newline", "\r\n")
                return write_text(path, data, *args, **kwargs)

            with patch.object(Path, "write_text", windows_write_text):
                generate(self.source, output)
            for name in ["index.json", "water_sources.json"]:
                self.assertEqual((output / name).read_bytes().count(b"\r"), 0, name)
            for name in ["soil.png", "index.json", "water_sources.json"]:
                self.assertEqual(sha(output / name), sha(self.bundle / name), name)

    def test_stale_geometry_or_edited_layout_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            output, source = root / "map", root / "input"
            shutil.copytree(self.bundle, output)
            shutil.copytree(self.source, source)
            (output / "region.png").write_bytes(b"stale")
            with self.assertRaisesRegex(ValueError, "地形と異な"):
                generate(source, output)
            shutil.copy2(self.bundle / "region.png", output / "region.png")
            layout = json.loads((source / "water_layout.json").read_text(encoding="utf-8"))
            layout["aquifers"][0]["initial_head_y"] += 1
            (source / "water_layout.json").write_text(json.dumps(layout), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "承認配置"):
                generate(source, output)

    def test_noninteger_or_invented_quantity_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            source = Path(tmp)
            shutil.copytree(self.source, source, dirs_exist_ok=True)
            original = json.loads((source / "water_census.json").read_text(encoding="utf-8"))
            for field, value in [("effective_area_B2", True), ("initial_mg", original["aquifers"][0]["initial_mg"] + 1)]:
                data = copy.deepcopy(original)
                data["aquifers"][0][field] = value
                (source / "water_census.json").write_text(json.dumps(data), encoding="utf-8")
                with self.assertRaises(ValueError):
                    generate(source, self.bundle)


if __name__ == "__main__":
    unittest.main()
