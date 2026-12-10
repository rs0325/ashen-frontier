"""earth_003用: 鉱業地域(R3)のD5地上歩行床・露天アプローチ自然岩床入力を生成・照合する。"""
import argparse
import hashlib
import json
import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

from generate import MAP_RESOURCES, ROOT, write_json
from generate_infrastructure import (
    _walkway_layer,
    articulated_axis,
    axis_footprint,
    axis_samples,
    column_runs,
    corrected_floor,
    height_at,
    load_tiles,
    rock_sections,
    surface_sections,
    survey_lookup,
    verify_connections,
    verify_excavation_rocks,
    verify_protection,
    verify_reachability,
    verify_recovery,
    verify_room_sightlines,
    verify_sightlines,
    verify_walkways,
    verify_water,
    walkway_sections,
)

DEFAULT_OUTPUT = ROOT / "tools/fixed-map/input/earth_003/mining_rock_surface.json"
BASE_COMMIT = "7b97fded4f23b0f5498bc8f92f9f7f69c0804ec9"
DESIGN_COMMIT = "c75cee69f623eb52e5248295d1713d532fa0c266"

ALLOWED_ROCK_SLABS = {
    "minecraft:stone": "minecraft:stone_slab",
    "minecraft:andesite": "minecraft:andesite_slab",
    "minecraft:diorite": "minecraft:diorite_slab",
    "minecraft:granite": "minecraft:granite_slab",
    "minecraft:tuff": "minecraft:tuff_slab",
    "minecraft:sandstone": "minecraft:sandstone_slab",
    "minecraft:basalt": "minecraft:cobbled_deepslate_slab",
    "ashen_frontier:gneiss": "minecraft:andesite_slab",
    "ashen_frontier:limestone": "minecraft:diorite_slab",
    "ashen_frontier:quartzite": "minecraft:diorite_slab",
    "ashen_frontier:shale": "minecraft:stone_slab",
    "ashen_frontier:slate": "minecraft:cobbled_deepslate_slab",
    "ashen_frontier:peridotite": "minecraft:tuff_slab",
    "ashen_frontier:clay_sediment": "minecraft:stone_slab",
}

_MASK64 = (1 << 64) - 1
_AXIS_TILES = {
    "city_metro": "city",
    "spawn_decline": "spawn",
    "industry_utility": "industry",
    "agriculture_utility": "agriculture",
    "mining_gallery": "gallery",
}


def _nearest_pixel(coord: int) -> int:
    return min(2047, (int(coord) + 16384 + 8) // 16)


def _java_hash(text: str) -> int:
    value = 0
    for ch in text:
        value = (31 * value + ord(ch)) & 0xFFFFFFFF
    return value - 0x100000000 if value >= 0x80000000 else value


def _java_unit(seed: int, salt_hash: int, x: int, z: int) -> float:
    n = ((seed & _MASK64) ^ ((salt_hash & 0xFFFFFFFF) << 32)
         ^ ((x * 0x9e3779b97f4a7c15) & _MASK64) ^ ((z * 0xc2b2ae3d27d4eb4f) & _MASK64))
    n = ((n ^ (n >> 30)) * 0xbf58476d1ce4e5b9) & _MASK64
    n = ((n ^ (n >> 27)) * 0x94d049bb133111eb) & _MASK64
    n = (n ^ (n >> 31)) & _MASK64
    return (n >> 11) * (2.0 ** -53)


def _java_noise(seed: int, salt_hash: int, x: float, z: float, scale: int) -> float:
    gx = math.floor(x / scale)
    gz = math.floor(z / scale)
    fx = x / scale - gx
    fz = z / scale - gz
    fx = fx * fx * (3.0 - 2.0 * fx)
    fz = fz * fz * (3.0 - 2.0 * fz)
    nw = _java_unit(seed, salt_hash, gx, gz)
    ne = _java_unit(seed, salt_hash, gx + 1, gz)
    sw = _java_unit(seed, salt_hash, gx, gz + 1)
    se = _java_unit(seed, salt_hash, gx + 1, gz + 1)
    return (nw + (ne - nw) * fx) * (1.0 - fz) + (sw + (se - sw) * fx) * fz


def _java_fbm(seed: int, salt_hash: int, x: float, z: float, scale: int) -> float:
    total_sum, weight, total_weight = 0.0, 1.0, 0.0
    for octave in range(4):
        total_sum += (_java_noise(seed + octave, salt_hash, x, z, scale) * 2.0 - 1.0) * weight
        total_weight += weight
        nx = 0.8 * x - 0.6 * z + 137.0
        z = 0.6 * x + 0.8 * z - 271.0
        x = nx
        scale //= 2
        weight *= 0.5
    return total_sum / total_weight


class RockSurfacePolicy:
    """earth_003向け: FixedTerrainと同じ地質入力でR3地上歩行床・露天アプローチの自然岩と既存岩半段を選ぶ。"""

    def __init__(self, region_raster, geology_raster, geology_profiles, fixed_seed,
                 underground=None, target_regions=(3,), preserved_boxes=(), rock_to_slab=None):
        self.region_raster = region_raster
        self.geology_raster = geology_raster
        self.fixed_seed = int(fixed_seed)
        self.target_regions = frozenset(int(r) for r in target_regions)
        self.preserved_boxes = tuple(tuple(int(v) for v in box) for box in preserved_boxes)
        self.rock_to_slab = dict(ALLOWED_ROCK_SLABS if rock_to_slab is None else rock_to_slab)
        self._h_fold = _java_hash("d4_fold")
        self._h_fold_local = _java_hash("d4_fold_local")
        salt_prefix = geology_profiles["thickness_salt"]
        self._profiles = {}
        for key, profile in geology_profiles["profiles"].items():
            layers = tuple(
                (layer["rock"], int(layer["thickness_blocks"][0]), int(layer["thickness_blocks"][1]),
                 _java_hash(f"{salt_prefix}:{key}:{layer['id']}"))
                for layer in profile["layers_top_to_bottom"]
            )
            dip = profile["dip"]
            self._profiles[int(key)] = (
                float(profile["reference_y"]),
                float(dip["anchor_xz"][0]), float(dip["anchor_xz"][1]),
                float(dip["gradient_xz"][0]), float(dip["gradient_xz"][1]),
                profile["basement"],
                layers,
            )
        self._d4_columns = {}
        self._d4_palette = ()
        if underground is not None and "d4" in underground:
            self._d4_columns = {(c["x"], c["z"]): c["runs"] for c in underground["d4"]["columns"]}
            self._d4_palette = tuple(underground["d4"]["palette"])
        self._boundary_cache = {}

    @classmethod
    def from_assets(cls, asset_dir, underground, target_regions=(3,), preserved_boxes=(), rock_to_slab=None):
        asset_dir = Path(asset_dir)
        region = np.array(Image.open(asset_dir / "region.png"))
        geology = np.array(Image.open(asset_dir / "geology.png"))
        profiles = json.loads((asset_dir / "geology_profiles.json").read_text(encoding="utf-8"))
        return cls(region, geology, profiles, underground["fixed_seed"], underground=underground,
                   target_regions=target_regions, preserved_boxes=preserved_boxes, rock_to_slab=rock_to_slab)

    @classmethod
    def from_config(cls, config_path, asset_dir, underground, verify_hashes=True):
        config = json.loads(Path(config_path).read_text(encoding="utf-8"))
        asset_dir = Path(asset_dir)
        if verify_hashes:
            for name, expected in config.get("source_asset_sha256", {}).items():
                target = asset_dir / name if "/" not in name else asset_dir.parents[1] / name
                if target.exists() and _sha256(target) != expected:
                    raise ValueError(f"003岩床入力の基準資産ハッシュが一致しません: {name}")
        boxes = [tuple(entry["bounds_xz"]) for entry in config.get("preserved_facility_boxes_xz", ())]
        return cls.from_assets(asset_dir, underground,
                               target_regions=config.get("target_regions", (3,)),
                               preserved_boxes=boxes,
                               rock_to_slab=config.get("rock_to_slab", ALLOWED_ROCK_SLABS))

    def region_at(self, x: int, z: int) -> int:
        return int(self.region_raster[_nearest_pixel(z), _nearest_pixel(x)])

    def geology_at(self, x: int, z: int) -> int:
        return int(self.geology_raster[_nearest_pixel(z), _nearest_pixel(x)])

    def in_preserved_structure(self, x: int, z: int) -> bool:
        return any(x0 <= x <= x1 and z0 <= z <= z1 for x0, z0, x1, z1 in self.preserved_boxes)

    def applies_at(self, x: int, z: int) -> bool:
        return self.region_at(x, z) in self.target_regions and not self.in_preserved_structure(x, z)

    def _boundaries(self, x: int, z: int):
        key = (x, z)
        cached = self._boundary_cache.get(key)
        if cached is not None:
            return cached
        gid = self.geology_at(x, z)
        ref_y, ax, az, gx, gz, basement, layers = self._profiles[gid]
        top = ref_y + (x - ax) * gx + (z - az) * gz
        top += (_java_fbm(self.fixed_seed, self._h_fold, x, z, 840) * 18.0
                + _java_fbm(self.fixed_seed, self._h_fold_local, x, z, 310) * 6.0)
        bounds = []
        for i, (rock, mn, mx, salt_hash) in enumerate(layers):
            top -= mn + (mx - mn) * _java_noise(self.fixed_seed, salt_hash, x, z, 570 + i * 137)
            bounds.append((math.floor(top + 0.5), rock))
        result = (tuple(bounds), basement)
        if len(self._boundary_cache) >= 262144:
            self._boundary_cache.clear()
        self._boundary_cache[key] = result
        return result

    def rock_at(self, x: int, y: int, z: int) -> str:
        runs = self._d4_columns.get((x, z))
        if runs is not None:
            for low, high, at in zip(runs[::3], runs[1::3], runs[2::3]):
                if low <= y <= high:
                    host = self._d4_palette[at][1]
                    if host in self.rock_to_slab:
                        return host
                    break
        bounds, basement = self._boundaries(x, z)
        for boundary, rock in bounds:
            if y > boundary:
                return rock
        return basement

    def floor_block(self, x: int, y: int, z: int, half: bool = False) -> str:
        rock = self.rock_at(x, y, z)
        if not half:
            return rock
        slab = self.rock_to_slab.get(rock)
        if slab is None:
            raise ValueError(f"母岩に対応する許可岩半段がありません: {rock}")
        return slab


def _sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


def _facility_boxes(struct_index):
    boxes = []
    for entry in struct_index:
        if not entry["id"].startswith("ashen_frontier:facilities/"):
            continue
        ox, _, oz = entry["origin"]
        xs, zs = [], []
        for piece in entry["pieces"]:
            b = piece["bounds"]
            xs.extend([ox + b[0], ox + b[3]])
            zs.extend([oz + b[2], oz + b[5]])
        boxes.append(dict(id=entry["id"], bounds_xz=[min(xs), min(zs), max(xs), max(zs)]))
    return boxes


def cells_from_d5(underground):
    palette = underground["d5"]["palette"]
    cells = {}
    for column in underground["d5"]["columns"]:
        x, z = column["x"], column["z"]
        runs = column["runs"]
        for lo, hi, at in zip(runs[::3], runs[1::3], runs[2::3]):
            block = palette[at]
            for y in range(lo, hi + 1):
                cells[(x, y, z)] = block
    return cells


def target_floor_cells(source, tiles, ground, policy: RockSurfacePolicy):
    """対象地域(R3)の地上歩行床・露天アプローチで自然岩床へ置換する(x, y, z)集合を返す。"""
    targets = set()
    pavement = surface_sections(source["walkways"])
    for item in source["walkways"]:
        if item["kind"] != "underground":
            for (x, z) in _walkway_layer(item, False):
                if not policy.applies_at(x, z):
                    continue
                floor = pavement[(x, z)]
                surface, flags, _ = ground(x, z)
                if flags & 2:
                    continue
                support = math.floor(floor) + (floor % 1 != 0)
                targets.add((x, support, z))
                if not (flags & 3):
                    for y in range(surface + 1, support):
                        targets.add((x, y, z))
            for (x, z), floor in rock_sections(item).items():
                if not policy.applies_at(x, z):
                    continue
                surface, flags, _ = ground(x, z)
                support = math.floor(floor) + (floor % 1 != 0)
                if support + 3 >= surface and not (flags & 3):
                    targets.add((x, support, z))
                    for y in range(surface + 1, support):
                        targets.add((x, y, z))
        else:
            for (x, z), floor in walkway_sections(item["points"]).items():
                if not policy.applies_at(x, z):
                    continue
                surface, flags, _ = ground(x, z)
                support = math.floor(floor) + (floor % 1 != 0)
                if support + 3 >= surface and not (flags & 3):
                    targets.add((x, support, z))
    for item in source.get("underground", ()):
        tile = tiles[_AXIS_TILES[item["id"]]]
        samples = axis_samples(articulated_axis(item))
        headroom = item["headroom_B"][1]
        half_width = min(item["walk_width_B"][1], max(3, item["walk_width_B"][0])) / 2
        limit = item.get("portal_transition_B", 0)
        floors, _, _ = corrected_floor(samples, tile, half_width, headroom, limit)
        for idx, (x, z, _, _, normal) in enumerate(samples):
            floor = math.floor(floors[idx] * 2 + 1e-8) / 2
            support = math.ceil(floor)
            for cx, cz in axis_footprint(x, z, normal, half_width):
                if not policy.applies_at(cx, cz):
                    continue
                surface, flags, _ = height_at(tile, cx, cz)
                if support + headroom >= surface and not (flags & 3):
                    targets.add((cx, support, cz))
                    for y in range(surface + 1, support):
                        targets.add((cx, y, cz))
    return targets


def apply_rock_surface(cells, source, tiles, ground, policy: RockSurfacePolicy):
    """確定済みD5セルに対し、R3地上歩行床・露天アプローチのコンクリート床/半段を自然岩・既存岩半段へ置換する。"""
    targets = target_floor_cells(source, tiles, ground, policy)
    updated = dict(cells)
    for key in targets:
        block = updated.get(key)
        if block == "ashen_frontier:concrete_floor":
            updated[key] = policy.floor_block(key[0], key[1], key[2], half=False)
        elif block == "ashen_frontier:concrete_slab":
            updated[key] = policy.floor_block(key[0], key[1], key[2], half=True)
    return updated


def _collect_boundary_samples(src, tiles, ground, policy, cells, orig_cells):
    samples = []
    seen = set()
    pavement = surface_sections(src["walkways"])

    def add_sample(category, segment_id, x, y, z, note):
        key = (category, segment_id, x, y, z)
        if key in seen:
            return
        seen.add(key)
        expected = cells.get((x, y, z))
        before = orig_cells.get((x, y, z))
        if expected is None or expected == "minecraft:air" or before == "minecraft:air":
            return
        samples.append(dict(
            category=category,
            segment_id=segment_id,
            xyz=[int(x), int(y), int(z)],
            region=policy.region_at(x, z),
            geology_profile=policy.geology_at(x, z),
            native_rock=policy.rock_at(x, y, z),
            earth_002_block=before,
            earth_003_block=expected,
            in_preserved_facility=policy.in_preserved_structure(x, z),
            note=note,
        ))

    def surface_support(x, z, fallback_fl):
        fl = pavement.get((x, z), fallback_fl)
        return math.floor(fl) + (fl % 1 != 0)

    # 1. 地域境界（R1<->R3, R2<->R3, R3<->R7）
    region_pairs_found = set()
    for w in src["walkways"]:
        if w["kind"] == "underground":
            continue
        pts = w["points"]
        for a, b in zip(pts, pts[1:]):
            ra = policy.region_at(a[0], a[1])
            rb = policy.region_at(b[0], b[1])
            if ra != rb and 3 in (ra, rb):
                pair = tuple(sorted((ra, rb)))
                if pair not in region_pairs_found:
                    ax, az = int(a[0]), int(a[1])
                    bx, bz = int(b[0]), int(b[1])
                    sa, sb = surface_support(ax, az, a[2]), surface_support(bx, bz, b[2])
                    if cells.get((ax, sa, az)) not in (None, "minecraft:air") and cells.get((bx, sb, bz)) not in (None, "minecraft:air"):
                        region_pairs_found.add(pair)
                        add_sample("region_boundary", w["id"], ax, sa, az, f"R{pair[0]}-R{pair[1]}地域境界")
                        add_sample("region_boundary", w["id"], bx, sb, bz, f"R{pair[0]}-R{pair[1]}地域境界")

    # 2. 施設入口境界（F3 mining の内外切替）
    fac_boundary_found = False
    for w in src["walkways"]:
        if w["kind"] == "underground" or fac_boundary_found:
            continue
        pts = w["points"]
        for a, b in zip(pts, pts[1:]):
            ax, az = int(a[0]), int(a[1])
            bx, bz = int(b[0]), int(b[1])
            in_a = policy.in_preserved_structure(ax, az)
            in_b = policy.in_preserved_structure(bx, bz)
            if in_a != in_b and policy.region_at(ax, az) == 3 and policy.region_at(bx, bz) == 3:
                sa, sb = surface_support(ax, az, a[2]), surface_support(bx, bz, b[2])
                if cells.get((ax, sa, az)) not in (None, "minecraft:air") and cells.get((bx, sb, bz)) not in (None, "minecraft:air"):
                    add_sample("facility_boundary", w["id"], ax, sa, az, "F3施設内部構造床とR3自然岩床の境界")
                    add_sample("facility_boundary", w["id"], bx, sb, bz, "F3施設内部構造床とR3自然岩床の境界")
                    fac_boundary_found = True
                    break

    # 3. 露天アプローチ <-> 地下坑道（被覆区間）の入口境界
    for target_id in ("mine-entry-M01", "terminal-M10"):
        w = next((item for item in src["walkways"] if item["id"] == target_id), None)
        if w is None:
            continue
        pts = w["points"]
        for a, b in zip(pts, pts[1:]):
            sa = ground(int(a[0]), int(a[1]))[0]
            sb = ground(int(b[0]), int(b[1]))[0]
            sup_a = math.floor(a[2]) + (a[2] % 1 != 0)
            sup_b = math.floor(b[2]) + (b[2] % 1 != 0)
            open_a = sup_a + 3 >= sa
            open_b = sup_b + 3 >= sb
            if open_a != open_b and policy.applies_at(int(a[0]), int(a[1])) and policy.applies_at(int(b[0]), int(b[1])):
                add_sample("portal_boundary", target_id, int(a[0]), sup_a, int(a[1]),
                           "露天アプローチ側" if open_a else "地下坑道(被覆)側")
                add_sample("portal_boundary", target_id, int(b[0]), sup_b, int(b[1]),
                           "露天アプローチ側" if open_b else "地下坑道(被覆)側")
                break

    # 4. 岩半段（全7種の許可既存岩半段）と直隣接の自然岩フルブロックの代表標本
    allowed_slabs = set(ALLOWED_ROCK_SLABS.values())
    slabs_found = set()
    for w in src["walkways"]:
        if w["kind"] == "underground":
            continue
        surf_secs = _walkway_layer(w, False)
        pts = w["points"]
        for a, b in zip(pts, pts[1:]):
            if bool(a[2] % 1) == bool(b[2] % 1):
                continue
            slab_pt, full_pt = (a, b) if (a[2] % 1) else (b, a)
            sx, sz, sfl = int(slab_pt[0]), int(slab_pt[1]), slab_pt[2]
            fx, fz, ffl = int(full_pt[0]), int(full_pt[1]), full_pt[2]
            if (sx, sz) not in surf_secs or (fx, fz) not in surf_secs:
                continue
            if not (policy.applies_at(sx, sz) and policy.applies_at(fx, fz)):
                continue
            if (ground(sx, sz)[1] & 2) or (ground(fx, fz)[1] & 2):
                continue
            ssup = math.floor(sfl) + 1
            fsup = math.floor(ffl)
            sblk = cells.get((sx, ssup, sz))
            fblk = cells.get((fx, fsup, fz))
            if sblk in allowed_slabs and fblk in ALLOWED_ROCK_SLABS and sblk not in slabs_found:
                slabs_found.add(sblk)
                add_sample("rock_slab_step", w["id"], sx, ssup, sz, f"許可岩半段({sblk})")
                add_sample("rock_slab_step", w["id"], fx, fsup, fz, f"隣接自然岩({fblk})")

    # 5. 水上橋（R3内の保持対象）
    for w in src["walkways"]:
        if w["id"] != "route-C-4":
            continue
        for (x, z), fl in sorted(_walkway_layer(w, False).items()):
            if policy.region_at(x, z) == 3 and (ground(x, z)[1] & 2):
                sup = math.floor(fl) + (fl % 1 != 0)
                add_sample("preserved_bridge", w["id"], x, sup, z, "R3水上橋の床(保持)")
                break

    return samples


def build_document(run_full_verify=False):
    input_dir = ROOT / "tools/fixed-map/input/earth_002"
    asset_dir = ROOT / MAP_RESOURCES / "earth_002"
    struct_dir = ROOT / "modules/world/src/main/resources/data/ashen_frontier/structures/earth_002"

    src = json.loads((input_dir / "infrastructure.json").read_text(encoding="utf-8"))
    ug = json.loads((asset_dir / "underground.json").read_text(encoding="utf-8"))
    index = json.loads((asset_dir / "index.json").read_text(encoding="utf-8"))
    struct_index = json.loads((struct_dir / "index.json").read_text(encoding="utf-8"))
    tiles = load_tiles(input_dir, src)
    ground = survey_lookup(tiles)

    facility_boxes = _facility_boxes(struct_index)
    preserved_boxes = [tuple(item["bounds_xz"]) for item in facility_boxes]
    policy = RockSurfacePolicy.from_assets(asset_dir, ug, target_regions=(3,), preserved_boxes=preserved_boxes)

    orig_cells = cells_from_d5(ug)
    cells = apply_rock_surface(orig_cells, src, tiles, ground, policy)

    palette = sorted(set(cells.values()))
    cols = column_runs(cells, palette)
    orig_cols = ug["d5"]["columns"]
    orig_pal = ug["d5"]["palette"]
    orig_xz = {(c["x"], c["z"]) for c in orig_cols}
    new_xz = {(c["x"], c["z"]) for c in cols}
    if orig_xz != new_xz:
        raise ValueError(f"D5施工列集合がearth_002と一致しません: +{len(new_xz - orig_xz)} -{len(orig_xz - new_xz)}")

    changed_by_material = {}
    non_r3_changed = 0
    facility_changed = 0
    for key, new_block in cells.items():
        old_block = orig_cells.get(key)
        if old_block != new_block:
            if policy.region_at(key[0], key[2]) != 3:
                non_r3_changed += 1
            if policy.in_preserved_structure(key[0], key[2]):
                facility_changed += 1
            pair_key = f"{old_block} -> {new_block}"
            changed_by_material[pair_key] = changed_by_material.get(pair_key, 0) + 1
    if non_r3_changed or facility_changed:
        raise ValueError(f"保持対象が変更されました: non_r3={non_r3_changed}, facility={facility_changed}")

    if run_full_verify:
        pavement = surface_sections(src["walkways"])
        axes = index["infrastructure"]["axes"]
        verify_water(cells, ground)
        verify_excavation_rocks(ug, cells, ground)
        graph = dict(nodes=set(), edges=set())
        walking = verify_walkways(src, ug, axes, cells, ground, pavement, graph)
        verify_connections(src, ug, cells, ground, pavement, walking, graph)
        _, reachable = verify_reachability(src, walking, graph, ug, cells, ground)
        verify_recovery(ug, reachable, cells, ground)
        verify_sightlines(src, walking, ug, cells, ground, pavement)
        verify_room_sightlines(src, ug, cells, ground)
        ug_check = dict(ug, d5=dict(schema_version=1, palette=palette, columns=cols))
        verify_protection(ug_check)

    # 対象区間と保持区間の一覧化
    target_segments = []
    preserved_surface_pavement = []
    preserved_underground_only = []
    preserved_rock_passages = []
    preserved_bridges_in_r3 = []
    preserved_facility_overlaps = []

    for w in src["walkways"]:
        wid = w["id"]
        if w["kind"] != "underground":
            surf_secs = _walkway_layer(w, False)
            rock_secs = rock_sections(w)
            if rock_secs:
                preserved_rock_passages.append(dict(id=wid, underground_rock_columns=len(rock_secs)))
            r3_cols = 0
            bridge_r3 = 0
            fac_r3 = 0
            other_regions = {}
            geos = set()
            rocks = set()
            for (x, z), fl in surf_secs.items():
                r = policy.region_at(x, z)
                if r != 3:
                    other_regions[str(r)] = other_regions.get(str(r), 0) + 1
                    continue
                if policy.in_preserved_structure(x, z):
                    fac_r3 += 1
                    continue
                _, flags, _ = ground(x, z)
                if flags & 2:
                    bridge_r3 += 1
                    continue
                r3_cols += 1
                geos.add(policy.geology_at(x, z))
                sup = math.floor(fl) + (fl % 1 != 0)
                rocks.add(policy.rock_at(x, sup, z))
            if r3_cols:
                target_segments.append(dict(
                    id=wid,
                    category="surface_walkway",
                    r3_rock_columns=r3_cols,
                    geology_profiles=sorted(geos),
                    native_rocks=sorted(rocks),
                ))
            if other_regions:
                preserved_surface_pavement.append(dict(id=wid, regions_columns=other_regions))
            if bridge_r3:
                preserved_bridges_in_r3.append(dict(id=wid, bridge_columns=bridge_r3))
            if fac_r3:
                preserved_facility_overlaps.append(dict(id=wid, kind="surface", facility_columns=fac_r3))
        else:
            secs = walkway_sections(w["points"])
            open_r3 = 0
            covered_cols = 0
            fac_r3 = 0
            geos = set()
            rocks = set()
            for (x, z), fl in secs.items():
                surf, flags, _ = ground(x, z)
                sup = math.floor(fl) + (fl % 1 != 0)
                is_open = sup + 3 >= surf and not (flags & 3)
                if is_open and policy.region_at(x, z) == 3:
                    if policy.in_preserved_structure(x, z):
                        fac_r3 += 1
                    else:
                        open_r3 += 1
                        geos.add(policy.geology_at(x, z))
                        rocks.add(policy.rock_at(x, sup, z))
                else:
                    covered_cols += 1
            if open_r3:
                target_segments.append(dict(
                    id=wid,
                    category="open_pit_approach_walkway",
                    r3_rock_columns=open_r3,
                    covered_underground_columns=covered_cols,
                    geology_profiles=sorted(geos),
                    native_rocks=sorted(rocks),
                ))
            else:
                preserved_underground_only.append(dict(id=wid, underground_columns=covered_cols))
            if fac_r3:
                preserved_facility_overlaps.append(dict(id=wid, kind="underground", facility_columns=fac_r3))

    preserved_axes = []
    for item in src["underground"]:
        tile = tiles[_AXIS_TILES[item["id"]]]
        samples = axis_samples(articulated_axis(item))
        headroom = item["headroom_B"][1]
        half_width = min(item["walk_width_B"][1], max(3, item["walk_width_B"][0])) / 2
        limit = item.get("portal_transition_B", 0)
        floors, _, _ = corrected_floor(samples, tile, half_width, headroom, limit)
        open_r3_cols, fac_r3_cols, covered_cols = set(), set(), set()
        geos, rocks = set(), set()
        for idx, (x, z, _, _, normal) in enumerate(samples):
            fl = math.floor(floors[idx] * 2 + 1e-8) / 2
            sup = math.ceil(fl)
            for cx, cz in axis_footprint(x, z, normal, half_width):
                surf, flags, _ = height_at(tile, cx, cz)
                is_open = sup + headroom >= surf and not (flags & 3)
                if is_open and policy.region_at(cx, cz) == 3:
                    if policy.in_preserved_structure(cx, cz):
                        fac_r3_cols.add((cx, cz))
                    else:
                        open_r3_cols.add((cx, cz))
                        geos.add(policy.geology_at(cx, cz))
                        rocks.add(policy.rock_at(cx, sup, cz))
                else:
                    covered_cols.add((cx, cz))
        if open_r3_cols:
            target_segments.append(dict(
                id=item["id"],
                category="open_pit_approach_axis",
                r3_rock_columns=len(open_r3_cols),
                covered_underground_columns=len(covered_cols),
                geology_profiles=sorted(geos),
                native_rocks=sorted(rocks),
            ))
        preserved_axes.append(dict(
            id=item["id"],
            covered_underground_columns=len(covered_cols),
            preserved_facility_open_columns=len(fac_r3_cols),
        ))

    boundary_samples = _collect_boundary_samples(src, tiles, ground, policy, cells, orig_cells)

    document = dict(
        schema_version=1,
        map_version="earth_003",
        base_map_version="earth_002",
        prerequisites=dict(
            issue_103_merge_commit=BASE_COMMIT,
            design_pr_168_merge_commit=DESIGN_COMMIT,
        ),
        source_asset_sha256={
            "manifest.json": _sha256(asset_dir / "manifest.json"),
            "region.png": _sha256(asset_dir / "region.png"),
            "geology.png": _sha256(asset_dir / "geology.png"),
            "geology_profiles.json": _sha256(asset_dir / "geology_profiles.json"),
            "underground.json": _sha256(asset_dir / "underground.json"),
            "structures/earth_002/index.json": _sha256(struct_dir / "index.json"),
            "structures/earth_002/protection.json": _sha256(struct_dir / "protection.json"),
        },
        target_regions=[3],
        geology_source="shared_with_fixed_terrain",
        rock_to_slab=ALLOWED_ROCK_SLABS,
        preserved_facility_boxes_xz=facility_boxes,
        preserved_rules=dict(
            regions=[1, 2, 4, 5, 6, 7],
            bridges="water_flags_bit_1",
            underground="d4_supports_waterproofing_ore_faces_and_covered_d5_tunnels",
            facility_interiors="preserved_facility_boxes_xz",
        ),
        metrics=dict(
            earth_002_d5_columns=len(orig_cols),
            earth_003_d5_columns=len(cols),
            d5_column_delta=len(cols) - len(orig_cols),
            features_delta=0,
            extra_global_search=False,
            changed_cells=sum(changed_by_material.values()),
            non_r3_changed_cells=non_r3_changed,
            facility_changed_cells=facility_changed,
            palette_before=len(orig_pal),
            palette_after=len(palette),
            changed_by_material=dict(sorted(changed_by_material.items(), key=lambda kv: (-kv[1], kv[0]))),
        ),
        target_segments=target_segments,
        preserved_segments=dict(
            surface_pavement_outside_r3=preserved_surface_pavement,
            underground_axes=preserved_axes,
            underground_only_walkways=preserved_underground_only,
            local_rock_passages=preserved_rock_passages,
            bridges_in_r3=preserved_bridges_in_r3,
            facility_interior_overlaps=preserved_facility_overlaps,
        ),
        boundary_samples=boundary_samples,
    )
    return document, policy, cells, orig_cells


def render_preview(output_path: Path, policy: RockSurfacePolicy, cells, orig_cells):
    """R3地域のD5地上歩行床・露天アプローチの材質切替と境界確認図をヘッドレスで生成する。"""
    x0, z0, x1, z1, step = -12800, -13600, -4800, -7600, 8
    w, h = (x1 - x0) // step, (z1 - z0) // step
    canvas = np.full((h, w, 3), (26, 28, 32), dtype=np.uint8)

    reg_bg = {
        0: (18, 24, 34),
        1: (46, 44, 52),
        2: (38, 48, 38),
        3: (64, 58, 52),
        4: (54, 46, 36),
        5: (48, 42, 46),
        6: (36, 44, 50),
        7: (52, 58, 66),
    }
    for py in range(h):
        wz = z0 + py * step
        rz = _nearest_pixel(wz)
        for px in range(w):
            wx = x0 + px * step
            rx = _nearest_pixel(wx)
            r = int(policy.region_raster[rz, rx])
            canvas[py, px] = reg_bg.get(r, (30, 30, 30))

    rock_colors = {
        "ashen_frontier:gneiss": (150, 142, 140),
        "minecraft:diorite": (222, 222, 222),
        "minecraft:granite": (188, 122, 98),
        "ashen_frontier:limestone": (205, 198, 170),
        "ashen_frontier:clay_sediment": (148, 162, 184),
        "minecraft:stone": (132, 132, 132),
        "ashen_frontier:shale": (108, 114, 126),
        "minecraft:sandstone": (222, 204, 146),
        "ashen_frontier:peridotite": (110, 148, 86),
        "ashen_frontier:slate": (84, 92, 102),
        "ashen_frontier:quartzite": (235, 224, 212),
        "minecraft:andesite_slab": (165, 165, 165),
        "minecraft:diorite_slab": (235, 235, 235),
        "minecraft:granite_slab": (205, 136, 110),
        "minecraft:stone_slab": (146, 146, 146),
        "minecraft:sandstone_slab": (236, 218, 160),
        "minecraft:tuff_slab": (122, 156, 102),
        "minecraft:cobbled_deepslate_slab": (96, 102, 114),
        "ashen_frontier:concrete_floor": (230, 78, 78),
        "ashen_frontier:concrete_slab": (245, 118, 92),
        "ashen_frontier:corroded_steel_floor": (82, 188, 224),
    }

    top_floor = {}
    for (x, y, z), block in cells.items():
        if not (x0 <= x < x1 and z0 <= z < z1) or block not in rock_colors:
            continue
        prev = top_floor.get((x, z))
        if prev is None or y > prev[0]:
            top_floor[(x, z)] = (y, block)

    for (x, z), (_, block) in top_floor.items():
        px = (x - x0) // step
        py = (z - z0) // step
        canvas[py, px] = rock_colors[block]

    image = Image.fromarray(canvas)
    draw = ImageDraw.Draw(image)
    for bx0, bz0, bx1, bz1 in policy.preserved_boxes:
        if bx1 < x0 or bx0 >= x1 or bz1 < z0 or bz0 >= z1:
            continue
        rx0, ry0 = max(0, (bx0 - x0) // step), max(0, (bz0 - z0) // step)
        rx1, ry1 = min(w - 1, (bx1 - x0) // step), min(h - 1, (bz1 - z0) // step)
        draw.rectangle([rx0 - 2, ry0 - 2, rx1 + 2, ry1 + 2], outline=(64, 240, 255), width=2)

    draw.rectangle([10, 10, 320, 185], fill=(16, 18, 22), outline=(120, 120, 128))
    legend = [
        ("R3 Native Rock (Gneiss)", (150, 142, 140)),
        ("R3 Native Rock (Diorite/Limestone)", (222, 222, 222)),
        ("R3 Native Rock (Granite)", (188, 122, 98)),
        ("R3 Native Rock (Sandstone)", (222, 204, 146)),
        ("R3 Native Rock (Peridotite/Tuff)", (110, 148, 86)),
        ("Preserved Concrete (R1/R2/R5/R7/F3)", (230, 78, 78)),
        ("Preserved Steel Bridge", (82, 188, 224)),
        ("Preserved Facility Box (Cyan)", (64, 240, 255)),
    ]
    for i, (label, color) in enumerate(legend):
        yy = 20 + i * 20
        draw.rectangle([20, yy, 34, yy + 12], fill=color)
        draw.text((42, yy), label, fill=(235, 235, 240))

    output_path.parent.mkdir(parents=True, exist_ok=True)
    image.save(output_path)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--verify", action="store_true")
    parser.add_argument("--render", type=Path, default=None)
    args = parser.parse_args()
    document, policy, cells, orig_cells = build_document(run_full_verify=args.verify)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    write_json(args.output, document)
    if args.render is not None:
        render_preview(args.render, policy, cells, orig_cells)
    print(f"Wrote {args.output} (target_segments={len(document['target_segments'])}, "
          f"changed_cells={document['metrics']['changed_cells']}, "
          f"d5_column_delta={document['metrics']['d5_column_delta']})")


if __name__ == "__main__":
    main()
