"""承認した配置と実列で凍結した数量から、水源カタログを再生成する。"""
import base64
import copy
import hashlib
import json
from pathlib import Path

import numpy as np
from PIL import Image


def generate(input_dir, output):
    layout = json.loads((input_dir / "water_layout.json").read_text(encoding="utf-8"))
    census = json.loads((input_dir / "water_census.json").read_text(encoding="utf-8"))
    if census["layout"] != layout:
        raise ValueError("実列算定と承認配置が一致しません")
    for name, digest in census["geometry_files"].items():
        if hashlib.sha256((output / name).read_bytes()).hexdigest() != digest:
            raise ValueError("水源数量を確定した地形と異なります: " + name)
    rows = census["aquifers"]
    if len(rows) != 7:
        raise ValueError("帯水層は7系です")
    for definition, row in zip(layout["aquifers"], rows):
        if definition["id"] != row["id"]:
            raise ValueError("帯水層の順序/キー")
        bits = base64.b64decode(row["eligible_bits"], validate=True)
        area = sum(value.bit_count() for value in bits)
        if type(row["effective_area_B2"]) is not int or area != row["effective_area_B2"] or area <= 0:
            raise ValueError("実列面積が不正です")
        from decimal import Decimal
        sy = int(Decimal(str(definition["specific_yield"])) * 100)
        for field, y in [("initial_mg", "initial_head_y"), ("capacity_mg", "maximum_head_y")]:
            expected = area * sy * (definition[y] - definition["minimum_head_y"]) * 10_000_000
            if type(row[field]) is not int or row[field] != expected or not 0 < expected <= 2**63 - 1:
                raise ValueError("実列の初期量/容量が不正です")
        if row["initial_mg"] > int(definition["upper_initial_kg"]) * 1_000_000:
            raise ValueError("承認包絡の量を超えています")
    infrastructure = json.loads((input_dir / "infrastructure.json").read_text(encoding="utf-8"))
    portals = []
    for path in infrastructure["walkways"]:
        if path["kind"] == "underground":
            for point in [path["points"][0], path["points"][-1]]:
                portals.append([point[0], point[1], point[2]])
    data = copy.deepcopy(census)
    data["layout"]["protected_portals"] = portals
    (output / "water_sources.json").write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    region = np.array(Image.open(output / "region.png"))
    units = np.array(Image.open(output / "landform.png"))
    soil = np.array(Image.open(output / "soil.png"))
    nw = (region >= 1) & (region <= 7) & (units != 0)
    # これは材料混合前の分類。実列の急斜面・露頭・人工物はJavaで保持する。
    soil[nw] = 3
    soil[nw & np.isin(region, [1, 2])] = 1
    soil[nw & np.isin(region, [3, 7])] = 2
    soil[nw & np.isin(region, [1, 2]) & (units == 3)] = 2
    soil[nw & np.isin(units, [1, 2, 32, 37, 39, 40])] = 0
    Image.fromarray(soil).save(output / "soil.png")
    index = json.loads((output / "index.json").read_text(encoding="utf-8"))
    index["water_sources"] = {
        "schema_version": 1, "catalogue": "water_sources.json",
        "aquifers": [{k: v for k, v in row.items() if k != "eligible_bits"} for row in rows],
        "surface": data["surface"], "glacier_ice_blocks": data["glacier_ice_blocks"],
        "initial_stock": layout["initial_stock"], "beds": layout["beds"],
    }
    (output / "index.json").write_text(json.dumps(index, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
