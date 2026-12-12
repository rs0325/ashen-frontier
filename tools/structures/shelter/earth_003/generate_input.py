"""earth_002のspawn施設からearth_003用シェルター差分入力(V8: 階段3B・全面内装)を決定的に生成する。"""
from collections import Counter
import gzip
import hashlib
import json
import math
from pathlib import Path
import struct

REPO = Path(__file__).resolve().parents[4]
OUT_DIR = Path(__file__).resolve().parent


def read_nbt(path: Path):
    data = gzip.decompress(path.read_bytes())
    pos = 0

    def u8():
        nonlocal pos
        v = data[pos]
        pos += 1
        return v

    def i16():
        nonlocal pos
        v = struct.unpack(">h", data[pos:pos + 2])[0]
        pos += 2
        return v

    def i32():
        nonlocal pos
        v = struct.unpack(">i", data[pos:pos + 4])[0]
        pos += 4
        return v

    def i64():
        nonlocal pos
        v = struct.unpack(">q", data[pos:pos + 8])[0]
        pos += 8
        return v

    def f32():
        nonlocal pos
        v = struct.unpack(">f", data[pos:pos + 4])[0]
        pos += 4
        return v

    def f64():
        nonlocal pos
        v = struct.unpack(">d", data[pos:pos + 8])[0]
        pos += 8
        return v

    def string():
        nonlocal pos
        n = struct.unpack(">H", data[pos:pos + 2])[0]
        pos += 2
        s = data[pos:pos + n].decode("utf-8")
        pos += n
        return s

    def payload(tid):
        nonlocal pos
        if tid == 1:
            v = struct.unpack(">b", data[pos:pos + 1])[0]
            pos += 1
            return v
        if tid == 2:
            return i16()
        if tid == 3:
            return i32()
        if tid == 4:
            return i64()
        if tid == 5:
            return f32()
        if tid == 6:
            return f64()
        if tid == 7:
            n = i32()
            b = data[pos:pos + n]
            pos += n
            return b
        if tid == 8:
            return string()
        if tid == 9:
            et = u8()
            n = i32()
            return [payload(et) for _ in range(n)]
        if tid == 10:
            d = {}
            while True:
                t = u8()
                if t == 0:
                    break
                name = string()
                d[name] = payload(t)
            return d
        if tid == 11:
            n = i32()
            return [i32() for _ in range(n)]
        if tid == 12:
            n = i32()
            return [i64() for _ in range(n)]
        raise ValueError(f"Unknown NBT tag {tid}")

    if u8() != 10:
        raise ValueError("NBT root must be compound")
    _ = string()
    return payload(10)


def block_id(state: str) -> str:
    return state.split("[", 1)[0]


def generate():
    index_path = REPO / "modules/world/src/main/resources/data/ashen_frontier/structures/earth_002/index.json"
    protection_path = REPO / "modules/world/src/main/resources/data/ashen_frontier/structures/earth_002/protection.json"
    shelter_path = REPO / "modules/world/src/main/resources/data/ashen_frontier/structures/earth_002/shelter.json"
    fixed_index_path = REPO / "modules/world/src/main/resources/data/ashen_frontier/fixed_map/earth_002/index.json"
    relics_path = REPO / "core/src/main/resources/catalog/relics.json"

    index = json.loads(index_path.read_text(encoding="utf-8"))
    spawn = next(item for item in index if item["id"] == "ashen_frontier:facilities/spawn")
    ox, oy, oz = spawn["origin"]

    orig_cells = {}
    nbt_positions = set()
    for piece in spawn["pieces"]:
        template = piece["template"].split(":", 1)[1]
        nbt_file = REPO / "modules/world/src/main/resources/data/ashen_frontier/structure" / (template + ".nbt")
        tag = read_nbt(nbt_file)
        pal = tag["palette"]
        px, py, pz = piece["offset"]
        for b in tag["blocks"]:
            bx, by, bz = b["pos"]
            pos = (ox + px + bx, oy + py + by, oz + pz + bz)
            st = pal[b["state"]]
            name = st["Name"]
            props = st.get("Properties", {})
            if props:
                name += "[" + ",".join(f"{k}={props[k]}" for k in sorted(props)) + "]"
            orig_cells[pos] = name
            if "nbt" in b:
                nbt_positions.add(pos)

    shelter = json.loads(shelter_path.read_text(encoding="utf-8"))
    routes = shelter["routes_x_z_support_y"]
    protection = json.loads(protection_path.read_text(encoding="utf-8"))
    shelter_prot = next(o for o in protection["objects"] if o["id"] == "shelter_initial")
    sb = shelter_prot["bounds"]  # [-6695, 81, -8229, -6668, 118, -8191]

    findex = json.loads(fixed_index_path.read_text(encoding="utf-8"))
    retained = set()
    for w in findex["walkways"]:
        for x, z, y in w["points_x_z_y"]:
            if -6700 <= x <= -6665 and -8235 <= z <= -8185:
                for dx in range(2):
                    for dz in range(2):
                        for yy in range(int(math.floor(y)), int(math.ceil(y + 3))):
                            retained.add((int(x) + dx, yy, int(z) + dz))

    protected_exact = set(nbt_positions)
    for pos, st in orig_cells.items():
        if any(k in st for k in (
            "bed", "chest", "sign", "fertile_soil",
            "loose_", "fallen_", "fiber_",
            "clay", "sand", "gravel",
            "medical_cabinet", "control_panel",
            "corroded_steel_door",
        )):
            protected_exact.add(pos)
    for dx, dy, dz in shelter.get("d5_airlock_doors_xyz", []):
        protected_exact.add((dx, dy, dz))
        protected_exact.add((dx, dy + 1, dz))
        protected_exact.add((dx, dy + 2, dz))

    cells = dict(orig_cells)

    def in_allowed_volume(x: int, y: int, z: int) -> bool:
        if not (sb[0] <= x <= sb[3] and sb[1] <= y <= min(sb[4], 117) and sb[2] <= z <= sb[5]):
            return False
        if z < -8212:
            return -6690 <= x <= -6677 and 81 <= y <= 87
        return True

    def safe_put(pos, state: str) -> bool:
        if pos in retained:
            return False
        if pos in protected_exact:
            raise AssertionError(f"保護セルの上書きを拒否: {pos} ({orig_cells.get(pos)}) -> {state}")
        if not in_allowed_volume(*pos):
            raise AssertionError(f"保護体積外への施工を拒否: {pos} -> {state}")
        cells[pos] = state
        return True

    # 1. 旧階段ランタンと (-6683, 86, -8206) を撤去（室内・P1天井の y=87 の6灯は保持）
    for pos, st in list(cells.items()):
        if "lantern" in st and in_allowed_volume(*pos):
            if pos[1] == 87 and pos[0] >= -6682:
                continue
            safe_put(pos, "minecraft:air")

    # 2. 常設階段 (surface_stairs) の3B+頭上・床・天井を再構成
    stairs = routes["surface_stairs"]
    layers_by_xz = {}
    for rx, rz, h in stairs:
        for dx in range(2):
            for dz in range(2):
                wx, wz = int(rx) + dx, int(rz) + dz
                lst = layers_by_xz.setdefault((wx, wz), [])
                if lst and abs(lst[-1] - float(h)) <= 1.0:
                    lst[-1] = float(h)
                else:
                    lst.append(float(h))

    for (wx, wz), hs in layers_by_xz.items():
        for h in hs:
            ceil_y = min(117, int(math.floor(h)) + 5)
            if wx == -6684 and wz in (-8206, -8205) and h == 83.0:
                ceil_y = 87  # 居住室⇔階段入口の梁（有効頭上3B: y=84,85,86）
            if wx == -6683 and wz in (-8206, -8205) and h == 83.0:
                ceil_y = 88  # 居住室天井
            safe_put((wx, ceil_y, wz), "ashen_frontier:reinforced_concrete_floor")

    for (wx, wz), hs in layers_by_xz.items():
        for h in hs:
            fy = int(math.ceil(h))
            ceil_y = min(117, int(math.floor(h)) + 5)
            if wx == -6684 and wz in (-8206, -8205) and h == 83.0:
                ceil_y = 87
            if wx == -6683 and wz in (-8206, -8205) and h == 83.0:
                ceil_y = 88
            for ay in range(fy + 1, ceil_y):
                if (wx, ay, wz) not in protected_exact:
                    safe_put((wx, ay, wz), "minecraft:air")

    for (wx, wz), hs in layers_by_xz.items():
        for h in hs:
            fy = int(math.ceil(h))
            if h == math.floor(h):
                safe_put((wx, fy, wz), "ashen_frontier:concrete_floor")
            else:
                safe_put((wx, fy, wz), "ashen_frontier:concrete_slab[type=bottom,waterlogged=false]")
                if fy - 1 >= 81 and (wx, fy - 1, wz) not in protected_exact:
                    safe_put((wx, fy - 1, wz), "ashen_frontier:reinforced_concrete_floor")

    # 3. 予備出口 (d5_exit) の3B+頭上・床・天井を再構成
    backup = routes["d5_exit"]
    backup_h = {}
    for rx, rz, h in backup:
        for dx in range(2):
            for dz in range(2):
                backup_h[(int(rx) + dx, int(rz) + dz)] = float(h)

    for (wx, wz), h in backup_h.items():
        if wx >= -6683 and -8210 <= wz <= -8202:
            continue  # 居住室内（天井 y=88 を維持）
        max_sup = h + 1.0
        for ddx, ddz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            if (wx + ddx, wz + ddz) in backup_h:
                max_sup = max(max_sup, backup_h[(wx + ddx, wz + ddz)] + 1.0)
        ceil_y = min(87, int(math.ceil(max_sup + 3.0)))
        if (wx, wz) in layers_by_xz and wx == -6685 and wz in (-8206, -8205):
            ceil_y = 88
        fy = int(math.ceil(h))
        if h == math.floor(h):
            safe_put((wx, fy, wz), "ashen_frontier:concrete_floor")
        else:
            safe_put((wx, fy, wz), "ashen_frontier:concrete_slab[type=bottom,waterlogged=false]")
            if fy - 1 >= 81 and (wx, fy - 1, wz) not in protected_exact:
                safe_put((wx, fy - 1, wz), "ashen_frontier:concrete_floor")
        for ay in range(fy + 1, ceil_y):
            if (wx, ay, wz) not in protected_exact:
                safe_put((wx, ay, wz), "minecraft:air")
        safe_put((wx, ceil_y, wz), "ashen_frontier:reinforced_concrete_floor")

    # 3.5. 階段入口の頭上3B化に伴い、階段側から居住室東壁への24B超の直通視線を遮るため
    # 既存の間仕切り壁 (x∈[-6681,-6680], z∈[-8209,-8205]) を南へ1B (z=-8204) 延長する（全経路・設備と非干渉）。
    for wx in (-6681, -6680):
        for wy in range(84, 88):
            safe_put((wx, wy, -8204), "ashen_frontier:reinforced_concrete_wall")

    # 4. 全面内装化（正規開口・D5接続口を除く全隣接自然岩をコンクリート系で覆う）
    def is_official_opening(pos) -> bool:
        x, y, z = pos
        if x == -6687 and z in (-8206, -8205) and 114 <= y <= 116:
            return True  # 地上入口開口（幅2B・頭上3B）
        if z == -8230 and x in (-6689, -6688) and 82 <= y <= 84:
            return True  # D5地下接続開口
        return False

    interior_air = {
        pos for pos, st in cells.items()
        if (st == "minecraft:air" or block_id(st).endswith("_door")) and in_allowed_volume(*pos)
        and not (pos[1] >= 90 and pos[0] >= -6684)
    }

    for (x, y, z) in sorted(interior_air):
        for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            nb = (x + dx, y + dy, z + dz)
            if is_official_opening(nb) or nb in cells or nb in retained:
                continue
            if dy == 1:
                st = "ashen_frontier:reinforced_concrete_floor"
            elif dy == -1:
                st = "ashen_frontier:concrete_floor"
            else:
                st = "ashen_frontier:reinforced_concrete_wall"
            safe_put(nb, st)

    # 5. 通過空間外（頭上3.0B超）への照明配置
    def max_nearby_support_top(tx: int, ty: int, tz: int) -> float:
        best = -1e9
        for bx in range(tx - 1, tx + 2):
            for bz in range(tz - 1, tz + 2):
                for by in range(ty - 4, ty):
                    st = cells.get((bx, by, bz), "")
                    if st == "" or st == "minecraft:air" or "sign" in st or "lantern" in st:
                        continue
                    above = cells.get((bx, by + 1, bz), "")
                    if above == "minecraft:air" or "sign" in above or "lantern" in above:
                        top = by + (0.5 if "slab[type=bottom" in st else 1.0)
                        best = max(best, top)
        return best

    def can_place_lantern(pos) -> bool:
        x, y, z = pos
        if cells.get(pos) != "minecraft:air" or pos in protected_exact or pos in retained:
            return False
        above = cells.get((x, y + 1, z), "")
        if "concrete_floor" not in above and "concrete_wall" not in above:
            return False
        open_sides = sum(
            1 for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1))
            if cells.get((x + dx, y, z + dz), "") in ("minecraft:air",) or "sign" in cells.get((x + dx, y, z + dz), "")
        )
        if open_sides < 2:
            return False
        foot = max_nearby_support_top(x, y, z)
        return math.isfinite(foot) and (y + 0.0625) - foot >= 3.0

    lanterns = []
    if can_place_lantern((-6683, 87, -8206)):
        safe_put((-6683, 87, -8206), "minecraft:lantern[hanging=true,waterlogged=false]")
        lanterns.append((-6683, 87, -8206))

    last_i = -100
    for i, (rx, rz, h) in enumerate(stairs):
        if i - last_i < 10 or h != math.floor(h):
            continue
        ly = int(h) + 4
        if ly >= 117:
            continue
        for dx in (0, 1):
            for dz in (0, 1):
                cand = (int(rx) + dx, ly, int(rz) + dz)
                if can_place_lantern(cand):
                    safe_put(cand, "minecraft:lantern[hanging=true,waterlogged=false]")
                    lanterns.append(cand)
                    last_i = i
                    break
            if last_i == i:
                break

    # 6. 差分抽出
    replacements = []
    context_replacements = []
    for pos in sorted(cells):
        new_st = cells[pos]
        if pos in orig_cells:
            if orig_cells[pos] != new_st:
                replacements.append({
                    "xyz": [pos[0], pos[1], pos[2]],
                    "from": orig_cells[pos],
                    "to": new_st,
                })
        else:
            context_replacements.append({
                "xyz": [pos[0], pos[1], pos[2]],
                "to": new_st,
            })

    # 7. 回収可能材量の集計（シェルター領域内のコンクリート系内装材）
    relics = json.loads(relics_path.read_text(encoding="utf-8"))
    recovery_map = {
        "ashen_frontier:" + e["id"]: "ashen_frontier:" + e["recovery"]
        for e in relics["entries"] if e.get("recovery")
    }
    interior_blocks = {
        "ashen_frontier:concrete_floor",
        "ashen_frontier:concrete_slab",
        "ashen_frontier:weathered_concrete_slab",
        "ashen_frontier:reinforced_concrete_floor",
        "ashen_frontier:reinforced_concrete_wall",
    }

    def count_shelter_materials(cell_map):
        by_block = Counter()
        by_recovery = Counter()
        for pos, st in cell_map.items():
            if not in_allowed_volume(*pos):
                continue
            if pos[1] >= 90 and pos[0] >= -6684:
                continue  # 地上建物側を除外
            bid = block_id(st)
            if bid in interior_blocks:
                by_block[bid] += 1
                by_recovery[recovery_map.get(bid, bid)] += 1
        return dict(sorted(by_block.items())), dict(sorted(by_recovery.items()))

    before_blocks, before_recovery = count_shelter_materials(orig_cells)
    after_blocks, after_recovery = count_shelter_materials(cells)
    delta_recovery = {
        k: after_recovery.get(k, 0) - before_recovery.get(k, 0)
        for k in sorted(set(before_recovery) | set(after_recovery))
    }

    # 8. input.json 書き出し
    input_doc = {
        "format": 1,
        "map_version": "earth_003",
        "facility": "ashen_frontier:facilities/spawn",
        "source_index": "../../../../modules/world/src/main/resources/data/ashen_frontier/structures/earth_002/index.json",
        "source_index_sha256": hashlib.sha256(index_path.read_bytes()).hexdigest(),
        "source_protection_sha256": hashlib.sha256(protection_path.read_bytes()).hexdigest(),
        "terrain_manifest_sha256": protection["terrain_manifest_sha256"],
        "shelter_bounds": sb,
        "d5_connection_bounds": [-6690, 81, -8229, -6677, 87, -8213],
        "headroom_policy": {
            "stairs_and_landings_min_B": 3.0,
            "entrance_width_min_B": 2,
            "entrance_headroom_min_B": 2.0,
            "lighting_outside_passage": True,
            "total_shelter_lanterns": sum(1 for k, v in cells.items() if "lantern" in v and in_allowed_volume(*k)),
        },
        "official_openings": [
            {"id": "surface_entrance_west", "bounds": [-6687, 114, -8206, -6687, 116, -8205]},
            {"id": "d5_north_contact", "bounds": [-6689, 82, -8230, -6688, 84, -8230]},
            {"id": "d5_east_metro_contact", "bounds": [-6687, 82, -8229, -6687, 83, -8227]},
        ],
        "recoverable_interior_materials": {
            "earth_002_blocks": before_blocks,
            "earth_003_blocks": after_blocks,
            "earth_002_recovery_items": before_recovery,
            "earth_003_recovery_items": after_recovery,
            "delta_recovery_items": delta_recovery,
            "total_earth_002_items": sum(before_recovery.values()),
            "total_earth_003_items": sum(after_recovery.values()),
        },
        "replacements": replacements,
        "context_replacements": context_replacements,
    }

    (OUT_DIR / "input.json").write_text(
        json.dumps(input_doc, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
        newline="\n",
    )

    convert_doc = {
        "format": "facility",
        "input": "input.json",
        "output": "../../../../build/shelter-003",
        "dimension": "minecraft:overworld",
        "mapVersion": "earth_003",
        "id": "ashen_frontier:facilities/earth_003/spawn",
        "rights": spawn["rights"],
        "mapping": {},
        "allowed": sorted({block_id(st) for st in cells.values()}),
        "loot": spawn["loot"],
        "decay": spawn["decay"],
    }
    (OUT_DIR / "convert.json").write_text(
        json.dumps(convert_doc, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
        newline="\n",
    )

    print(json.dumps({
        "replacements": len(replacements),
        "context_replacements": len(context_replacements),
        "lanterns": input_doc["headroom_policy"]["total_shelter_lanterns"],
        "recoverable_earth_002": input_doc["recoverable_interior_materials"]["total_earth_002_items"],
        "recoverable_earth_003": input_doc["recoverable_interior_materials"]["total_earth_003_items"],
        "delta_recovery_items": delta_recovery,
    }, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    generate()
