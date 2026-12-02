"""制作済み主要施設を、既存一般棟を保持したまま本番目録へ合成する。"""
import argparse
import hashlib
import json
from pathlib import Path
import shutil


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def write(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")


def verify_references(target):
    terrain = hashlib.sha256((target / "fixed_map/earth_002/manifest.json").read_bytes()).hexdigest()
    index = hashlib.sha256((target / "structures/earth_002/index.json").read_bytes()).hexdigest()
    for name in ("protection.json", "ruins-report.json"):
        path = target / "structures/earth_002" / name
        if name == "ruins-report.json" and not path.exists():
            continue
        data = read(path)
        if data["terrain_manifest_sha256"] != terrain:
            raise ValueError(name + "の地形署名が一致しません")
        if data["structures_index_sha256"] != index:
            raise ValueError(name + "の施設索引署名が一致しません")


def assemble(output):
    repo = Path(__file__).resolve().parents[3]
    target = repo / "modules/world/src/main/resources/data/ashen_frontier"
    source = output / "data/ashen_frontier"
    index = target / "structures/earth_002/index.json"
    old = read(index)
    made = {item["id"]: item for item in read(source / "structures/earth_002/index.json")}
    if not set(made).issubset({item["id"] for item in old}):
        raise ValueError("既存施設以外を追加する入力は対象外です")
    combined = [made.get(item["id"], item) for item in old]
    for file in (source / "structure").rglob("*.nbt"):
        dest = target / file.relative_to(source)
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(file, dest)
    for item in made.values():
        folder = target / "structure" / item["id"].split(":", 1)[1]
        used = {piece["template"].split(":", 1)[1] + ".nbt" for piece in item["pieces"]}
        for file in folder.glob("*.nbt"):
            if file.relative_to(target / "structure").as_posix() not in used:
                file.unlink()
    write(index, combined)
    protection = target / "structures/earth_002/protection.json"
    previous = read(protection)
    updated = read(source / "structures/earth_002/protection.json")
    old_ids = {row["id"] for row in previous["objects"]}
    rows = {row["id"]: row for row in updated["objects"]}
    previous["objects"] = [rows.get(row["id"], row) for row in previous["objects"]]
    previous["objects"].extend(row for row in updated["objects"] if row["id"] not in old_ids)
    templates = {piece["template"].replace(":", "/structure/") + ".nbt"
                 for item in combined for piece in item["pieces"]}
    previous["templates_sha256"] = {
        key: hashlib.sha256((target.parent / key).read_bytes()).hexdigest() for key in sorted(templates)
    }
    digest = hashlib.sha256(index.read_bytes()).hexdigest()
    previous["structures_index_sha256"] = digest
    for key in ("resource_access", "gathering_access", "terrain_manifest_sha256"):
        previous[key] = updated[key]
    write(protection, previous)
    report = target / "structures/earth_002/ruins-report.json"
    if report.exists():
        data = read(report)
        data["structures_index_sha256"] = digest
        data["terrain_manifest_sha256"] = previous["terrain_manifest_sha256"]
        write(report, data)
    verify_references(target)
    shutil.copyfile(source / "structures/earth_002/shelter.json", target / "structures/earth_002/shelter.json")
    for item in made.values():
        name = item["id"].rsplit("/", 1)[-1]
        shutil.copyfile(output / "work" / name / "source.nbt", Path(__file__).parent / "native" / (name + ".nbt"))
    print(json.dumps({"facilities": len(combined), "major": len(made), "index_sha256": digest}))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    assemble(parser.parse_args().output.resolve())
