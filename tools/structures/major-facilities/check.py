"""制作時の実列を、D5と共通の合成/遮蔽境界/残岩検査へ渡す。"""
import argparse
import hashlib
import json
import math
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
        shelter = row["id"] == "shelter_initial"
        if shelter:
            row = dict(row, access_x_z_support_y=[point for route in row["routes_x_z_support_y"].values() for point in route])
        if "access_x_z_support_y" not in row:
            continue
        work = root / "work" / ("spawn" if shelter else row["id"])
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
        _, standing, edge_clear, _ = _walking_collision(underground, cells, ground)
        points = []
        errors = []
        if shelter:
            for name, route in row["routes_x_z_support_y"].items():
                rest = 4.
                previous = None
                for x, z, floor in route:
                    facts = standing(int(x), int(z), floor+1)
                    if facts is None:
                        continue
                    current = (int(x), int(z), facts[0])
                    if previous is not None:
                        distance = math.dist(previous[:2], current[:2])
                        delta = abs(current[2]-previous[2])
                        if distance > 1.5 or not edge_clear(*previous, *current):
                            errors.append(f"実踏面の接続がない: {name} {previous} -> {current}")
                        if delta > .5+1e-7 or delta > 1e-7 and rest+distance < 4-1e-7:
                            errors.append(f"半段の間隔4Bを満たさない: {name} {previous} -> {current}")
                        rest = 0. if delta > 1e-7 else min(4., rest+distance)
                    previous = current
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
