"""earth_002の承認済み人工地下・通行面を固定区間へ制作する。"""
import json
import math
from array import array
from collections import deque
from functools import lru_cache, partial
from itertools import permutations
from pathlib import Path

import numpy as np
from PIL import Image

NEIGHBORS = [(1, 0), (-1, 0), (0, 1), (0, -1)]


def load_tiles(input_dir, source):
    ground = np.array(Image.open(input_dir / "infrastructure_surface.png"), dtype=np.uint16)
    cover = np.array(Image.open(input_dir / "infrastructure_cover.png"))
    result = {}
    for tile in source["terrain_tiles"]:
        x, z = tile["atlas_xy"]
        x0, z0, x1, z1 = tile["bounds"]
        raw = ground[z:z+z1-z0, x:x+x1-x0]
        result[tile["id"]] = (tile["bounds"], (raw >> 6).astype(np.int16)-128, (raw & 63).astype(np.uint8),
                              cover[z:z+z1-z0, x:x+x1-x0])
    return result


def height_at(tile, x, z):
    bounds, heights, flags, cover = tile
    if not bounds[0] <= x < bounds[2] or not bounds[1] <= z < bounds[3]:
        raise ValueError(f"制作標本の外を参照しました: {x}, {z}")
    ix, iz = x-bounds[0], z-bounds[1]
    return int(heights[iz, ix]), int(flags[iz, ix]), int(cover[iz, ix])


def axis_samples(points):
    values = np.array(points, float)
    station = 0.
    result = []
    for a, b in zip(values, values[1:]):
        length = math.dist(a[:2], b[:2])
        normal = np.array([-(b[1]-a[1]), b[0]-a[0]]) / length
        for t in np.linspace(0, 1, max(1, math.ceil(length)), endpoint=False):
            v = a + (b-a)*t
            result.append((float(v[0]), float(v[1]), float(v[2]), station+t*length, normal))
        station += length
    result.append((*map(float, values[-1]), station, result[-1][4]))
    return result


def axis_footprint(x, z, normal, half_width):
    radius = math.ceil(half_width+1)
    forward = np.array([normal[1], -normal[0]])
    result = []
    for cx in range(math.floor(x)-radius, math.ceil(x)+radius+1):
        for cz in range(math.floor(z)-radius, math.ceil(z)+radius+1):
            dx, dz = cx-x, cz-z
            if abs(dx*normal[0]+dz*normal[1]) < half_width and abs(dx*forward[0]+dz*forward[1]) <= .75:
                result.append((cx, cz))
    return result


def corrected_floor(samples, tile, half_width, headroom, portal_limit, surface_limit=None):
    heights = []
    for x, z, floor, at, normal in samples:
        heights.append(min(min(height_at(tile, cx, cz)[0], math.floor(surface_limit(cx, cz)-1))
                           if surface_limit is not None else height_at(tile, cx, cz)[0]
                           for cx, cz in axis_footprint(x, z, normal, half_width)))
    original = np.array([s[2] for s in samples])
    floor = original.copy()
    for i, value in enumerate(samples):
        if value[3] >= portal_limit:
            floor[i] = min(floor[i], heights[i]-headroom-12)
    for i in range(1, len(floor)):
        floor[i] = min(floor[i], floor[i-1]+(samples[i][3]-samples[i-1][3])/8)
    for i in range(len(floor)-2, -1, -1):
        floor[i] = min(floor[i], floor[i+1]+(samples[i+1][3]-samples[i][3])/8)
    return floor, heights, original


def protected_ore(underground):
    return {(column["x"], y, column["z"])
            for deposit in underground["deposits"]
            for column in deposit["ore_columns"] for y in column["ys"]}


def column_runs(cells, palette):
    indices = {block: index for index, block in enumerate(palette)}
    columns = {}
    for (x, y, z), block in cells.items():
        columns.setdefault((x, z), []).append((y, indices[block]))
    result = []
    for (x, z), values in sorted(columns.items()):
        runs = []
        for y, block in sorted(values):
            if runs and runs[-1] == block and runs[-2]+1 == y:
                runs[-2] = y
            else:
                runs.extend([y, y, block])
        result.append(dict(x=x, z=z, runs=runs))
    return result


def articulated_axis(item):
    """制御点を保ち、不等長の短い屈曲で一様な坑道を分節する。"""
    from generate import curved_points

    seed = 520026+sum((i+1)*ord(c) for i, c in enumerate(item["id"]))
    rng = np.random.default_rng(seed)
    values = item["axis_x_z_floor_y"]
    result = []
    side = 1
    approach = item["id"] == "spawn_decline"
    spacing = (7, 11) if approach else (4, 10)
    excursion = (1.8, 2.8) if approach else (2.2, 3.8)
    for part, (a, b) in enumerate(zip(values, values[1:])):
        a, b = np.array(a, float), np.array(b, float)
        delta = b[:2]-a[:2]
        length = float(np.linalg.norm(delta))
        normal = np.array([-delta[1], delta[0]])/length
        bend = 1.15 if approach and part == 0 else (
            1.3 if item["id"] == "city_metro" and part == len(values)-2 else 1)
        knots = [a[:2].tolist()]
        station = float(rng.uniform(*spacing))
        while station < length-4:
            point = a[:2]+delta*(station/length)+normal*side*rng.uniform(*excursion)*bend
            knots.append(point.tolist())
            side = -side
            station += float(rng.uniform(*spacing))
        knots.append(b[:2].tolist())
        for x, z in curved_points(knots, seed+part, spacing=.6):
            if result and result[-1][:2] == [x, z]:
                continue
            t = float(np.clip(np.dot(np.array([x, z])-a[:2], delta)/(length*length), 0, 1))
            result.append([x, z, float(a[2]+t*(b[2]-a[2]))])
    return result


def artificial_axes(source, tiles, put, surface_limit=None):
    records = []
    sections = {}

    def section_at(x, z, floor, ceiling):
        levels = sections.setdefault((x, z), {})
        levels[floor] = max(levels.get(floor, -128), ceiling)

    names = {"city_metro": "city", "spawn_decline": "spawn", "industry_utility": "industry",
             "agriculture_utility": "agriculture", "mining_gallery": "gallery"}
    for item in source["underground"]:
        tile = tiles[names[item["id"]]]
        samples = axis_samples(articulated_axis(item))
        headroom = item["headroom_B"][1]
        half_width = min(item["walk_width_B"][1], max(3, item["walk_width_B"][0]))/2
        limit = item.get("portal_transition_B", 0)
        floors, ground, original = corrected_floor(samples, tile, half_width, headroom, limit, surface_limit)
        if floors[0] < samples[0][2]-1e-8:
            raise ValueError("入口の床と勾配が両立しません: "+item["id"])
        nodes = []
        maximum_cut = 0
        maximum_fill = 0
        minimum_roof = 10000
        for index, (x, z, old, at, normal) in enumerate(samples):
            floor = math.floor(floors[index]*2+1e-8)/2
            nodes.append([round(x), round(z), floor])
            for cx, cz in axis_footprint(x, z, normal, half_width):
                surface, flags, cover = height_at(tile, cx, cz)
                if flags & 3 and floor+headroom > surface-12:
                    raise ValueError("人工地下が水体の封止を侵します: "+item["id"])
                roof = surface-math.ceil(floor)-headroom
                if at >= limit:
                    minimum_roof = min(minimum_roof, roof)
                    if roof < 12:
                        raise ValueError("人工地下の覆い不足: "+item["id"])
                cut = max(0, surface-floor) if floor+headroom >= surface else 0
                maximum_cut = max(maximum_cut, cut)
                maximum_fill = max(maximum_fill, floor-surface)
                if floor > surface and (flags & 15 or floor-surface > 6):
                    raise ValueError("開口アプローチの支持/盛高条件を満たしません: "+item["id"])
                if cut > 6:
                    raise ValueError("入口の切土が6Bを超えます: "+item["id"])
                ceiling = math.ceil(floor)+headroom
                if ceiling >= surface and not flags & 3:
                    ceiling = max(ceiling, surface+cover)
                section_at(cx, cz, floor, ceiling)
        terminals = []
        for end, size in zip((0, -1), item.get("terminal_rooms_B", [])):
            cx, cz, floor = nodes[end]
            normal = samples[end][4]
            forward = np.array([normal[1], -normal[0]])
            width, depth, height = size
            count = 0
            for along in range(-math.ceil(depth/2), math.ceil(depth/2)+1):
                for side in range(-math.ceil(width/2), math.ceil(width/2)+1):
                    # 非対称の隅を残し、予約の外接寸法内に収める。
                    if abs(along) > depth/2 or abs(side) > width/2 or (
                            along > depth*.22 and side > width*.28):
                        continue
                    if end == -1 and side < -width/2+2:
                        continue
                    point = np.array([cx, cz])+forward*along+normal*side
                    x, z = map(round, point)
                    corners = [np.array([x+dx-cx-.5, z+dz-cz-.5])
                               for dx, dz in ((0, 0), (1, 0), (0, 1), (1, 1))]
                    if any(abs(float(np.dot(corner, normal))) > width/2 or
                           abs(float(np.dot(corner, forward))) > depth/2 for corner in corners):
                        continue
                    surface, flags, cover = height_at(tile, x, z)
                    roof_surface = surface if surface_limit is None else min(surface, math.floor(surface_limit(x, z)-1))
                    ceiling = min(math.ceil(floor)+height, roof_surface-12)
                    if ceiling < math.ceil(floor)+3:
                        raise ValueError("駅前部の覆い・頭上不足: "+item["id"])
                    section_at(x, z, floor, ceiling)
                    minimum_roof = min(minimum_roof, surface-ceiling)
                    count += 1
            terminals.append(dict(center_x_z_floor_y=[cx, cz, floor], reserved_dimensions_B=size,
                                  footprint_columns=count))
        records.append(dict(id=item["id"], nodes=nodes, portal_limit_B=limit,
                            minimum_roof_B=minimum_roof, maximum_surface_cut_B=maximum_cut,
                            maximum_surface_fill_B=maximum_fill, terminal_rooms=terminals,
                            maximum_extra_floor_drop_B=round(float(np.max(
                                original-np.floor(floors*2+1e-8)/2)), 4)))
    # 曲がり角の重なる断面を先に合成し、後続の空洞で支持床を消さない。
    ground = survey_lookup(tiles)
    for (x, z), levels in sections.items():
        for floor, ceiling in sorted(levels.items()):
            support = math.ceil(floor)
            surface, flags, cover = ground(x, z)
            for y in range(surface+1, support):
                put(x, y, z, "ashen_frontier:concrete_floor")
            put(x, support, z, "ashen_frontier:concrete_slab" if floor % 1 else "ashen_frontier:concrete_floor")
            for y in range(support+1, ceiling+1):
                put(x, y, z, "minecraft:air")
    return records

def protected_cave(underground, source):
    cave = source["cave"]
    x0, z0, x1, z1 = cave["sample_bounds"]
    palette = underground["d4"]["palette"]
    protected = set()
    for column in underground["d4"]["columns"]:
        x, z = column["x"], column["z"]
        if not x0 <= x < x1 or not z0 <= z < z1:
            continue
        runs = column["runs"]
        for low, high, at in zip(runs[::3], runs[1::3], runs[2::3]):
            if palette[at][0] != "minecraft:air":
                continue
            roof = 0 if math.dist((x, z), cave["entrance"]) < cave["portal_transition_B"] else 12
            protected.update((x, y, z) for y in range(low-1, high+roof+1))
    return protected


def column_map(underground):
    return {(p["x"], p["z"]): p["runs"] for p in underground["d5"]["columns"]}


def state_at(columns, palette, x, y, z):
    values = columns.get((x, z), [])
    for low, high, at in zip(values[::3], values[1::3], values[2::3]):
        if low <= y <= high:
            return palette[at]
    return None


def verify_protection(underground):
    data = underground["d5"]
    columns = column_map(underground)
    from generate_geology import block_id
    for deposit in underground["deposits"]:
        expected = block_id(deposit["block"])
        for column in deposit["ore_columns"]:
            for y in column["ys"]:
                state = state_at(columns, data["palette"], column["x"], y, column["z"])
                if state is not None and state != expected:
                    raise ValueError("D5が残鉱Nを変更しています: "+deposit["id"])
    for handoff in underground["d4"]["handoffs"]:
        for x, y, z in handoff["faces"]:
            for height in (y+1, y+2):
                state = state_at(columns, data["palette"], x, height, z)
                if state is not None and state != "minecraft:air":
                    raise ValueError("D5が初期露頭を覆っています: "+handoff["id"])


def regional_raster(background, land, source):
    zz, xx = np.indices(land.shape)
    x, z = xx*16-16384, zz*16-16384
    boundaries = source["region_boundaries"]
    def north_south(index):
        points = sorted(boundaries[index][2])
        return np.interp(x, [p[0] for p in points], [p[1] for p in points])
    def west_east(index):
        points = sorted(boundaries[index][2], key=lambda p: p[1])
        return np.interp(z, [p[1] for p in points], [p[0] for p in points])
    west = x < west_east(0)
    south = np.where(west, north_south(2), north_south(3))
    values = np.where(z < north_south(6), 7,
             np.where(z < north_south(1), 3,
             np.where(z < south, np.where(west, 1, 2),
                      np.where(x < west_east(4), 4, np.where(x < west_east(5), 5, 6)))))
    result = background.copy()
    result[land] = values[land]
    if not np.isin(result[land], range(1, 8)).all():
        raise ValueError("北西本土に地域の未割当てがあります")
    verify_region_boundaries(result, land, source)
    for facility in source["facilities"]:
        ix, iz = (int(v+16384)//16 for v in facility["xz"])
        if result[iz, ix] != facility["region"]:
            raise ValueError("施設と地域が一致しません: "+facility["id"])
    return result


def verify_region_boundaries(raster, land, source):
    """7本の制御線と、端点から海岸へ閉じる延長部分を実ラスターから照合する。"""
    edges = {}
    for axis in (0, 1):
        a = raster[:-1] if axis == 0 else raster[:, :-1]
        b = raster[1:] if axis == 0 else raster[:, 1:]
        active = (a != b) & (land[:-1] & land[1:] if axis == 0 else land[:, :-1] & land[:, 1:])
        for iz, ix in zip(*np.where(active)):
            pair = tuple(sorted((int(a[iz, ix]), int(b[iz, ix]))))
            edges.setdefault(pair, []).append((ix*16-16384+(8 if axis else 0),
                                               iz*16-16384+(0 if axis else 8)))
    records, extensions = [], []
    for a, b, control in source["region_boundaries"]:
        points = np.asarray(edges.get(tuple(sorted((a, b))), []), float).reshape(-1, 2)
        line = np.asarray(control, float)
        axis = int(np.argmax(np.ptp(line, axis=0)))
        within = (points[:, axis] >= line[:, axis].min()) & (points[:, axis] <= line[:, axis].max())
        if not within.any():
            raise ValueError(f"地域{a}/{b}の制御範囲に実境界がありません")
        # 閉域化は生成と同じ端点値の延長。有限制御線の外も除外せず検査する。
        line = line[np.argsort(line[:, axis])]
        first, last = line[0].copy(), line[-1].copy()
        first[axis], last[axis] = -16384, 16384
        extended = np.vstack((first, line, last))
        extensions.append(extended)
        distance = np.full(len(points), np.inf)
        for start, end in zip(extended, extended[1:]):
            v = end-start
            t = np.clip(((points-start)*v).sum(axis=1)/float(v@v), 0, 1)
            distance = np.minimum(distance, np.linalg.norm(points-start-t[:, None]*v, axis=1))
        maximum = float(distance.max())
        if maximum > 256:
            raise ValueError(f"地域{a}/{b}の境界が±256Bの回廊外です: {maximum}")
        records.append(dict(regions=[a, b], checked_edges=len(points),
                            maximum_offset_B=maximum, closure_edges_outside_controls=int((~within).sum())))
    pairs = {tuple(sorted((a, b))) for a, b, _ in source["region_boundaries"]}
    # 三地域の接合で生じる閉域境界も、いずれかの承認線の延長上に限る。
    for pair, values in edges.items():
        if pair in pairs:
            continue
        points = np.asarray(values, float)
        distance = np.full(len(points), np.inf)
        for line in extensions:
            for start, end in zip(line, line[1:]):
                v = end-start
                t = np.clip(((points-start)*v).sum(axis=1)/float(v@v), 0, 1)
                distance = np.minimum(distance, np.linalg.norm(points-start-t[:, None]*v, axis=1))
        if distance.max() > 256:
            raise ValueError(f"地域{pair}の閉域境界が承認回廊外です: {distance.max()}")
    return records


def survey_lookup(tiles):
    buckets = {}
    for tile in tiles.values():
        bounds = tile[0]
        for x in range(bounds[0]//64, (bounds[2]-1)//64+1):
            for z in range(bounds[1]//64, (bounds[3]-1)//64+1):
                buckets.setdefault((x, z), []).append(tile)
    for candidates in buckets.values():
        candidates.sort(key=lambda t: (t[0][2]-t[0][0])*(t[0][3]-t[0][1]))

    def lookup(x, z):
        for tile in buckets.get((x//64, z//64), []):
            b = tile[0]
            if b[0] <= x < b[2] and b[1] <= z < b[3]:
                return height_at(tile, x, z)
        raise ValueError(f"1B地表の制作標本がありません: {x}, {z}")
    return lookup


def mine_rooms(source, geology, ground, put):
    from generate_geology import field
    from layout_contract import edge_distance
    mines = {p["id"]: p for p in geology["d5_mines"]}
    records = []
    for mine_id, rooms in source["rooms"].items():
        mine = mines[mine_id]
        for index, room in enumerate(rooms):
            if mine_id == "M14" and index >= 5:
                records.append(dict(id=room["id"], open=False, reason="東側は未開放",
                                    plan_polygon_xz=room["plan_polygon_xz"],
                                    center_x_z_floor_y=room["center_x_z_floor_y"],
                                    max_height_B=room["max_height_B"]))
                continue
            polygon = np.array(room["plan_polygon_xz"], float)
            # ポリゴンは施工包絡。縁からの距離で壁と天盤を連続的に狭める。
            from PIL import ImageDraw
            x0, z0 = np.floor(polygon.min(axis=0)).astype(int)-1
            x1, z1 = np.ceil(polygon.max(axis=0)).astype(int)+2
            mask = Image.new("1", (x1-x0, z1-z0))
            ImageDraw.Draw(mask).polygon([tuple(p-[x0, z0]) for p in polygon], fill=1)
            inside = np.array(mask, bool)
            cx, cz, level = room["center_x_z_floor_y"]
            width = max(mine["full_width_B"])
            height = room["max_height_B"]
            filled = mine_id in ("M01", "M03") and index in (1, 4)
            vertices = polygon-np.array([cx, cz])
            _, vectors = np.linalg.eigh(vertices.T@vertices)
            along = vectors[:, -1]
            if along[np.argmax(abs(along))] < 0:
                along = -along
            across = np.array([-along[1], along[0]])
            projected = vertices@along
            transverse = vertices@across
            zz, xx = np.indices(inside.shape)
            sx, sz = xx+x0-cx, zz+z0-cz
            station = sx*along[0]+sz*along[1]
            side = sx*across[0]+sz*across[1]
            ribs = np.zeros(inside.shape, bool)
            for rib, fraction in enumerate((.18+index*.013, .56-index*.007, .82+index*.004)):
                center = float(projected.min()+fraction*np.ptp(projected))
                bend = np.vectorize(field, otypes=[float])((xx+x0)/11, 0, (zz+z0)/17, 5101+index*7+rib)
                line = station-center-side*(.23, -.41, .65)[rib]-bend*(1.4+rib*.3)
                end = float(transverse.max()-(5+rib) if rib != 1 else transverse.min()+3)
                root = side < end+bend if rib != 1 else side > end+bend
                ribs |= (abs(line) < 1.4+rib*.35+bend*.2) & root
            ribs &= inside
            thick = np.zeros_like(ribs)
            for dx in (-1, 0, 1):
                for dz in (-1, 0, 1):
                    thick |= np.roll(ribs, (dz, dx), (0, 1))
            ribs = thick & inside
            cells = 0
            for iz, ix in zip(*np.where(inside)):
                x, z = int(x0+ix), int(z0+iz)
                if ribs[iz, ix]:
                    continue
                edge = edge_distance(room["plan_polygon_xz"], x+.5, z+.5)
                h, flags, cover = ground(x, z)
                floor = math.floor(level + .035*(x-cx) - .025*(z-cz) +
                                   float(field(x/19, 0, z/23, 813+index))*.8)
                rim = max(3, width*.17+float(field(x/17, 0, z/13, 731+index))*1.4)
                ceiling = min(floor+math.floor(height*min(1, edge/rim)), h-12)
                if flags & 3:
                    ceiling = min(ceiling, h-12)
                if filled:
                    # 充填主体の室に、中心から外れた短い通行帯だけを残す。
                    center = float(field(station[iz, ix]/13, 0, station[iz, ix]/19, 821+index))*4.2
                    if abs(side[iz, ix]-center) > 3.5:
                        continue
                    ceiling = min(ceiling, floor+4)
                if ceiling-floor < 3:
                    continue
                for y in range(floor+1, ceiling+1):
                    put(x, y, z, "minecraft:air", room=True)
                    cells += 1
            records.append(dict(id=room["id"], open=True, filled=filled, candidate_cells=cells))
    return records


def oil_seals(underground):
    protected = set()
    for deposit in underground["deposits"]:
        if not deposit["block"].endswith("crude_oil"):
            continue
        for column in deposit["ore_columns"]:
            for y in column["ys"]:
                for dx in range(-12, 13):
                    for dz in range(-12, 13):
                        if dx*dx+dz*dz > 144:
                            continue
                        dy = math.floor(math.sqrt(144-dx*dx-dz*dz))
                        protected.update((column["x"]+dx, yy, column["z"]+dz)
                                         for yy in range(y-dy, y+dy+1))
    return protected


def walkway_columns(points):
    """歩行線の2B踏面と、対角移動で両端の踏面から欠ける掃引列を返す。"""
    previous, distance = None, 0.
    for x, z, floor in points:
        footprint = {(int(x)+dx, int(z)+dz) for dx, dz in ((0, 0), (1, 0), (0, 1), (1, 1))}
        if previous is not None:
            px, pz, old = previous
            distance += math.hypot(x-px, z-pz)
            if x != px and z != pz:
                before = {(int(px)+dx, int(pz)+dz) for dx, dz in ((0, 0), (1, 0), (0, 1), (1, 1))}
                for cx in range(int(min(x, px)), int(max(x, px))+2):
                    for cz in range(int(min(z, pz)), int(max(z, pz))+2):
                        if (cx, cz) not in footprint and (cx, cz) not in before:
                            yield cx, cz, min(old, floor), distance
        for cx, cz in sorted(footprint):
            yield cx, cz, floor, distance
        previous = x, z, floor


def walkway_sections(points):
    """[X,Z,支持床Y]の半ブロック線を、重複しない2B踏面へ合成する。"""
    sections = {}
    for x, z, floor, _ in walkway_columns(points):
        key = (x, z)
        sections[key] = min(floor, sections.get(key, 576))
    return sections


def rock_passages(item):
    """既存の施工線単位で局所岩盤通路と両開口の上限を検査する。"""
    if not item.get("rock_passages"):
        return []
    result, total, previous = [], 0., -1
    points = item["points"]
    distances = [0.]
    for a, b in zip(points, points[1:]):
        distances.append(distances[-1]+math.dist(a[:2], b[:2]))
    for span in item.get("rock_passages", []):
        start, end = span["first_point"], span["last_point"]
        entry, exit_ = span["entry_transition_B"], span["exit_transition_B"]
        if (item["kind"] != "surface" or not 0 <= start < end < len(points)
                or start <= previous or not 0 <= entry <= 48 or not 0 <= exit_ <= 48):
            raise ValueError("局所岩盤通路の範囲・開口上限が不正です: "+item["id"])
        length = distances[end]-distances[start]
        total += length
        if entry+exit_ >= length or total > 320+1e-7:
            raise ValueError("施工線の岩盤通路が320Bまたは内部覆い区間の条件を超えます: "+item["id"])
        result.append((distances[start], distances[end], entry, exit_))
        previous = end
    return result


def rock_sections(item):
    return _walkway_layer(item, True)


def _walkway_layer(item, rock):
    passages = rock_passages(item)
    floors = {}
    for x, z, floor, station in walkway_columns(item["points"]):
        inside = any(start <= station <= end for start, end, _, _ in passages)
        if inside == rock:
            floors[x, z] = min(floor, floors.get((x, z), 576))
    normal = walkway_sections(item["points"])
    floors = {key: normal[key] if floor-normal[key] < 3 else floor for key, floor in floors.items()}
    for x, z, floor in item.get("floor_columns", []):
        if (x, z) in floors and floors[x, z] == normal[x, z]:
            floors[x, z] = floor
    if not rock:
        for x, z, floor in item.get("surface_floor_columns", []):
            if (x, z) in floors:
                floors[x, z] = floor
    return floors


def surface_sections(paths):
    result = {}
    for item in paths:
        if item["kind"] == "underground":
            continue
        for key, floor in _walkway_layer(item, False).items():
            result[key] = min(result.get(key, 576), floor)
    return result


def put_walkway(item, ground, ore, put, sections=None):
    points = item["points"]
    passages = rock_passages(item)
    stations = {}
    levels = {}
    # ガイドの段差位相は2B幅の合成で変わる。間隔は最終実踏面で検査する。
    for before, after in zip(points, points[1:]):
        if abs(after[2]-before[2]) > .5:
            raise ValueError("歩行ガイドの段差が0.5Bを超えます: "+item["id"])
    for x, z, floor, station in walkway_columns(points):
        key = (x, z)
        stations[key] = max(stations.get(key, 0.), station)
        levels.setdefault(key, {})[floor] = station
    spans = []
    if item["kind"] == "underground" and sections is None:
        for key, values in levels.items():
            groups = []
            for floor, station in sorted(values.items()):
                if groups and floor-groups[-1][1] < 3:
                    groups[-1][1] = floor
                    groups[-1][2] = max(groups[-1][2], station)
                else:
                    groups.append([floor, floor, station])
            spans.extend((key, low, station) for low, high, station in groups)
    else:
        spans = [(key, floor, stations.get(key, 0.))
                 for key, floor in (walkway_sections(points) if sections is None else sections).items()]
    for (x, z), floor, station in spans:
        surface, flags, cover = ground(x, z)
        if passages and (x, z) in levels:
            station = min(levels[x, z].items(), key=lambda value: (abs(value[0]-floor), -value[1]))[1]
        passage = next((span for span in passages if span[0] <= station <= span[1]), None)
        is_tunnel = item["kind"] == "underground" or passage is not None
        if passage is not None and flags & 3:
            raise ValueError("局所岩盤通路を水域下へ掘れません: "+item["id"])
        if not is_tunnel:
            if flags & 9:
                raise ValueError("歩道が海または氷河へ侵入: "+item["id"])
            if flags & 2:
                if floor < surface+cover+1:
                    raise ValueError("橋の床が水面へ侵入: "+item["id"])
            elif flags & 4 and floor > surface:
                raise ValueError("歩道が雪面を盛り土で埋めます: "+item["id"])
            elif abs(floor-surface) > 6:
                raise ValueError(f"歩道の切盛土が6Bを超えます: {item['id']} {x},{z} 床{floor} 地表{surface}")
        support = math.floor(floor) + (floor % 1 != 0)
        if is_tunnel:
            roof = surface-support-3
            interior = (passage[0]+passage[2] <= station <= passage[1]-passage[3]
                        if passage is not None else station >= item.get("portal_transition_B", 0))
            if (flags & 3 or interior) and roof < 12:
                raise ValueError(f"歩行坑の覆いが12B未満です: {item['id']} {x},{z} 床{floor} 覆い{roof}")
            if support+3 >= surface and surface-floor > 6:
                raise ValueError("開口の切土が6Bを超えます: "+item["id"])
            if passage is not None and floor > surface:
                if flags & 15 or floor-surface > 6:
                    raise ValueError("局所岩盤通路の開口支持・盛高が不正です: "+item["id"])
                for y in range(surface+1, support):
                    put(x, y, z, "ashen_frontier:concrete_floor")
        block = "ashen_frontier:concrete_slab" if floor % 1 else "ashen_frontier:concrete_floor"
        if not is_tunnel and flags & 2 and not floor % 1 and support-1 <= surface+cover:
            block = "ashen_frontier:corroded_steel_floor"
        if (x, support, z) in ore and floor % 1:
            raise ValueError("残鉱の全ブロックを半ブロック床に置換できません: "+item["id"])
        if (x, support, z) not in ore:
            put(x, support, z, block)
        if not is_tunnel and flags & 2 and support-1 > surface+cover:
            put(x, support-1, z, "ashen_frontier:corroded_steel_floor")
        # 段の前後で体が両列にかかる分も含め、移動中の頭上2Bを確保する。
        for y in range(support+1, support+4):
            put(x, y, z, "minecraft:air")
        if is_tunnel and support+3 >= surface and not flags & 3:
            for y in range(support+4, surface+cover+1):
                put(x, y, z, "minecraft:air")
        if not is_tunnel and not flags & 3:
            for y in range(surface+1, support):
                put(x, y, z, "ashen_frontier:concrete_floor")
            for y in range(support+4, surface+cover+1):
                put(x, y, z, "minecraft:air")


def verify_m26_coast(ground, sections):
    """陸側迂回の合成後踏面で、承認した海岸12Bの無掘削を検査する。"""
    for (x, z), floor in sections.items():
        if floor < ground(x, z)[0] and any(
                ground(x+dx, z+dz)[1] & 1 for dz in range(-12, 13) for dx in range(-12, 13)
                if dx*dx+dz*dz <= 144):
            raise ValueError("M26の陸側迂回が海岸12B内を掘削します: "+str((x, z)))


def local_mines(geology, underground, ground, put):
    from generate_geology import field

    records, cuts = [], {}
    handoffs = {item["mine_id"]: item for item in underground["d4"]["handoffs"]}
    columns = {(item["x"], item["z"]): item["runs"] for item in underground["d4"]["columns"]}
    for mine in geology["d5_mines"]:
        if mine["id"] in ("M01", "M03", "M14") or mine["deposit_id"].startswith("oil_"):
            continue
        points = np.array(mine["axis_x_z_floor_y"], float)
        widths = np.array(mine["full_width_B"], float)
        heights = np.array(mine["height_B"], float)
        emitted = set()
        for part, (a, b) in enumerate(zip(points, points[1:])):
            v = b[:2]-a[:2]
            length = float(np.dot(v, v))
            radius = math.ceil(max(widths[part:part+2])/2)+2
            x0, z0 = np.floor(np.minimum(a[:2], b[:2])).astype(int)-radius
            x1, z1 = np.ceil(np.maximum(a[:2], b[:2])).astype(int)+radius
            for z in range(int(z0), int(z1)+1):
                for x in range(int(x0), int(x1)+1):
                    raw = float(np.dot(np.array([x, z])-a[:2], v)/length)
                    if raw < 0 or raw > 1:
                        continue
                    t = raw
                    at = a+(b-a)*t
                    side = ((x-a[0])*v[1]-(z-a[1])*v[0])/math.sqrt(length)
                    width = widths[part]+t*(widths[part+1]-widths[part])
                    irregular = float(field(x/11, 0, z/17, 401+part))*.9
                    taper = 1-abs(side)/(width/2+irregular)
                    if taper <= 0:
                        continue
                    floor = math.floor(at[2]+float(field(x/13, 0, z/19, 911))*.5)
                    height = heights[part]+t*(heights[part+1]-heights[part])
                    surface, flags, cover = ground(x, z)
                    ceiling = min(floor+math.floor(height*min(1, taper*2.7)), surface-12)
                    for y in range(floor+1, ceiling+1):
                        put(x, y, z, "minecraft:air", room=True)
                        emitted.add((x, y, z))
        exposed = []
        for x, y, z in handoffs[mine["id"]]["faces"]:
            open_head = True
            for height in (y+1, y+2):
                original = state_at(columns, underground["d4"]["palette"], x, height, z)
                if original is not None:
                    open_head &= original[0] == "minecraft:air"
                else:
                    surface, flags, cover = ground(x, z)
                    open_head &= height > surface+cover
            if open_head:
                exposed.append([x, y, z])
        if not emitted and not exposed:
            raise ValueError("局所跡に空間も既存の浅掘り面もありません: "+mine["id"])
        records.append(dict(id=mine["id"], candidate_cells=len(emitted), retained_surface_faces=exposed))
        cuts[mine["id"]] = emitted
    return records, cuts


def mine_fixtures(source, underground, axes, cells, ground, put):
    from generate import ROOT
    from layout_contract import inside

    catalog = json.loads((ROOT/"core/src/main/resources/catalog/relics.json").read_text(encoding="utf-8"))
    allowed = {"ashen_frontier:"+item["id"] for item in catalog["entries"] if item["kind"] == "equipment"}
    rooms = {item["id"]: item for group in source["rooms"].values() for item in group}
    blocked = set()
    for path in [*[item["points"] for item in source["walkways"]], *[item["nodes"] for item in axes]]:
        for x, z, floor in path:
            blocked.update((int(x)+dx, int(z)+dz) for dx in range(-1, 3) for dz in range(-1, 3))
    original = {(item["x"], item["z"]): item["runs"] for item in underground["d4"]["columns"]}
    ore = protected_ore(underground)
    result = []
    for fixture in source["mine_fixtures"]:
        if fixture["block"] not in allowed:
            raise ValueError("D5の未登録設備: "+fixture["block"])
        room = rooms[fixture["room_id"]]
        cx, cz, level = room["center_x_z_floor_y"]
        polygon = room["plan_polygon_xz"]
        candidates = []
        for (x, y, z), state in cells.items():
            if state != "minecraft:air" or (x, z) in blocked or abs(y-level) > 8:
                continue
            if not inside(polygon, x+.5, z+.5):
                continue
            below = cells.get((x, y-1, z))
            if below == "minecraft:air" or below is not None and below.endswith("_slab"):
                continue
            if below is None:
                old = state_at(original, underground["d4"]["palette"], x, y-1, z)
                if (old is not None and old[0] == "minecraft:air") or y-1 > ground(x, z)[0]:
                    continue
            if any((x+dx, y+dy, z+dz) in ore
                   for dx in range(-2, 3) for dy in range(-2, 3) for dz in range(-2, 3)):
                continue
            if any(math.hypot(x-item["x"], z-item["z"]) < 6 for item in result):
                continue
            wall = sum(cells.get((x+dx, y, z+dz)) != "minecraft:air" for dx, dz in NEIGHBORS)
            if not wall:
                continue
            candidates.append((math.hypot(x-cx, z-cz), (x*73856093 ^ z*19349663) & 0xffffffff, x, y, z))
        if not candidates:
            raise ValueError("通行と残鉱を守れる設備接面がありません: "+fixture["room_id"])
        _, _, x, y, z = min(candidates)
        put(x, y, z, fixture["block"])
        result.append(dict(fixture, x=x, y=y, z=z))
    return result


def surface_fixtures(source, ground, put):
    pavement = surface_sections(source["walkways"])
    fixtures, wells = [], []
    footprint = ((-1, 0), (0, 0), (1, 0), (0, 1), (1, 1), (2, 1))
    occupied = ((0, 0), (1, 0), (2, 1))
    for well in source["well_exteriors"]:
        x, z = well["body_xz"]
        if any((x+dx, z+dz) in pavement for dx, dz in occupied):
            raise ValueError("廃井外装が必須踏面を塞ぎます: "+well["mine_id"])
        levels = [ground(x+dx, z+dz) for dx, dz in footprint]
        if any(flags & 15 or cover for height, flags, cover in levels):
            raise ValueError("廃井外装が水域・雪氷へ侵入します: "+well["mine_id"])
        base = max(height for height, flags, cover in levels)
        if base-min(height for height, flags, cover in levels) > 6:
            raise ValueError("廃井の基礎が6Bを超えます: "+well["mine_id"])
        for (dx, dz), (height, flags, cover) in zip(footprint, levels):
            if (x+dx, z+dz) in pavement:
                continue
            for y in range(height, base+1):
                put(x+dx, y, z+dz, "ashen_frontier:corroded_steel_floor")
        for dx in (0, 1):
            put(x+dx, base+1, z, "ashen_frontier:corroded_steel_pipe_casing")
            put(x+dx, base+2, z, "ashen_frontier:corroded_steel_floor")
        marker = dict(mine_id=well["mine_id"], block="ashen_frontier:damaged_warning_sign", x=x+2, y=base+1, z=z+1)
        put(marker["x"], marker["y"], marker["z"], marker["block"])
        fixtures.append(marker)
        wells.append(dict(mine_id=well["mine_id"], body_xz=[x, z], base_y=base,
                          sealed=True, occupied_xz=[[x+dx, z+dz] for dx, dz in occupied]))
    cx, cz = source["rail_exterior"]["near_xz"]
    candidates = []
    for dx in range(-6, 7):
        for dz in range(-6, 7):
            x, z = cx+dx, cz+dz
            if any((x+ax, z+az) in pavement for ax in range(-1, 3) for az in range(-1, 2)):
                continue
            first, second = ground(x, z), ground(x+1, z)
            if any(flags & 15 or cover for height, flags, cover in (first, second)) or abs(first[0]-second[0]) > 1:
                continue
            candidates.append((dx*dx+dz*dz, (x*73856093 ^ z*19349663) & 0xffffffff, x, z, max(first[0], second[0])))
    if not candidates:
        raise ValueError("旧鉄道制御外装の接面がありません")
    _, _, x, z, base = min(candidates)
    for dx in (0, 1):
        for y in range(ground(x+dx, z)[0], base+1):
            put(x+dx, y, z, "ashen_frontier:corroded_steel_floor")
    marker = dict(feature="railbed", block="ashen_frontier:damaged_rail_controller", x=x, y=base+1, z=z)
    put(x, base+1, z, marker["block"])
    fixtures.append(marker)
    return fixtures, wells


@lru_cache(maxsize=16384)
def _inside_corridors(x, z, limits, size=2):
    if not limits:
        return True
    for ax, az, bx, bz, half in limits:
        vx, vz = bx-ax, bz-az
        length = vx*vx+vz*vz
        inside = True
        for dx, dz in ((0, 0), (size, 0), (0, size), (size, size)):
            t = 0. if length == 0 else max(0., min(1., ((x+dx-ax)*vx+(z+dz-az)*vz)/length))
            if (x+dx-ax-t*vx)**2+(z+dz-az-t*vz)**2 > half*half+1e-7:
                inside = False
                break
        if inside:
            return True
    return False

def verify_corridors(source):
    """対角移動の余剰列も含め、指定回廊外へ出る1B列があればValueErrorにする。"""
    for item in source["walkways"]:
        limits = tuple(tuple(value) for value in item.get("corridors", ()))
        if not limits:
            continue
        for x, z in walkway_sections(item["points"]):
            if not _inside_corridors(x, z, limits, 1):
                raise ValueError(f"施工した1B列が承認回廊を超えます: {item['id']} {x},{z}")


def _walking_collision(underground, cells, ground):
    original = {(item["x"], item["z"]): item["runs"] for item in underground["d4"]["columns"]}

    def state(x, y, z):
        value = cells.get((x, y, z))
        if value is not None:
            return value
        value = state_at(original, underground["d4"]["palette"], x, y, z)
        if value is not None:
            return value[0]
        height, flags, cover = ground(x, z)
        if y <= height:
            return "minecraft:stone"
        if y <= height+cover:
            return "minecraft:water" if flags & 3 else "minecraft:powder_snow"
        return "minecraft:air"

    def top(block, y):
        return y+(.5 if block.endswith("_slab") else 1)

    @lru_cache(maxsize=8192)
    def standing_at(x, z, expected):
        footprint = [(x+dx, z+dz) for dx, dz in ((0, 0), (1, 0), (0, 1), (1, 1))]
        supports = []
        for cx, cz in footprint:
            found = []
            for y in range(math.floor(expected)-2, math.ceil(expected)+1):
                block = state(cx, y, cz)
                height = top(block, y)
                if block not in ("minecraft:air", "minecraft:water", "minecraft:powder_snow") and not block.endswith("crude_oil") and expected-.5-1e-7 <= height <= expected+.5+1e-7:
                    found.append(height)
            if not found:
                return None
            supports.append(max(found))
        standing = max(supports)
        if standing-min(supports) > .5+1e-7:
            return None
        for cx, cz in footprint:
            for y in range(math.floor(standing), math.ceil(standing+2)):
                block = state(cx, y, cz)
                if block != "minecraft:air" and min(standing+2, top(block, y)) > max(standing, y)+1e-7:
                    return None
        return standing, min(supports)

    @lru_cache(maxsize=8192)
    def edge_clear(ax, az, ah, bx, bz, bh):
        old, new = standing_at(ax, az, ah), standing_at(bx, bz, bh)
        height = max(ah, bh)
        if old is None or new is None or min(old[1], new[1]) < height-.5-1e-7:
            return False
        for x in range(min(ax, bx), max(ax, bx)+2):
            for z in range(min(az, bz), max(az, bz)+2):
                supported = False
                for y in range(math.floor(height)-2, math.ceil(height)+1):
                    block = state(x, y, z)
                    if block not in ("minecraft:air", "minecraft:water", "minecraft:powder_snow") and not block.endswith("crude_oil") and height-.5-1e-7 <= top(block, y) <= height+1e-7:
                        supported = True
                if not supported:
                    return False
                for y in range(math.floor(height), math.ceil(height+2)):
                    block = state(x, y, z)
                    if block != "minecraft:air" and min(height+2, top(block, y)) > max(height, y)+1e-7:
                        return False
        return True

    return state, standing_at, edge_clear, _inside_corridors


def _surface_top(state, ground, x, z):
    height = ground(x, z)[0]
    while height > -128 and state(x, height, z) in ("minecraft:air", "minecraft:water", "minecraft:powder_snow"):
        height -= 1
    return height+(.5 if state(x, height, z).endswith("_slab") else 1)


def _simple_path(points):
    result, positions = [], {}
    for point in points:
        key = tuple(point)
        if key in positions:
            index = positions[key]
            for removed in result[index+1:]:
                del positions[tuple(removed)]
            del result[index+1:]
        else:
            positions[key] = len(result)
            result.append(point)
    return result


def verify_walkways(source, underground, axes, cells, ground, pavement, graph=None):
    state, standing_at, edge_clear, inside_corridors = _walking_collision(underground, cells, ground)
    surface_top = lru_cache(maxsize=16384)(partial(_surface_top, state, ground))

    def step(parent, x, z, height):
        if not inside_corridors(x, z, corridors):
            return None
        if (x, z, height) == tuple(parent[:3]):
            return parent
        movement = math.hypot(x-parent[0], z-parent[1])
        delta = abs(height-parent[2])
        if delta > .5+1e-7 or delta > 1e-7 and parent[3]+movement < 4-1e-7:
            return None
        if not edge_clear(parent[0], parent[1], parent[2], x, z, height):
            return None
        probe, different = parent, False
        for _ in range(16):
            if probe is None:
                break
            equal = (x, z, height) == tuple(probe[:3])
            if equal and different:
                return None
            different |= not equal
            probe = probe[5]
        rest = 0. if delta > 1e-7 else min(4., parent[3]+movement)
        if graph is not None:
            a = (parent[0], parent[1], parent[2]-1)
            b = (x, z, height-1)
            graph["nodes"].update((a, b))
            graph["edges"].add(tuple(sorted((a, b))))
        return [x, z, height, rest, parent[4]+movement, parent]

    records = []
    paths = [*source["walkways"], *[dict(id=item["id"], points=item["nodes"], axis=True,
                                        portal_transition_B=item["portal_limit_B"]) for item in axes]]
    for item in paths:
        corridors = tuple(tuple(value) for value in item.get("corridors", []))
        rock = rock_sections(item)
        local_pavement = {**pavement, **rock}
        portal_points = {index for span in item.get("rock_passages", [])
                         for index in (span["first_point"], span["last_point"])}
        # 状態は[踏面X,Z,実際の足元Y,前段からの距離,経路長,前状態]。
        frontier = []
        inspection = {}
        footprint = (item["connection_footprint"] if "connection_footprint" in item else
                     None if item.get("axis") else set(walkway_sections(item["points"]))
                     if item.get("kind") == "underground" else local_pavement)
        for index, (x, z, floor) in enumerate(item["points"]):
            if index and math.dist(item["points"][index-1][:2], (x, z)) > 1.5:
                raise ValueError("最終1B歩行線の標本間隔が広すぎます: "+item["id"])
            offsets = ((dx, dz) for dx in (-1, 0) for dz in (-1, 0)) if item.get("axis") else (
                (dx, dz) for dx in (-1, 0, 1) for dz in (-1, 0, 1))
            fixed = (index in portal_points or item.get("fixed_start") and index == 0
                     or item.get("fixed_end") and index == len(item["points"])-1)
            if fixed:
                offsets = ((0, 0),)
            options = []
            for dx, dz in offsets:
                cx, cz = int(x)+dx, int(z)+dz
                if not inside_corridors(cx, cz, corridors):
                    continue
                if footprint is not None and any((cx+ax, cz+az) not in footprint
                                                 for ax, az in ((0, 0), (1, 0), (0, 1), (1, 1))):
                    continue
                expected = floor+1
                if item.get("kind") != "underground" and not item.get("axis"):
                    inside_rock = any(span["first_point"] <= index <= span["last_point"]
                                      for span in item.get("rock_passages", []))
                    primary, secondary = (rock, pavement) if inside_rock else (pavement, rock)
                    expected = max(primary.get((cx+ax, cz+az), secondary.get((cx+ax, cz+az)))
                                   for ax, az in ((0, 0), (1, 0), (0, 1), (1, 1)))+1
                facts = standing_at(cx, cz, expected)
                if fixed and facts is not None and abs(facts[0]-(floor+1)) > 1e-7:
                    continue
                if facts is not None and (not fixed or abs(facts[0]-expected) < 1e-7):
                    options.append((cx, cz, facts[0]))
                    inspection[cx, cz, facts[0]-1] = None
                    if graph is not None:
                        graph["nodes"].add((cx, cz, facts[0]-1))
            if not options:
                raise ValueError(f"最終の2B踏面/頭上2Bがありません: {item['id']} {x},{z} 床{floor}")
            following = {}
            for cx, cz, height in options:
                parents = frontier if index else [None]
                for parent in parents:
                    if parent is None:
                        alternatives = [[cx, cz, height, 4., 0., None]]
                    else:
                        dx, dz = cx-parent[0], cz-parent[1]
                        if abs(dx)+abs(dz) > 4:
                            continue
                        orders = sorted(set(permutations([0]*abs(dx)+[1]*abs(dz))))
                        alternatives = []
                        if abs(dx) == 1 and abs(dz) == 1 and (footprint is None or all(
                                (px, pz) in footprint for px in range(min(cx, parent[0]), max(cx, parent[0])+2)
                                for pz in range(min(cz, parent[1]), max(cz, parent[1])+2))):
                            direct = step(parent, cx, cz, height)
                            if direct is not None:
                                alternatives.append(direct)
                        for order in orders:
                            current = parent
                            for axis in order:
                                px = current[0]+((1 if dx > 0 else -1) if axis == 0 else 0)
                                pz = current[1]+((1 if dz > 0 else -1) if axis == 1 else 0)
                                if footprint is not None and any((px+ax, pz+az) not in footprint
                                                                 for ax, az in ((0, 0), (1, 0), (0, 1), (1, 1))):
                                    current = None
                                    break
                                facts = standing_at(px, pz, max(parent[2], height))
                                if facts is None:
                                    current = None
                                    break
                                current = step(current, px, pz, facts[0])
                                if current is None:
                                    break
                            if current is not None and current[2] == height:
                                alternatives.append(current)
                    for value in alternatives:
                        key = cx, cz, height, round(value[3], 6)
                        previous = following.get(key)
                        if previous is None or value[4] < previous[4]:
                            following[key] = value
            if not following:
                raise ValueError(f"最終床の連続通行/0.5B段差間隔4Bを満たす線がありません: {item['id']} {x},{z} "
                                 f"踏面候補{options} 前段{[value[:4] for value in frontier]}")
            frontier = list(following.values())
        selected = min(frontier, key=lambda value: value[4])
        trace = []
        while selected is not None:
            point = [selected[0], selected[1], selected[2]-1]
            if not trace or point != trace[-1]:
                trace.append(point)
            selected = selected[5]
        trace.reverse()
        trace = _simple_path(trace)
        since = 4.
        for before, after in zip(trace, trace[1:]):
            movement = math.dist(before[:2], after[:2])
            if before[2] != after[2]:
                if since+movement < 4-1e-7:
                    raise ValueError("往復を除くと実踏面の段差間隔4Bを満たしません: "+item["id"])
                since = 0.
            else:
                since = min(4., since+movement)
        length = sum(math.dist(a[:2], b[:2]) for a, b in zip(trace, trace[1:]))
        changes = sum(a[2] != b[2] for a, b in zip(trace, trace[1:]))
        last_shallow, minimum_roof, distance = 0., 10000, 0.
        if item.get("axis") or item.get("kind") == "underground":
            for at, (x, z, floor) in enumerate(trace):
                if at:
                    distance += math.dist(trace[at-1][:2], (x, z))
                for dx, dz in ((0, 0), (1, 0), (0, 1), (1, 1)):
                    cx, cz = x+dx, z+dz
                    surface, flags, cover = ground(cx, cz)
                    ceiling = math.ceil(floor+1)
                    while ceiling <= surface+cover+1 and state(cx, ceiling, cz) == "minecraft:air":
                        ceiling += 1
                    roof = surface_top(cx, cz)-ceiling
                    if roof < 12:
                        last_shallow = max(last_shallow, distance)
                    if distance >= item.get("portal_transition_B", 0):
                        minimum_roof = min(minimum_roof, roof)
            if last_shallow > item.get("portal_transition_B", 0)+1e-7 or minimum_roof < 12:
                raise ValueError(f"実歩行線の開口/覆い条件を満たしません: {item['id']} 遷移末尾{last_shallow} 覆い{minimum_roof}")
        verify_rock_cover(item, state, ground, surface_top)
        passage_metrics = []
        for start, end, entry, exit_ in rock_passages(item):
            stations = [0.]
            for a, b in zip(item["points"], item["points"][1:]):
                stations.append(stations[-1]+math.dist(a[:2], b[:2]))
            first = min(range(len(stations)), key=lambda i: abs(stations[i]-start))
            last = min(range(len(stations)), key=lambda i: abs(stations[i]-end))
            a = next((i for i, point in enumerate(trace) if point == item["points"][first]), -1)
            b = next((i for i in range(max(0, a), len(trace)) if trace[i] == item["points"][last]), -1)
            if a < 0 or b <= a:
                raise ValueError("局所岩盤通路の両開口が実踏面と一致しません: "+item["id"])
            at_distance = [0.]
            for left, right in zip(trace[a:b+1], trace[a+1:b+1]):
                at_distance.append(at_distance[-1]+math.dist(left[:2], right[:2]))
            length = at_distance[-1]
            if length <= entry+exit_:
                raise ValueError("局所岩盤通路に覆いを持つ内部区間がありません: "+item["id"])
            roof_min, entry_used, exit_used = 10000, 0., 0.
            for at, (x, z, floor) in enumerate(trace[a:b+1]):
                for dx, dz in ((0, 0), (1, 0), (0, 1), (1, 1)):
                    cx, cz = x+dx, z+dz
                    surface, flags, cover = ground(cx, cz)
                    if flags & 3:
                        raise ValueError("局所岩盤通路の実踏面が水域に入ります: "+item["id"])
                    ceiling = math.ceil(floor+1)
                    while ceiling <= surface+cover+1 and state(cx, ceiling, cz) == "minecraft:air":
                        ceiling += 1
                    roof = surface_top(cx, cz)-ceiling
                    if roof < 12:
                        if at_distance[at] < entry:
                            entry_used = max(entry_used, at_distance[at])
                        elif at_distance[at] > length-exit_:
                            exit_used = max(exit_used, length-at_distance[at])
                    if entry <= at_distance[at] <= length-exit_:
                        roof_min = min(roof_min, roof)
                        if roof < 12:
                            raise ValueError("局所岩盤通路の実覆いが12B未満です: "+item["id"])
                    elif ceiling >= surface and abs(surface-floor) > 6:
                        raise ValueError(f"局所岩盤通路の実開口切盛土が6Bを超えます: {item['id']} {cx},{cz} 床{floor} 地表{surface}")
            if roof_min == 10000:
                raise ValueError("局所岩盤通路の内部覆いを実列で測定できません: "+item["id"])
            passage_metrics.append(dict(first_point=a, last_point=b, length_B=length, entry_transition_B=entry,
                                        exit_transition_B=exit_, entry_transition_used_B=entry_used,
                                        exit_transition_used_B=exit_used, minimum_roof_B=roof_min))
        if sum(row["length_B"] for row in passage_metrics) > 320+1e-7:
            raise ValueError("局所岩盤通路の実歩行長合計が320Bを超えます: "+item["id"])
        records.append(dict(id=item["id"], checked_points=len(item["points"]), half_steps=changes,
                            length_B=sum(math.dist(a[:2], b[:2]) for a, b in zip(trace, trace[1:])), rock_passages=passage_metrics, last_shallow_at_B=last_shallow,
                            minimum_roof_B=None if minimum_roof == 10000 else minimum_roof, points_x_z_y=trace,
                            inspection_points_x_z_y=list(inspection)))
    return records




def excavation_rocks(underground, cells, ground):
    """D5が厚い母岩から切り離した細残岩を返す。2B四方の近傍で厚い壁へ続く階段状の角は除く。"""
    before, _, _, _ = _walking_collision(underground, {}, ground)
    after, _, _, _ = _walking_collision(underground, cells, ground)

    def solid(state):
        return state not in ("minecraft:air", "minecraft:water", "minecraft:powder_snow") and not (
            state.endswith("_water") or state.endswith("seawater") or state.endswith("crude_oil"))

    def thickness(state, x, y, z, dx, dz):
        width = 1
        for sign in (-1, 1):
            for distance in (1, 2):
                if not solid(state(x+dx*distance*sign, y, z+dz*distance*sign)):
                    break
                width += 1
        return width

    def rooted(state, x, y, z):
        pending = [(x, z)]
        seen = {(x, z)}
        for cx, cz in pending:
            if all(solid(state(cx+dx, y, cz+dz)) for dx in (-1, 0, 1) for dz in (-1, 0, 1)):
                return True
            for dx, dz in NEIGHBORS:
                point = cx+dx, cz+dz
                if point not in seen and max(abs(point[0]-x), abs(point[1]-z)) <= 2 and solid(state(point[0], y, point[1])):
                    seen.add(point)
                    pending.append(point)
        return False

    candidates = set()
    for (x, y, z), value in cells.items():
        if value == "minecraft:air":
            for dx, dz in NEIGHBORS:
                key = x+dx, y, z+dz
                if key not in cells:
                    candidates.add(key)
    columns = {}
    for x, y, z in candidates:
        if not solid(before(x, y, z)):
            continue
        thin = any(thickness(after, x, y, z, dx, dz) <= 2 for dx, dz in ((1, 0), (0, 1)))
        if thin and not rooted(after, x, y, z) and rooted(before, x, y, z):
            columns.setdefault((x, z), set()).add(y)
    result = []
    for (x, z), ys in sorted(columns.items()):
        start = previous = None
        for y in [*sorted(ys), 10000]:
            if previous is not None and y != previous+1:
                if previous-start+1 >= 2:
                    result.append([x, z, start, previous])
                start = None
            if start is None:
                start = y
            previous = y
    return result


def verify_excavation_rocks(underground, cells, ground):
    rocks = excavation_rocks(underground, cells, ground)
    if rocks:
        raise ValueError("D5の掘削で細柱・薄板が生じます: "+str(rocks[:12]))
    return rocks


def verify_water(cells, ground):
    """D2/D3が所有する既存水柱をD5が一列も書き換えないことを確かめる。"""
    lookup = lru_cache(maxsize=65536)(ground)
    for x, y, z in cells:
        surface, flags, cover = lookup(x, z)
        if flags & 3 and surface < y <= surface+cover:
            raise ValueError(f"D5が既存の水柱を変更します: {x},{y},{z}")


def verify_sightlines(source, walking, underground, cells, ground, pavement):
    """実踏面の目高から、人工区間内の全方位の直線視線を合成後の1B列で測る。"""
    columns = {}
    for (x, y, z), block in cells.items():
        columns.setdefault((x, z), []).append((y, block))
    original = {(row["x"], row["z"]): row["runs"] for row in underground["d4"]["columns"]}
    surfaces = {row["id"] for row in source["walkways"] if row["kind"] != "underground"}
    rocks = {row["id"]: rock_sections(row) for row in source["walkways"] if row.get("rock_passages")}
    angles = np.deg2rad(np.arange(0, 360, 3))
    directions = np.array([(math.cos(a), slope, math.sin(a)) for a in angles for slope in (-.125, 0, .125)])
    distance = np.arange(.25, 24.51, .25)
    result, failures = [], []

    def material(block):
        return (0 if block == "minecraft:air" else 2 if block.endswith("_slab") else
                3 if block.endswith("_casing") else 1)

    for row in walking:
        points = row.get("inspection_points_x_z_y", row["points_x_z_y"])
        maximum, example = 0., None
        rock = rocks.get(row["id"], {})
        feature = {**pavement, **rock} if row["id"] in surfaces else columns
        for start in range(0, len(points), 64):
            samples = np.array(points[start:start+64], float)
            x0, z0 = np.floor(samples[:, :2].min(axis=0)-26).astype(int)
            x1, z1 = np.ceil(samples[:, :2].max(axis=0)+28).astype(int)
            lo, hi = math.floor(samples[:, 2].min())-4, math.ceil(samples[:, 2].max())+8
            block = np.ones((hi-lo+1, z1-z0, x1-x0), np.uint8)
            mask = np.zeros(block.shape, bool)
            ys = np.arange(lo, hi+1)
            for z in range(z0, z1):
                for x in range(x0, x1):
                    if (x, z) not in feature:
                        continue
                    if row["id"] in surfaces:
                        mask[:, z-z0, x-x0] = True
                    else:
                        for y, value in columns.get((x, z), ()):
                            if lo <= y <= hi:
                                mask[y-lo, z-z0, x-x0] = True
                    level, flags, cover = ground(x, z)
                    if row["id"] in surfaces:
                        lanes = []
                        if (x, z) in pavement:
                            floor = pavement[x, z]
                            lanes.append((ys+1 > floor+1)&(ys < max(math.ceil(floor)+4, level+cover+1)))
                        if (x, z) in rock:
                            floor = rock[x, z]
                            lanes.append((ys+1 > floor+1)&(ys < math.ceil(floor)+4))
                        # 上下の通路は残し、間の岩盤や上空を同じ通路に含めない。
                        mask[:, z-z0, x-x0] &= np.logical_or.reduce(lanes)
                    values = (ys <= level+cover).astype(np.uint8)
                    runs = original.get((x, z), ())
                    for i in range(0, len(runs), 3):
                        a, b = max(lo, runs[i]), min(hi, runs[i+1])
                        if a <= b:
                            values[a-lo:b-lo+1] = material(underground["d4"]["palette"][runs[i+2]][0])
                    for y, value in columns.get((x, z), ()):
                        if lo <= y <= hi:
                            values[y-lo] = material(value)
                    block[:, z-z0, x-x0] = values
            def open_at(xyz):
                ix = np.floor(xyz[:, :, 0]).astype(int)-x0
                iy = np.floor(xyz[:, :, 1]).astype(int)-lo
                iz = np.floor(xyz[:, :, 2]).astype(int)-z0
                inside = (ix >= 0)&(ix < x1-x0)&(iz >= 0)&(iz < z1-z0)&(iy >= 0)&(iy <= hi-lo)
                cx, cy, cz = np.clip(ix, 0, x1-x0-1), np.clip(iy, 0, hi-lo), np.clip(iz, 0, z1-z0-1)
                values = block[cy, cz, cx]
                casing_open = ((xyz[:, :, 0]%1 >= 3/16)&(xyz[:, :, 0]%1 < 13/16)&
                               (xyz[:, :, 1]%1 >= 3/16)&(xyz[:, :, 1]%1 < 13/16))
                return inside & mask[cy, cz, cx] & ((values == 0) |
                            ((values == 2)&(xyz[:, :, 1]%1 >= .5)) | ((values == 3)&casing_open))

            def first_obstruction(origin, direction):
                edges = [np.array([0., distance[-1]])]
                for axis, fractions in enumerate(((0., 3/16, 13/16), (0., 3/16, .5, 13/16), (0.,))):
                    if abs(direction[axis]) < 1e-12:
                        continue
                    end = origin[axis]+direction[axis]*distance[-1]
                    planes = (np.arange(math.floor(min(origin[axis], end))-1,
                                        math.ceil(max(origin[axis], end))+1)[:, None]+fractions).ravel()
                    times = (planes-origin[axis])/direction[axis]
                    edges.append(times[(times > 0)&(times < distance[-1])])
                edges = np.unique(np.concatenate(edges))
                midpoints = (edges[:-1]+edges[1:])/2
                xyz = origin[None, None, :]+direction[None, None, :]*midpoints[None, :, None]
                blocked = np.flatnonzero(~open_at(xyz)[0])
                return float(edges[blocked[0]]) if len(blocked) else float(distance[-1])

            origins = samples[:, [0, 2, 1]]+np.array([1, 2.62, 1])
            clear = np.zeros((len(samples), len(directions), len(distance)), bool)
            active = np.ones(clear.shape[:2], bool)
            # 遮られた視線の先を省くだけで、全方向と四分の一Bの標本位置は変えない。
            for begin in range(0, len(distance), 8):
                ray_rows, ray_dirs = np.nonzero(active)
                if not len(ray_rows):
                    break
                end = min(begin+8, len(distance))
                xyz = (origins[ray_rows, None, :]+directions[ray_dirs, None, :]*
                       distance[None, begin:end, None])
                segment = open_at(xyz)
                clear[ray_rows, ray_dirs, begin:end] = segment
                active[ray_rows, ray_dirs] = segment.all(axis=1)
            # 最初の遮蔽標本までを上限とし、最後の空気標本への切下げを避ける。
            lengths = np.minimum(np.cumprod(clear, axis=2).sum(axis=2)+1, len(distance))*.25
            # 境界付近だけ全ブロック面・ハーフ床・中空外装の面で分割し、遮蔽の入口を測る。
            for sample, direction in zip(*np.nonzero(lengths > 24)):
                lengths[sample, direction] = first_obstruction(origins[sample], directions[direction])
            at = np.unravel_index(np.argmax(lengths), lengths.shape)
            if lengths[at] > maximum:
                maximum = float(lengths[at])
                example = dict(point=samples[at[0]].tolist(), direction=directions[at[1]].tolist())
            if maximum == float(distance[-1]):
                break
        result.append(dict(id=row["id"], maximum_artificial_sight_B=maximum, example=example))
        if maximum > 24:
            failures.append(row["id"]+" "+str(maximum)+"B "+str(example["point"]))
    if failures:
        raise ValueError("人工区間の実視線が24Bを超えます: "+", ".join(failures))
    return result


def closed_m14(source, ground):
    from generate_geology import field
    from layout_contract import inside

    result = {}
    for index, room in enumerate(source["rooms"]["M14"]):
        if index < 5:
            continue
        points = np.array(room["plan_polygon_xz"])
        x0, z0 = np.floor(points.min(axis=0)).astype(int)
        x1, z1 = np.ceil(points.max(axis=0)).astype(int)
        cx, cz, level = room["center_x_z_floor_y"]
        for x in range(x0, x1+1):
            for z in range(z0, z1+1):
                if not inside(room["plan_polygon_xz"], x+.5, z+.5):
                    continue
                floor = math.floor(level+.035*(x-cx)-.025*(z-cz)+float(field(x/19, 0, z/23, 813+index))*.8)
                high = min(math.floor(floor+room["max_height_B"]), ground(x, z)[0])
                if high > floor:
                    result.setdefault((x, z), []).append((floor+1, high, room["id"]))
    return result


def verify_connections(source, underground, cells, ground, pavement, walking, graph=None):
    """個別線の検査後、経路参照の順序と接続部の実踏面・段差間隔を検査する。"""
    paths = {item["id"]: item for item in source["walkways"]}
    actual = {item["id"]: item["points_x_z_y"] for item in walking}
    groups = [("route-"+key, refs) for key, refs in source["route_paths"].items()]
    groups.extend(("access-"+key, refs) for key, refs in source["access_paths"].items())
    groups.extend(("mine-"+key, refs) for key, refs in source.get("mine_paths", {}).items())
    groups.extend((("natural-cave", source["natural_cave_access"]["paths"]),
                   ("deep-access", source["deep_access"]["paths"])))
    metrics = []
    for name, refs in groups:
        if any(ref not in actual for ref in refs):
            raise ValueError("接続元に個別実列検査のない施工線があります: "+name)
        for left, right in zip(refs, refs[1:]):
            before, after = paths[left], paths[right]
            if before["points"][-1] != after["points"][0]:
                raise ValueError("経路参照の接面が同床で一致しません: "+name+" "+left+" / "+right)
        for index, (left, right) in enumerate(zip(refs, refs[1:])):
            before, after = paths[left], paths[right]
            points = before["points"][-17:]+after["points"][1:17]
            earlier = {tuple(point): at for at, point in enumerate(actual[left])}
            shared = [(earlier[tuple(point)], at) for at, point in enumerate(actual[right])
                      if tuple(point) in earlier]
            if shared:
                a, b = min(shared, key=lambda pair: pair[0]-pair[1])
                points = actual[left][max(0, a-16):a+1]+actual[right][b+1:b+17]
            # 覆いは合成後の全線を個別に検査済み。境界前後を続けて歩き、段差の間隔を引き継ぐ。
            distance = sum(math.dist(a[:2], b[:2]) for a, b in zip(points, points[1:]))
            footprint = (pavement if before["kind"] != "underground" and after["kind"] != "underground" else
                         set(walkway_sections(before["points"]))|set(walkway_sections(after["points"])))
            item = dict(id=name+"-join-"+str(index), kind="underground", points=points, connection_footprint=footprint,
                        portal_transition_B=distance+1,
                        corridors=before.get("corridors", [])+after.get("corridors", []))
            metrics.extend(verify_walkways(dict(walkways=[item]), underground, [], cells, ground, pavement, graph))
    return metrics


def verify_reachability(source, walking, graph, underground, cells, ground):
    """検査済み実踏面を結び、F1から全線両端・施設敷地へ再訪なしで歩けることを確かめる。"""
    graph["nodes"].update(point for edge in graph["edges"] for point in edge)
    _, standing, clear, _ = _walking_collision(underground, cells, ground)
    for x, z, floor in sorted(graph["nodes"]):
        a = x, z, floor
        for dx, dz in ((0, 1), (1, -1), (1, 0), (1, 1)):
            for dy in (-.5, 0, .5):
                b = x+dx, z+dz, floor+dy
                if b not in graph["nodes"]:
                    continue
                edge = tuple(sorted((a, b)))
                if edge not in graph["edges"] and clear(x, z, floor+1, b[0], b[1], b[2]+1):
                    graph["edges"].add(edge)
    keys = sorted(graph["nodes"])
    nodes = {point: index for index, point in enumerate(keys)}
    adjacency = [set() for _ in keys]
    for pa, pb in graph["edges"]:
        a, b = nodes[pa], nodes[pb]
        adjacency[a].add(b)
        adjacency[b].add(a)
    adjacency = [sorted(values) for values in adjacency]
    targets = {}
    for row in walking:
        for label, point in (("start", row["points_x_z_y"][0]), ("end", row["points_x_z_y"][-1])):
            targets.setdefault(nodes[tuple(point)], []).append(row["id"]+":"+label)
    for facility in source["facilities"]:
        cx, cz = facility["xz"]
        width, depth = facility["initial_reservation_width_depth_B"]
        candidates = [at for at, (x, z, floor) in enumerate(keys)
                      if cx-width/2 <= x and x+2 <= cx+width/2 and cz-depth/2 <= z and z+2 <= cz+depth/2
                      and abs(floor-facility["datum_y"]) <= 6]
        if not candidates:
            raise ValueError("施設敷地内の地上接面がありません: "+facility["id"])
        for at in candidates:
            targets.setdefault(at, []).append("facility:"+facility["id"])
    spawn = next(row for row in source["facilities"] if row["id"] == "spawn")
    origin = nodes[(*spawn["xz"], spawn["datum_y"])]
    states = [(origin, -1, 4., -1)]
    depths = array("i", [0])
    ancestors = [array("i", [-1]) for _ in range(max(1, len(nodes).bit_length()))]
    occurrences = {origin: [0]}
    queue = deque([0])
    best = {(origin, -1): 4.}
    missing = {name for values in targets.values() for name in values}
    proofs = {}
    while queue and missing:
        si = queue.popleft()
        a, previous, rest, parent = states[si]
        names = [name for name in targets.get(a, ()) if name in missing]
        if names:
            path, at = [], si
            while at >= 0:
                point, _, _, at = states[at]
                path.append(keys[point])
            path.reverse()
            length = sum(math.dist(pa[:2], pb[:2]) for pa, pb in zip(path, path[1:]))
            for name in names:
                proofs[name] = dict(checked_points=len(path), length_B=length)
                missing.remove(name)
        for b in adjacency[a]:
            if b == previous:
                continue
            movement = math.dist(keys[a][:2], keys[b][:2])
            delta = abs(keys[a][2]-keys[b][2])
            if delta > .5+1e-7 or delta and rest+movement < 4-1e-7:
                continue
            available = 0. if delta else min(4., rest+movement)
            if available <= best.get((b, a), -1)+1e-7:
                continue
            repeat = False
            for prior in occurrences.get(b, ()):
                difference = depths[si]-depths[prior]
                if difference < 0:
                    continue
                at, level = si, 0
                while difference:
                    if difference & 1:
                        at = ancestors[level][at]
                    difference >>= 1
                    level += 1
                if at == prior:
                    repeat = True
                    break
            if repeat:
                continue
            best[b, a] = available
            index = len(states)
            states.append((b, a, available, si))
            queue.append(index)
            depths.append(depths[si]+1)
            ancestors[0].append(si)
            for level in range(1, len(ancestors)):
                prior = ancestors[level-1][index]
                ancestors[level].append(ancestors[level-1][prior] if prior >= 0 else -1)
            occurrences.setdefault(b, []).append(index)
    # 同じ辺でも経路履歴が違うため、枝刈り後に既検査の歩行線から単純な証跡を再検証する。
    extra_paths, extra_reachable = {}, set()
    progress = True
    while missing and progress:
        progress = False
        for row in walking:
            trace = row["points_x_z_y"]
            for path in (trace, trace[::-1]):
                if not any(name in missing for point in path for name in targets.get(nodes[tuple(point)], ())):
                    continue
                first = nodes[tuple(path[0])]
                prefixes = []
                if first in extra_paths:
                    prefixes.append(extra_paths[first])
                for si in sorted(occurrences.get(first, ()), key=lambda index: (-states[index][2], depths[index])):
                    prefix, at = [], si
                    while at >= 0:
                        point, _, _, at = states[at]
                        prefix.append(keys[point])
                    prefixes.append(prefix[::-1])
                for prefix in prefixes:
                    proof = _simple_path(prefix+path[1:])
                    rest, length, valid = 4., 0., True
                    stations = [0.]
                    for i, point in enumerate(proof):
                        x, z, floor = point
                        facts = standing(x, z, floor+1)
                        if facts is None or abs(facts[0]-floor-1) > 1e-7:
                            valid = False
                            break
                        if not i:
                            continue
                        a = proof[i-1]
                        movement, delta = math.dist(a[:2], point[:2]), abs(a[2]-floor)
                        if (max(abs(a[0]-x), abs(a[1]-z)) > 1 or delta > .5+1e-7
                                or delta and rest+movement < 4-1e-7
                                or not clear(a[0], a[1], a[2]+1, x, z, floor+1)):
                            valid = False
                            break
                        rest = 0. if delta else min(4., rest+movement)
                        length += movement
                        stations.append(length)
                    if not valid:
                        continue
                    for i, point in enumerate(proof):
                        at = nodes[tuple(point)]
                        names = [name for name in targets.get(at, ()) if name in missing]
                        for name in names:
                            proofs[name] = dict(checked_points=i+1, length_B=stations[i])
                            missing.remove(name)
                        if names:
                            extra_paths[at] = proof[:i+1]
                            progress = True
                    extra_reachable.update(map(tuple, proof))
                    break
    if missing:
        raise ValueError("F1から幅2B・頭上2B・勾配1/8で到達できない接面があります: "+", ".join(sorted(missing)))
    reachable = {keys[point] for point in occurrences}|extra_reachable
    return dict(nodes=len(keys), physical_edges=len(graph["edges"]), proved_targets=proofs), reachable


def verify_recovery(underground, reachable, cells, ground):
    """足場を残した側面接触から、二枚以内の母岩を介して全固体残鉱の連結成分へ届くことを確かめる。"""
    solid = [row for row in underground["deposits"] if not row["block"].endswith("crude_oil")]
    ore = {(column["x"], y, column["z"]) for row in solid
           for column in row["ore_columns"] for y in column["ys"]}
    state, _, _, _ = _walking_collision(underground, cells, ground)
    body = {}
    for x, z, floor in reachable:
        high, low = math.ceil(floor), math.floor(floor)
        if any((x+dx, high, z+dz) in ore or low != high and (x+dx, low, z+dz) in ore
               and not state(x+dx, high, z+dz).endswith("_slab")
               for dx, dz in ((0, 0), (1, 0), (0, 1), (1, 1))):
            continue
        for dx, dz in ((0, 0), (1, 0), (0, 1), (1, 1)):
            body.setdefault((x+dx, z+dz), set()).add((floor, x, z))
    hosts = {row["host"] if ":" in row["host"] else "ashen_frontier:"+row["host"] for row in solid}
    hosts.update(("minecraft:stone", "minecraft:deepslate", "minecraft:granite", "minecraft:diorite", "minecraft:andesite"))
    records = []
    failures = []
    for row in solid:
        pending = {(column["x"], y, column["z"]) for column in row["ore_columns"] for y in column["ys"]}
        contact = set()
        for x, y, z in pending:
            for dx in range(-2, 3):
                for dz in range(-2+abs(dx), 3-abs(dx)):
                    if not any(floor+1 <= y <= floor+3 and not (px <= x < px+2 and pz <= z < pz+2)
                               for floor, px, pz in body.get((x+dx, z+dz), ())):
                        continue
                    if state(x+dx, y, z+dz) != "minecraft:air":
                        continue
                    if abs(dx)+abs(dz) == 2:
                        middle = ([(x+dx//2, z+dz//2)] if dx == 0 or dz == 0
                                  else [(x+dx, z), (x, z+dz)])
                        if not any(state(mx, y, mz) == "minecraft:air" or state(mx, y, mz) in hosts for mx, mz in middle):
                            continue
                    contact.add((x, y, z))
        residual = len(pending)
        components = 0
        while pending:
            queue = deque([pending.pop()])
            count, accessible = 0, False
            while queue:
                x, y, z = queue.popleft()
                count += 1
                accessible |= (x, y, z) in contact
                for point in ((x-1, y, z), (x+1, y, z), (x, y-1, z), (x, y+1, z), (x, y, z-1), (x, y, z+1)):
                    if point in pending:
                        pending.remove(point)
                        queue.append(point)
            if not accessible:
                failures.append(row["id"]+" "+str(count)+"B")
            components += 1
        records.append(dict(id=row["id"], residual_blocks=residual, components=components, side_contacts=len(contact)))
    if failures:
        raise ValueError("F1からの回収路に側面接触しない残鉱があります: "+", ".join(failures))
    return records


def merge_cell(cells, key, state):
    old = cells.get(key)
    floors = ("ashen_frontier:concrete_floor", "ashen_frontier:concrete_slab", "ashen_frontier:corroded_steel_floor")
    if old is not None and old != state and old != "minecraft:air":
        if old in floors and state == "minecraft:air":
            return
        if old in floors and state in floors:
            state = old if state.endswith("_slab") else state if old.endswith("_slab") else max(old, state)
        else:
            raise ValueError("D5の床・空洞が競合します: "+str(key))
    cells[key] = state


def retain_native_spurs(source, underground, axis_cells, cells, ground, local_cuts):
    """室内の残柱・岩脊ではD5の掘削を取り消し、元の母岩を残す。通行帯と鉱床は変更しない。"""
    from layout_contract import inside

    rooms = {room["id"]: room for group in source["rooms"].values() for room in group}
    protected = {(x, z) for x, y, z in axis_cells}
    for path in source["walkways"]:
        if path["kind"] == "underground":
            protected.update(walkway_sections(path["points"]))
    original = {(row["x"], row["z"]): row["runs"] for row in underground["d4"]["columns"]}
    for spur in source.get("retained_spurs", []):
        if spur["room_id"] in local_cuts:
            cut = local_cuts[spur["room_id"]]
            footprint = {(x, z) for x, y, z in cut}
            selected = set(map(tuple, spur["columns_xz"]))
            if not selected <= footprint:
                raise ValueError("残す岩脊が承認した局所跡の外へ出ます: "+spur["room_id"])
            for x, y, z in cut:
                if (x, z) not in selected or (x, z) in protected or cells.get((x, y, z)) != "minecraft:air":
                    continue
                value = state_at(original, underground["d4"]["palette"], x, y, z)
                if value is None or value[0] != "minecraft:air":
                    del cells[x, y, z]
            continue
        room = rooms[spur["room_id"]]
        low = math.floor(room["center_x_z_floor_y"][2])-8
        high = math.ceil(room["center_x_z_floor_y"][2]+room["max_height_B"])
        for x, z in spur["columns_xz"]:
            if not inside(room["plan_polygon_xz"], x+.5, z+.5):
                raise ValueError("残す岩脊が承認した室の外へ出ます: "+spur["room_id"])
            if (x, z) in protected:
                continue
            for y in range(low, min(high, ground(x, z)[0]-12)+1):
                key = (x, y, z)
                if cells.get(key) != "minecraft:air":
                    continue
                value = state_at(original, underground["d4"]["palette"], x, y, z)
                if value is None or value[0] != "minecraft:air":
                    del cells[key]


def put_screen_walls(source, underground, cells, ground, put):
    """承認済みの短い残壁を既存coreの全ブロックで作り、自然の岩脊を盛り足して代用しない。"""
    from layout_contract import inside

    paths = {path["id"]: path for path in source["walkways"]}
    rooms = {room["id"]: room for group in source["rooms"].values() for room in group}
    state, _, _, _ = _walking_collision(underground, cells, ground)
    for wall in source.get("screen_walls", []):
        owner = wall["path_id"]
        path = paths.get(owner)
        room = rooms.get(owner.removeprefix("room-"))
        columns = wall["columns_x_z_low_high"]
        xs, zs = [row[0] for row in columns], [row[1] for row in columns]
        if not (2 <= max(xs)-min(xs)+1 <= 4 and 2 <= max(zs)-min(zs)+1 <= 4):
            raise ValueError("残壁が短い構造単位の寸法を超えます: "+owner)
        corridors = tuple(tuple(value) for value in path.get("corridors", [])) if path else ()
        for x, z, low, high in columns:
            if not 2 <= high-low+1 <= 6:
                raise ValueError("残壁の高さが制作範囲外です: "+owner)
            if room is not None:
                if not inside(room["plan_polygon_xz"], x+.5, z+.5):
                    raise ValueError("残壁が採掘室の包絡外です: "+owner)
            elif not corridors or not _inside_corridors(x, z, corridors, 1):
                raise ValueError("残壁が承認回廊外です: "+owner)
            below = state(x, low-1, z)
            if below in ("minecraft:air", "minecraft:water", "minecraft:powder_snow") or below.endswith(("_slab", "_casing", "crude_oil")):
                raise ValueError("残壁に全ブロックの支持がありません: "+owner)
        for x, y, z in wall["placed_cells"]:
            if not any(cx == x and cz == z and low <= y <= high for cx, cz, low, high in columns):
                raise ValueError("残壁の実列が制作範囲外です: "+owner)
            put(x, y, z, "ashen_frontier:concrete_wall")


def apply_rock_adjustments(source, underground, cells, ground, put):
    """残岩の制作訂正。残すセルはD5のAIR化を取り消し、削るセルは既存の保護検査を通す。"""
    original, _, _, _ = _walking_collision(underground, {}, ground)
    edits = source.get("rock_adjustments", {})
    for x, z, low, high in edits.get("retain", []):
        for y in range(low, high+1):
            key = x, y, z
            if cells.get(key) != "minecraft:air" or original(x, y, z) == "minecraft:air":
                raise ValueError("残岩の保持訂正が元の掘削と一致しません: "+str(key))
            del cells[key]
    corridors = tuple(tuple(corridor) for path in source["walkways"] for corridor in path.get("corridors", []))
    deep = source["deep_access"]["search_envelope_x_z"] if source.get("deep_access") else None
    for x, z, low, high in edits.get("clear", []):
        if not (corridors and _inside_corridors(x, z, corridors, 1) or deep is not None and
                deep[0] <= x and x+1 <= deep[2] and deep[1] <= z and z+1 <= deep[3]):
            raise ValueError("残岩の除去訂正が承認回廊の外です: "+str((x, z)))
        for y in range(low, high+1):
            key = x, y, z
            if key in cells or original(x, y, z) == "minecraft:air":
                raise ValueError("残岩の除去訂正が元の岩盤と一致しません: "+str(key))
            put(x, y, z, "minecraft:air")


def _compose_once(source, geology, underground, tiles, surface_limit=None, adjustments=False):
    ground = survey_lookup(tiles)
    ore = protected_ore(underground)
    supports = {}
    for x, y, z in ore:
        for dx in range(-2, 3):
            for dz in range(-2, 3):
                if dx*dx+dz*dz <= 4:
                    key = (x+dx, z+dz)
                    supports[key] = max(supports.get(key, -128), y+1)
    cave = protected_cave(underground, geology)
    original_columns = {(column["x"], column["z"]): column["runs"] for column in underground["d4"]["columns"]}
    face_headroom = {(x, y+dy, z) for handoff in underground["d4"]["handoffs"]
                     for x, y, z in handoff["faces"] for dy in (1, 2)}
    x0, z0, x1, z1 = geology["cave"]["sample_bounds"]
    cave_columns = {(column["x"], column["z"]): column["runs"]
                    for column in underground["d4"]["columns"]
                    if x0 <= column["x"] < x1 and z0 <= column["z"] < z1}
    closed = closed_m14(source, ground)
    closed_original = {(column["x"], column["z"]): column["runs"]
                       for column in underground["d4"]["columns"] if (column["x"], column["z"]) in closed}
    seals = oil_seals(underground)
    cells = {}

    def put(x, y, z, state, room=False):
        key = (x, y, z)
        if room and y <= supports.get((x, z), -128):
            return
        if key in cave and not room:
            original = state_at(cave_columns, underground["d4"]["palette"], x, y, z)
            above = state_at(cave_columns, underground["d4"]["palette"], x, y+1, z)
            if state == "minecraft:air" and original is not None and original[0] == state:
                return
            if state == "ashen_frontier:concrete_floor" and (original is None or original[0] != "minecraft:air") and (
                    above is not None and above[0] == "minecraft:air"):
                return
        if key in ore or key in cave or key in seals:
            if room:
                return
            raise ValueError("D5が鉱床・C01・油封止を侵します: "+str(key))
        if key in face_headroom and state != "minecraft:air":
            original = state_at(original_columns, underground["d4"]["palette"], x, y, z)
            if state == "ashen_frontier:concrete_floor" and original is not None and original[0] != "minecraft:air":
                return
            raise ValueError("D5が採取接面の上部を覆います: "+str(key))
        if not -127 <= y <= 575:
            raise ValueError("D5のYが生成範囲外です")
        if state == "minecraft:air":
            for low, high, room_id in closed.get((x, z), []):
                original = state_at(closed_original, underground["d4"]["palette"], x, y, z)
                if low <= y <= high and (original is None or original[0] != "minecraft:air"):
                    if room:
                        return
                    raise ValueError("M14の未開放部を掘削します: "+room_id+" "+str(key))
        merge_cell(cells, key, state)

    rooms = mine_rooms(source, geology, ground, put)
    locals_, local_cuts = local_mines(geology, underground, ground, put)
    axis_cells = {}
    def axis_put(x, y, z, block):
        merge_cell(axis_cells, (x, y, z), block)
        put(x, y, z, block)
    axes = artificial_axes(source, tiles, axis_put, surface_limit)
    for item in source["walkways"]:
        if item["kind"] != "underground":
            put_walkway(item, ground, ore, put, sections={})
    pavement = surface_sections(source["walkways"])
    for item in source["walkways"]:
        if item["id"].split("@")[0] == "branch-M26":
            verify_m26_coast(ground, {key: pavement[key] for key in walkway_sections(item["points"])})
    for item in source["walkways"]:
        if item["kind"] != "underground":
            rock = rock_sections(item)
            sections = {key: pavement[key] for key in _walkway_layer(item, False)}
            put_walkway(item, ground, ore, put, sections=sections)
            put_walkway(item, ground, ore, put, sections=rock)
    for item in source["walkways"]:
        if item["kind"] == "underground":
            put_walkway(item, ground, ore, put)
    retain_native_spurs(source, underground, axis_cells, cells, ground, local_cuts)
    fixtures = mine_fixtures(source, underground, axes, cells, ground, put)
    exterior_fixtures, wells = surface_fixtures(source, ground, put)
    fixtures.extend(exterior_fixtures)
    if adjustments:
        apply_rock_adjustments(source, underground, cells, ground, put)
        put_screen_walls(source, underground, cells, ground, put)
    return cells, ground, rooms, locals_, axes, fixtures, wells, closed, pavement, axis_cells


def compose(source, geology, underground, tiles):
    """検査・実列図・資産出力で共用するD4上のD5合成。切土後にも覆いを保ち、土を足して補わない。"""
    verify_corridors(source)
    result = _compose_once(source, geology, underground, tiles)
    if not source["underground"]:
        return (_compose_once(source, geology, underground, tiles, adjustments=True)
                if source.get("rock_adjustments") or source.get("screen_walls") else result)[:-1]
    for _ in range(8):
        cells, ground = result[:2]
        state, _, _, _ = _walking_collision(underground, cells, ground)
        surface_limit = lru_cache(maxsize=16384)(partial(_surface_top, state, ground))
        axis_cells = {}
        artificial_axes(source, tiles, lambda x, y, z, block: merge_cell(axis_cells, (x, y, z), block), surface_limit)
        if axis_cells == result[-1]:
            return (_compose_once(source, geology, underground, tiles, surface_limit, adjustments=True)
                    if source.get("rock_adjustments") or source.get("screen_walls") else result)[:-1]
        result = _compose_once(source, geology, underground, tiles, surface_limit)
    raise ValueError("D5の切土後の覆い補正が収束しません")


def generate(input_dir, output):
    """D4生成の直後に呼び、地質を保った人工区間と地域・接面の索引を出力する。"""
    import hashlib
    from generate import write_json

    source = json.loads((input_dir/"infrastructure.json").read_text(encoding="utf-8"))
    geology = json.loads((input_dir/"geology.json").read_text(encoding="utf-8"))
    underground = json.loads((output/"underground.json").read_text(encoding="utf-8"))
    for name, expected in source["base_asset_sha256"].items():
        if hashlib.sha256((output/name).read_bytes()).hexdigest() != expected:
            raise ValueError("D5の地表標本とD4資産が一致しません: "+name)
    if "walkways" not in source:
        raise ValueError("最終の1B歩行線が未制作です")
    paths = {item["id"]: item for item in source["walkways"]}
    if len(paths) != len(source["walkways"]) or any(not item["points"] for item in paths.values()):
        raise ValueError("D5の歩行線が空または重複しています")
    for item in paths.values():
        columns = item.get("floor_columns", [])
        footprint = walkway_sections(item["points"])
        if (item["kind"] == "underground" and columns
                or len({tuple(row[:2]) for row in columns}) != len(columns)
                or any((x, z) not in footprint or floor*2 != int(floor*2)
                       for x, z, floor in columns)):
            raise ValueError("地上踏面の列指定が範囲外・重複・半ブロック単位外です: "+item["id"])
    for item in paths.values():
        columns = item.get("surface_floor_columns", [])
        footprint = _walkway_layer(item, False)
        if (item["kind"] == "underground" and columns
                or len({tuple(row[:2]) for row in columns}) != len(columns)
                or any((x, z) not in footprint or floor*2 != int(floor*2) for x, z, floor in columns)):
            raise ValueError("上段の地上床の列指定が範囲外・重複・半ブロック単位外です: "+item["id"])
    if set(source["route_paths"]) != {item["id"] for item in source["routes"]}:
        raise ValueError("幹線と旧鉄道の実経路が揃っていません")
    if set(source["access_paths"]) != {item["mine_id"] for item in source["resource_branches"]}:
        raise ValueError("40枠への実経路が揃っていません")
    if set(source["mine_paths"]) != {name+"-"+side for name in ("M01", "M03", "M14") for side in ("west", "east")}:
        raise ValueError("3採掘群の主坑への実経路が揃っていません")
    connections = [*source["route_paths"].values(), *source["access_paths"].values(), *source["mine_paths"].values(),
                   source["natural_cave_access"]["paths"], source["deep_access"]["paths"]]
    if any(not refs or any(ref not in paths for ref in refs) for refs in connections):
        raise ValueError("D5の接続が実経路を参照していません")
    tiles = load_tiles(input_dir, source)
    cells, ground, rooms, locals_, axes, fixtures, wells, closed, pavement = compose(source, geology, underground, tiles)
    verify_water(cells, ground)
    verify_excavation_rocks(underground, cells, ground)
    graph = dict(nodes=set(), edges=set())
    walking = verify_walkways(source, underground, axes, cells, ground, pavement, graph)
    connections = verify_connections(source, underground, cells, ground, pavement, walking, graph)
    reachability, reachable = verify_reachability(source, walking, graph, underground, cells, ground)
    recovery = verify_recovery(underground, reachable, cells, ground)
    sightlines = verify_sightlines(source, walking, underground, cells, ground, pavement)
    verify_room_sightlines(source, underground, cells, ground)
    palette = sorted(set(cells.values()))
    underground["d5"] = dict(schema_version=1, palette=palette, columns=column_runs(cells, palette))
    verify_protection(underground)
    write_json(output/"underground.json", underground)
    index = json.loads((output/"index.json").read_text(encoding="utf-8"))
    index["facilities"] = [dict(item, surface_y=item["datum_y"],
                                actual_surface_y=ground(*item["xz"])[0], protection_radius=0)
                           for item in source["facilities"]]
    index["routes"] = [dict(item, points=item["control_xz"], protection_radius=0)
                       for item in source["routes"]]
    verified = {item["id"]: item for item in walking}
    if len(verified) != len(walking):
        raise ValueError("人工地下と歩行線のIDが重複しています")
    for item in axes:
        item["minimum_roof_B"] = min(item["minimum_roof_B"], verified[item["id"]]["minimum_roof_B"])
    index["walkways"] = [{**{key: value for key, value in item.items() if key not in ("points", "floor_columns", "surface_floor_columns", "rock_passages")},
                           "points_x_z_y": verified[item["id"]]["points_x_z_y"],
                           "rock_passages": verified[item["id"]]["rock_passages"]} for item in source["walkways"]]
    index["walkways"].extend(dict(id=item["id"], kind="underground",
                                  points_x_z_y=verified[item["id"]]["points_x_z_y"]) for item in axes)
    metrics = [{key: value for key, value in item.items() if key not in ("points_x_z_y", "inspection_points_x_z_y")} for item in walking]
    index["infrastructure"] = dict(schema_version=1, rooms=rooms, local_mines=locals_, axes=axes, fixtures=fixtures, wells=wells, walking=metrics,
                                   connections=[{key: value for key, value in item.items() if key not in ("points_x_z_y", "inspection_points_x_z_y")} for item in connections],
                                   reachability=reachability, recovery=recovery, sightlines=sightlines,
                                   closed_columns=[[x, z, low, high, room_id]
                                                   for (x, z), spans in sorted(closed.items())
                                                   for low, high, room_id in spans],
                                   corrections=source["corrections"], route_paths=source["route_paths"],
                                   access_paths=source["access_paths"], mine_paths=source["mine_paths"], natural_cave_access=source["natural_cave_access"],
                                   deep_access=source["deep_access"])
    index["metrics"]["stage"] = "D5; 地域・交通・人工地下・採掘場跡"
    write_json(output/"index.json", index)
    region = np.array(Image.open(output/"region.png"))
    # 陸海の分類は既存earth_001の輪郭を共有する。
    labels = np.array(Image.open(input_dir.parent/"land.png"))
    Image.fromarray(regional_raster(region, labels == 1, source)).save(output/"region.png")


def verify_rock_cover(item, state, ground, surface_top):
    """対角移動の余剰列も含め、合成後の岩盤通路の施工全幅で覆いを検査する。"""
    passages = rock_passages(item)
    if not passages:
        return
    floors = rock_sections(item)
    columns = list(walkway_columns(item["points"]))
    for start, end, entry, exit_ in passages:
        stations = {(x, z): distance for x, z, floor, distance in columns if start <= distance <= end}
        for (x, z), floor in floors.items():
            if (x, z) not in stations or not start+entry <= stations[x, z] <= end-exit_:
                continue
            surface, flags, cover = ground(x, z)
            ceiling = math.ceil(floor+1)
            while ceiling <= surface+cover+1 and state(x, ceiling, z) == "minecraft:air":
                ceiling += 1
            if surface_top(x, z)-ceiling < 12:
                raise ValueError(f"局所岩盤通路の施工全幅の実覆いが12B未満です: {item['id']} {x},{z}")


def verify_room_sightlines(source, underground, cells, ground):
    """採掘室の2B支持面・頭上2Bがある実床全域から、人工空間の24B視線を検査する。"""
    from layout_contract import inside

    _, standing, _, _ = _walking_collision(underground, cells, ground)
    walking = []
    for mine, rooms in source["rooms"].items():
        for index, room in enumerate(rooms):
            if mine == "M14" and index >= 5:
                continue
            plan = room["plan_polygon_xz"]
            level = room["center_x_z_floor_y"][2]
            origins = set()
            for z in range(math.floor(min(p[1] for p in plan)), math.ceil(max(p[1] for p in plan))+1):
                for x in range(math.floor(min(p[0] for p in plan)), math.ceil(max(p[0] for p in plan))+1):
                    if not inside(plan, x+1, z+1):
                        continue
                    for height in range(math.floor((level-6)*2),
                                        math.ceil((level+room["max_height_B"])*2)):
                        found = standing(x, z, height/2+1)
                        if found is not None:
                            origins.add((x, z, found[0]-1))
            if not origins:
                raise ValueError("開放した採掘室に全幅の実床がありません: "+room["id"])
            walking.append(dict(id="room-"+room["id"],
                                points_x_z_y=[list(point) for point in sorted(origins)]))
    return verify_sightlines(source, walking, underground, cells, ground, {})
