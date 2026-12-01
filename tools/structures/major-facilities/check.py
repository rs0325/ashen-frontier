"""制作時の実列を、D5と共通の合成/遮蔽境界/残岩検査へ渡す。"""
import argparse
import hashlib
import json
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "fixed-map"))
from generate_infrastructure import (
    _walking_collision, state_at, verify_excavation_rocks, verify_sightlines,
)


def sources():
    directory = Path(__file__).resolve().parent
    data = json.loads((directory / "sources.json").read_text(encoding="utf-8"))
    for entry in data["sources"]:
        actual = hashlib.sha256((directory / entry["path"]).read_bytes()).hexdigest()
        if actual != entry["sha256"]:
            raise ValueError("素材入力のハッシュが不一致: " + entry["path"])
    plan = json.loads((directory / "plan.json").read_text(encoding="utf-8"))
    used = set()
    for site in plan["sites"]:
        for part in site["parts"]:
            if part["kind"] in ("lostcities", "kenney"):
                used.add(f"sources/{part['kind']}/{part['source']}" + (".obj" if part["kind"] == "kenney" else ".json"))
    supplied = {e["path"] for e in data["sources"] if e["path"].endswith((".obj", ".json"))}
    if used != supplied:
        raise ValueError("採用した部品と同梱した元素材が一致しません")
    licenses = directory.parents[2] / "modules/world/src/main/resources/META-INF/licenses/major-facilities"
    for vendor, name in (("lostcities", "LostCities"), ("kenney", "Kenney")):
        if (directory / f"sources/{vendor}/LICENSE.txt").read_bytes() != (licenses / f"{name}-LICENSE.txt").read_bytes():
            raise ValueError("配布する許諾文が一致しません: " + vendor)
    if (directory / "sources.json").read_bytes() != (licenses / "sources.json").read_bytes():
        raise ValueError("配布する出典目録が一致しません")
    return {"source_files": len(data["sources"]), "used_parts": len(used), "licenses": ["MIT", "CC0-1.0"]}


def check(root):
    provenance = sources()
    protection = json.loads((root / "work/geometry-input.json").read_text(encoding="utf-8"))
    results, failures = [], []
    for row in protection["objects"]:
        if "access_x_z_support_y" not in row:
            continue
        work = root / "work" / row["id"]
        source = json.loads((work / "before.json").read_text(encoding="utf-8"))
        raw = json.loads((work / "cells.json").read_text(encoding="utf-8"))
        def collision(value):
            shape = source["collision_shapes"][value]
            if shape == [[0, 0, 0, 1, 1, 1]]:
                return value.split("[")[0]
            if shape == [[0, 0, 0, 1, .5, 1]]:
                return "ashen_frontier:weathered_concrete_slab"
            # 部分形状を一枚の壁とみなして長視線を隠さない。通行はJava側でも実VoxelShapeで検査する。
            return "minecraft:air"

        palette = [[collision(value), {}] for value in source["palette"]]
        original = {(v["x"], v["z"]): v["runs"] for v in source["columns"]}
        underground = {"d4": {"columns": source["columns"], "palette": palette}}
        heights = {(x, z): y for x, z, y in source["ground"]}

        def ground(x, z):
            return heights[x, z], 0, 0

        cells = {}
        for x, y, z in source["retained"]:
            cells[x, y, z] = state_at(original, palette, x, y, z)[0]
        cells.update({(x, y, z): collision(state) for x, y, z, state in raw})
        _, standing, _, _ = _walking_collision(underground, cells, ground)
        points = []
        errors = []
        for x, z, h in row["access_x_z_support_y"] + source["existing_walk_points"]:
            actual = standing(int(x), int(z), h + 1)
            if actual is None:
                errors.append(f"2B全幅/頭上2Bを満たさない: {x},{z},{h}")
            else:
                points.append([x, z, actual[0] - 1])
        try:
            verify_excavation_rocks(underground, cells, ground)
        except ValueError as error:
            errors.append(str(error))
        sight = []
        if points:
            try:
                sight = verify_sightlines(
                    {"walkways": [{"id": row["id"], "kind": "underground"}]},
                    [{"id": row["id"], "points_x_z_y": points}],
                    underground, cells, ground, {},
                )
            except ValueError as error:
                errors.append(str(error))
        results.append({"id": row["id"], "checked_points": len(points), "sightlines": sight, "errors": errors})
        if errors:
            failures.append(row["id"])
    report = {"passed": not failures, "sources": provenance, "sites": results}
    (root / "verification.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    for row in results:
        print(json.dumps(row, ensure_ascii=False))
    if failures:
        raise SystemExit("施設の完成実列検査に失敗: " + ", ".join(failures))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    check(parser.parse_args().output.resolve())
