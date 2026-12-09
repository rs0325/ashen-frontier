"""GPT image原稿の40面を16pxへ整え、シームレス化・コンクリート色調統一・RC鉄筋位置着色・ひび複数variantを生成する。"""
import colorsys
import math
from PIL import Image, ImageDraw, ImageEnhance

VARIANT_CUBE_IDS = (
    "cracked_concrete",
    "cracked_reinforced_concrete",
    "cracked_brickwork",
    "weathered_concrete",
    "weathered_reinforced_concrete",
    "weathered_brickwork",
    "weathered_asphalt",
    "raveled_asphalt",
)
VARIANT_COUNT = 4

# コンクリート・RC健全母材の厳密なセメント灰パレット:
# 全色が H=38..50°, S=5.5..7.0%, V=54.2..55.8% (ΔV<=1.6%, ΔS<=1.5%) を8bit量子化後でも満たす。
CONCRETE_BASE_PALETTE = (
    (139, 137, 131),  # H=45.0°, S=5.76%, V=54.51%
    (140, 137, 131),  # H=40.0°, S=6.43%, V=54.90%
    (140, 138, 132),  # H=45.0°, S=5.71%, V=54.90%
    (141, 139, 132),  # H=46.7°, S=6.38%, V=55.29%
    (141, 139, 133),  # H=45.0°, S=5.67%, V=55.29%
    (142, 140, 133),  # H=46.7°, S=6.34%, V=55.69%
)

# 健全RCの型枠セパレータ（Pコン）跡: V≈53.3% (母材中心55.0%からΔV≈1.7%), H=46.7°, S=6.6%
RC_PCON_COLOR = (136, 134, 127)
RC_PCON_POINTS = ((3, 3), (3, 12), (12, 3), (12, 12))

# #190 立体鉄筋の横断座標 {3..5, 11..13} に対応するピクセル帯
REBAR_AXES = (3, 4, 11, 12)
REBAR_NEAR = (2, 3, 4, 5, 10, 11, 12, 13)

# レンガ4段ランニングボンドの共通目地グリッド（高さ4px周期・横8px半枚ずらし、対辺連続）
BRICK_H_MORTAR_Y = frozenset((2, 6, 10, 14))
BRICK_V_MORTAR_EVEN_X = frozenset((2, 10))
BRICK_V_MORTAR_ODD_X = frozenset((6, 14))


def _clamp8(v):
    return max(0, min(255, int(round(v))))


def hsv_to_rgb8(h_deg, s_pct, v_pct):
    r, g, b = colorsys.hsv_to_rgb((h_deg % 360.0) / 360.0, s_pct / 100.0, v_pct / 100.0)
    return (_clamp8(r * 255.0), _clamp8(g * 255.0), _clamp8(b * 255.0))


def blend_rgb(a, b, t):
    return tuple(_clamp8(u * (1.0 - t) + v * t) for u, v in zip(a, b))


def flatten_and_seamless(image, margin=3, lowfreq_strength=0.65):
    """低周波照明勾配を除去したうえで外縁margin幅へトーラス周期コサインブレンドを施す。"""
    w, h = image.size
    src = image.convert("RGBA")
    px = [[list(src.getpixel((x, y))) for x in range(w)] for y in range(h)]

    # 1. 低周波照明勾配の除去（半径2の周期ボックス平均を差し引いて全体平均へ戻す）
    for c in range(3):
        mean = sum(px[y][x][c] for y in range(h) for x in range(w)) / (w * h)
        low = [[0.0] * w for _ in range(h)]
        for y in range(h):
            for x in range(w):
                total = 0.0
                for dy in range(-2, 3):
                    yy = (y + dy) % h
                    for dx in range(-2, 3):
                        total += px[yy][(x + dx) % w][c]
                low[y][x] = total / 25.0
        for y in range(h):
            for x in range(w):
                px[y][x][c] = px[y][x][c] - lowfreq_strength * (low[y][x] - mean)

    # 2. 外縁margin幅のトーラス周期コサインブレンド（X方向→Y方向）
    weights = [0.25 * (1.0 + math.cos(math.pi * d / margin)) for d in range(margin)]
    for y in range(h):
        for c in range(3):
            diff = px[y][w - 1][c] - px[y][0][c]
            for d, wt in enumerate(weights):
                px[y][d][c] += wt * diff
                px[y][w - 1 - d][c] -= wt * diff
    for x in range(w):
        for c in range(3):
            diff = px[h - 1][x][c] - px[0][x][c]
            for d, wt in enumerate(weights):
                px[d][x][c] += wt * diff
                px[h - 1 - d][x][c] -= wt * diff

    out = Image.new("RGBA", (w, h))
    for y in range(h):
        for x in range(w):
            out.putpixel((x, y), (_clamp8(px[y][x][0]), _clamp8(px[y][x][1]), _clamp8(px[y][x][2]), int(px[y][x][3])))
    return out


def _detail_grid(tile):
    """16x16タイルの輝度相対パターン（平均0、概ね[-1, 1]）を返す。"""
    vals = [[sum(tile.getpixel((x, y))[:3]) / 3.0 for x in range(16)] for y in range(16)]
    mean = sum(v for row in vals for v in row) / 256.0
    var = sum((v - mean) ** 2 for row in vals for v in row) / 256.0
    std = max(1.0, math.sqrt(var))
    return [[max(-1.8, min(1.8, (vals[y][x] - mean) / std)) for x in range(16)] for y in range(16)]


def concrete_base_tile(source_tile, pcon=False):
    """コンクリート・RC・中空ブロック共通の健全母材16x16タイルを生成する。"""
    clean = flatten_and_seamless(source_tile, margin=3, lowfreq_strength=0.8)
    grid = _detail_grid(clean)
    # 対辺が完全一致するように輝度パターンも対辺平均化する
    for y in range(16):
        avg = 0.5 * (grid[y][0] + grid[y][15])
        grid[y][0] = grid[y][15] = avg
    for x in range(16):
        avg = 0.5 * (grid[0][x] + grid[15][x])
        grid[0][x] = grid[15][x] = avg

    out = Image.new("RGBA", (16, 16))
    n = len(CONCRETE_BASE_PALETTE)
    for y in range(16):
        for x in range(16):
            # [-1.8, 1.8] を [0, n-1] へ写像（中央寄りで σ_V <= 0.45% を維持）
            t = max(0.0, min(1.0, 0.5 + grid[y][x] * 0.28))
            idx = min(n - 1, max(0, int(round(t * (n - 1)))))
            out.putpixel((x, y), CONCRETE_BASE_PALETTE[idx] + (255,))
    if pcon:
        for px, py in RC_PCON_POINTS:
            out.putpixel((px, py), RC_PCON_COLOR + (255,))
    return out


def edge_fade_to_base(tile, base, keep_points=frozenset()):
    """外縁1〜2px帯（アンカー通過点を除く）を共通母材色へフェードさせ、異段階境界を馴染ませる。"""
    out = tile.copy()
    for y in range(16):
        for x in range(16):
            if (x, y) in keep_points:
                continue
            dist = min(x, 15 - x, y, 15 - y)
            if dist == 0:
                t = 0.92
            elif dist == 1:
                t = 0.58
            else:
                continue
            c = out.getpixel((x, y))[:3]
            b = base.getpixel((x, y))[:3]
            out.putpixel((x, y), blend_rgb(c, b, t) + (255,))
    return out


def _crop_ruin_cell(atlas, index, inset=0.03):
    x, y = index % 8, index // 8
    w, h = atlas.size
    bounds = ((x + inset) * w / 8, (y + inset) * h / 5, (x + 1.0 - inset) * w / 8, (y + 1.0 - inset) * h / 5)
    tile = atlas.crop(tuple(round(v) for v in bounds)).convert("RGB").resize((16, 16), Image.Resampling.BOX)
    return ImageEnhance.Color(tile).enhance(0.72).convert("RGBA")


def _brick_is_mortar(x, y):
    if y in BRICK_H_MORTAR_Y:
        return True
    if y in (0, 1, 7, 8, 9, 15):
        return x in BRICK_V_MORTAR_EVEN_X
    return x in BRICK_V_MORTAR_ODD_X


def _brickwork_base(atlas):
    """4段ランニングボンド目地グリッドを統一した共通レンガ母材を生成する。"""
    raw = flatten_and_seamless(_crop_ruin_cell(atlas, 10), margin=3, lowfreq_strength=0.65)
    grid = _detail_grid(raw)
    # 対辺一致の微細ノイズ
    for y in range(16):
        avg = 0.5 * (grid[y][0] + grid[y][15])
        grid[y][0] = grid[y][15] = avg
    for x in range(16):
        avg = 0.5 * (grid[0][x] + grid[15][x])
        grid[0][x] = grid[15][x] = avg

    # 原稿セル10のレンガ平均色・目地色に寄せた低彩度パレット
    brick_tones = (
        (124, 80, 68),
        (132, 86, 72),
        (118, 76, 65),
        (136, 90, 75),
    )
    mortar_base = (146, 139, 126)

    out = Image.new("RGBA", (16, 16))
    for y in range(16):
        course = ((y + 1) // 4) % 4
        for x in range(16):
            if _brick_is_mortar(x, y):
                delta = int(round(grid[y][x] * 3.0))
                col = tuple(_clamp8(c + delta) for c in mortar_base)
            else:
                # レンガ1枚ごとの色調差を周期的に与える（対辺のx=0とx=15は同じレンガ）
                shift = 0 if course % 2 == 0 else 4
                brick_idx = (((x - 3 + shift) % 16) // 8 + course * 2) % len(brick_tones)
                base_col = brick_tones[brick_idx]
                delta = int(round(grid[y][x] * 4.5))
                col = tuple(_clamp8(c + delta) for c in base_col)
            out.putpixel((x, y), col + (255,))
    return out


def _draw_crack_points(tile, points, core_rgb, edge_rgb, mid_rgb, anchor_set):
    """ひび割れ画素を描画し、アンカー端1〜2pxを浅くフェードさせる。"""
    for x, y in points:
        dist = min(x, 15 - x, y, 15 - y)
        if dist == 0:
            col = edge_rgb
        elif dist == 1:
            col = mid_rgb
        else:
            col = core_rgb
        tile.putpixel((x, y), col + (255,))
        if dist <= 1:
            anchor_set.add((x, y))


def _line_points(path):
    pts = []
    for (x0, y0), (x1, y1) in zip(path, path[1:]):
        steps = max(abs(x1 - x0), abs(y1 - y0))
        if steps == 0:
            pts.append((x0, y0))
            continue
        for s in range(steps + 1):
            x = int(round(x0 + (x1 - x0) * s / steps))
            y = int(round(y0 + (y1 - y0) * s / steps))
            pts.append((x, y))
    return pts


def _weathered_concrete_tile(base, variant, is_rc):
    tile = base.copy()
    # 内部 (2..13) 中心に風化汚れ・雨だれ筋を4パターンで配置
    stain_patterns = (
        [(3, 3, 5), (7, 4, 4), (11, 5, 6), (5, 9, 4), (12, 3, 4)],
        [(4, 2, 6), (9, 5, 5), (12, 4, 5), (3, 8, 5), (8, 10, 3)],
        [(2, 4, 5), (6, 3, 6), (10, 6, 5), (13, 4, 4), (4, 10, 3)],
        [(5, 3, 5), (11, 2, 6), (3, 6, 5), (8, 7, 5), (12, 9, 4)],
    )
    stain_dark = hsv_to_rgb8(42.0, 8.2, 48.8)
    stain_mid = hsv_to_rgb8(43.0, 7.4, 51.4)
    for x, y0, length in stain_patterns[variant]:
        for k in range(length):
            yy = min(13, y0 + k)
            t = 0.75 if k < length - 1 else 0.45
            col = stain_dark if k % 2 == 0 else stain_mid
            cur = tile.getpixel((x, yy))[:3]
            tile.putpixel((x, yy), blend_rgb(cur, col, t) + (255,))
            if x + 1 <= 13 and k % 2 == 1:
                cur2 = tile.getpixel((x + 1, yy))[:3]
                tile.putpixel((x + 1, yy), blend_rgb(cur2, stain_mid, 0.45) + (255,))

    if is_rc:
        # 鉄筋線 {3, 4, 11, 12} 沿いの微かな中性化・湿潤帯 (V=50..53%)
        damp = hsv_to_rgb8(41.0, 7.5, 51.2)
        for y in range(2, 14):
            for x in range(2, 14):
                if x in REBAR_AXES or y in REBAR_AXES:
                    cur = tile.getpixel((x, y))[:3]
                    tile.putpixel((x, y), blend_rgb(cur, damp, 0.55) + (255,))
        # 鉄筋交点付近の淡い錆にじみ (H=26..35°, S=14..22%, V=46..51%)
        rust_light = hsv_to_rgb8(30.0, 18.0, 48.5)
        rust_soft = hsv_to_rgb8(32.0, 15.5, 50.0)
        intersections = (
            ((3, 3), (4, 3), (3, 4), (11, 11), (12, 11), (12, 12), (11, 4), (4, 11)),
            ((4, 3), (4, 4), (11, 3), (12, 3), (3, 11), (3, 12), (11, 12)),
            ((3, 4), (12, 4), (11, 4), (4, 11), (4, 12), (12, 11), (12, 12)),
            ((3, 3), (11, 3), (12, 4), (3, 11), (4, 12), (11, 11)),
        )[variant]
        for px, py in intersections:
            tile.putpixel((px, py), rust_light + (255,))
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, ny = px + dx, py + dy
                if 2 <= nx <= 13 and 2 <= ny <= 13 and (nx, ny) not in intersections:
                    if (nx in REBAR_AXES) or (ny in REBAR_AXES):
                        cur = tile.getpixel((nx, ny))[:3]
                        tile.putpixel((nx, ny), blend_rgb(cur, rust_soft, 0.45) + (255,))

    return edge_fade_to_base(tile, base)


def _cracked_concrete_tile(base, variant, is_rc):
    tile = base.copy()
    core = hsv_to_rgb8(40.0, 7.2, 32.0)   # V=28..36%
    mid = hsv_to_rgb8(42.0, 6.8, 45.2)    # V=44..50% (1px内側)
    edge = hsv_to_rgb8(44.0, 6.4, 48.2)   # V=44..50% (最外縁)
    anchors = set()

    if not is_rc:
        # 無筋コンクリート: 辺中央 x=8 (上下), y=8 (左右) を全variant通過
        v_paths = (
            [(8, 0), (8, 2), (7, 5), (8, 8), (9, 11), (8, 13), (8, 15)],
            [(8, 0), (8, 2), (9, 5), (8, 8), (7, 11), (8, 13), (8, 15)],
            [(8, 0), (8, 3), (7, 6), (8, 8), (8, 11), (9, 13), (8, 15)],
            [(8, 0), (8, 2), (9, 4), (8, 7), (7, 10), (8, 13), (8, 15)],
        )
        h_paths = (
            [(0, 8), (2, 8), (5, 7), (8, 8), (11, 9), (13, 8), (15, 8)],
            [(0, 8), (2, 8), (5, 9), (8, 8), (11, 7), (13, 8), (15, 8)],
            [(0, 8), (3, 8), (6, 8), (8, 8), (10, 7), (13, 8), (15, 8)],
            [(0, 8), (2, 8), (4, 9), (8, 8), (12, 8), (14, 8), (15, 8)],
        )
        branches = (
            [(7, 5), (5, 4), (4, 3)],
            [(9, 5), (11, 4), (12, 5)],
            [(8, 11), (11, 12), (12, 11)],
            [(7, 10), (5, 11), (4, 12)],
        )
        pts = _line_points(v_paths[variant]) + _line_points(h_paths[variant]) + _line_points(branches[variant])
        _draw_crack_points(tile, pts, core, edge, mid, anchors)
    else:
        # RC: 鉄筋直上 {3, 4, 11, 12} を通る軸方向ひび（全variantで x=3 と y=12 を通過、副軸をvariant変更）
        v_paths = (
            [(3, 0), (3, 4), (4, 7), (3, 11), (3, 15)],
            [(3, 0), (3, 3), (3, 8), (4, 11), (3, 13), (3, 15)],
            [(3, 0), (3, 2), (4, 5), (4, 9), (3, 12), (3, 15)],
            [(3, 0), (3, 5), (4, 8), (3, 12), (3, 15)],
        )
        h_paths = (
            [(0, 12), (3, 12), (7, 11), (11, 12), (15, 12)],
            [(0, 12), (4, 12), (8, 12), (12, 11), (13, 12), (15, 12)],
            [(0, 12), (3, 12), (6, 11), (10, 11), (12, 12), (15, 12)],
            [(0, 12), (2, 12), (5, 12), (9, 11), (12, 12), (15, 12)],
        )
        extra_paths = (
            [(12, 2), (12, 6), (11, 9), (12, 12)],
            [(3, 3), (7, 4), (11, 3), (12, 6)],
            [(11, 3), (11, 7), (12, 11)],
            [(4, 4), (8, 3), (12, 4), (12, 9)],
        )
        pts = _line_points(v_paths[variant]) + _line_points(h_paths[variant]) + _line_points(extra_paths[variant])
        crack_set = set(pts)
        # ひび沿い1px（内部2..13）に赤茶〜黄褐色の錆汁 (H=20..32°, S=22..34%, V=39..48%)
        rust_stain = hsv_to_rgb8(26.0, 28.0, 44.0)
        for cx, cy in crack_set:
            for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                nx, ny = cx + dx, cy + dy
                if 2 <= nx <= 13 and 2 <= ny <= 13 and (nx, ny) not in crack_set:
                    tile.putpixel((nx, ny), rust_stain + (255,))
        _draw_crack_points(tile, pts, core, edge, mid, anchors)

    return edge_fade_to_base(tile, base, keep_points=anchors)


def _spalled_rc_mesh_tile(base, atlas, stage):
    """剥離RC 3段階の個別母材テクスチャ。鉄筋近傍帯 {2..5, 10..13} の錆汁・酸化鉄汚染を段階化する。"""
    # 原稿セル3のコンクリート骨材領域から粗い破断ディテールを取得
    w, h = atlas.size
    raw = atlas.crop((round(3.05 * w / 8), round(0.15 * h / 5), round(3.40 * w / 8), round(0.75 * h / 5)))
    raw = raw.convert("RGB").resize((16, 16), Image.Resampling.BOX).convert("RGBA")
    grid = _detail_grid(flatten_and_seamless(raw, margin=2, lowfreq_strength=0.6))

    tile = base.copy()
    # 破断面の凹凸色調 (H=35..50°, V=46..53.5%, S=5.0..8.5%)
    fracture_strength = (0.35, 0.55, 0.78)[stage]
    for y in range(16):
        for x in range(16):
            v_target = max(46.5, min(53.2, 50.8 + grid[y][x] * 2.0 * fracture_strength))
            frac = hsv_to_rgb8(43.0, 6.8, v_target)
            cur = tile.getpixel((x, y))[:3]
            tile.putpixel((x, y), blend_rgb(cur, frac, fracture_strength * 0.7) + (255,))

    # 鉄筋近傍帯 {2..5, 10..13} の錆汁・酸化鉄汚染を3段階で強化
    # 軽度: S=18..28%, 中度: S=25..38%, 重度: S=28..42%, V=32..44%
    stage_params = (
        (26.0, 23.0, 47.0, 0.78),  # lightly_spalled: 軽度
        (23.0, 31.5, 42.0, 0.90),  # spalled: 中度
        (20.0, 36.5, 36.5, 0.96),  # severely_spalled: 重度
    )
    h_rust, s_rust, v_rust, alpha = stage_params[stage]
    rust_core = hsv_to_rgb8(h_rust, s_rust, v_rust)
    rust_outer = hsv_to_rgb8(h_rust + 3.0, max(18.0, s_rust - 5.0), min(49.0, v_rust + 4.0))

    for y in range(16):
        for x in range(16):
            in_axis = (x in REBAR_AXES) or (y in REBAR_AXES)
            in_near = (x in REBAR_NEAR) or (y in REBAR_NEAR)
            if stage == 0:
                # 軽度: 鉄筋軸直上・交点周辺中心の局所錆にじみ
                if (x in REBAR_AXES and y in REBAR_NEAR) or (y in REBAR_AXES and x in REBAR_NEAR):
                    cur = tile.getpixel((x, y))[:3]
                    tile.putpixel((x, y), blend_rgb(cur, rust_core, alpha) + (255,))
            elif stage == 1:
                # 中度: 鉄筋軸直上を濃く、近傍帯 {2..5, 10..13} へ明確な錆汁
                if in_axis:
                    cur = tile.getpixel((x, y))[:3]
                    tile.putpixel((x, y), blend_rgb(cur, rust_core, alpha) + (255,))
                elif in_near:
                    cur = tile.getpixel((x, y))[:3]
                    tile.putpixel((x, y), blend_rgb(cur, rust_outer, 0.65) + (255,))
            else:
                # 重度: 鉄筋近傍帯 {2..5, 10..13} 全域に濃い酸化鉄汚染
                if in_axis:
                    tile.putpixel((x, y), rust_core + (255,))
                elif in_near:
                    cur = tile.getpixel((x, y))[:3]
                    tile.putpixel((x, y), blend_rgb(cur, rust_core, 0.85) + (255,))

    return edge_fade_to_base(tile, base)


def _broken_concrete_tile(base, atlas, sprite_index, stage):
    """無筋・中空コンクリートの軽度/中度/重度欠損タイル。破断面をV=46..53.5%へ整える。"""
    raw = flatten_and_seamless(_crop_ruin_cell(atlas, sprite_index), margin=2, lowfreq_strength=0.6)
    grid = _detail_grid(raw)
    tile = base.copy()
    strength = (0.45, 0.70, 0.92)[stage]
    for y in range(16):
        for x in range(16):
            v_target = max(46.2, min(53.4, 51.0 - stage * 1.1 + grid[y][x] * 2.1))
            frac = hsv_to_rgb8(43.0, 6.6 + stage * 0.4, v_target)
            cur = tile.getpixel((x, y))[:3]
            tile.putpixel((x, y), blend_rgb(cur, frac, strength) + (255,))
    return edge_fade_to_base(tile, base)


def _weathered_brickwork_tile(base, variant):
    tile = base.copy()
    efflorescence = (172, 165, 150)
    soot = (94, 68, 58)
    eff_sets = (
        ((3, 4), (4, 4), (5, 5), (11, 11), (12, 11), (13, 12)),
        ((4, 3), (5, 3), (10, 7), (11, 8), (12, 8), (3, 12)),
        ((7, 4), (8, 4), (9, 5), (4, 8), (5, 9), (12, 12)),
        ((3, 7), (4, 7), (11, 4), (12, 4), (7, 11), (8, 12)),
    )
    soot_sets = (
        ((7, 7), (8, 8), (9, 8), (4, 11), (5, 11)),
        ((3, 5), (4, 5), (12, 9), (13, 9), (7, 12)),
        ((10, 3), (11, 3), (3, 9), (4, 9), (9, 12)),
        ((6, 5), (7, 5), (11, 11), (12, 11), (5, 8)),
    )
    for px, py in eff_sets[variant]:
        cur = tile.getpixel((px, py))[:3]
        tile.putpixel((px, py), blend_rgb(cur, efflorescence, 0.72) + (255,))
    for px, py in soot_sets[variant]:
        cur = tile.getpixel((px, py))[:3]
        tile.putpixel((px, py), blend_rgb(cur, soot, 0.55) + (255,))
    return edge_fade_to_base(tile, base)


def _cracked_brickwork_tile(base, variant):
    tile = base.copy()
    core = (56, 44, 40)
    mid = (84, 70, 62)
    edge = (104, 90, 80)
    anchors = set()
    # 全variantで共通目地アンカー x=2 (上下辺の縦目地) と y=6 (左右辺の横目地) を通過
    v_paths = (
        [(2, 0), (2, 2), (6, 2), (6, 6), (2, 6), (2, 10), (6, 10), (6, 14), (2, 14), (2, 15)],
        [(2, 0), (2, 2), (2, 6), (6, 6), (6, 10), (2, 10), (2, 15)],
        [(2, 0), (2, 2), (6, 2), (6, 6), (10, 6), (10, 10), (6, 10), (6, 14), (2, 14), (2, 15)],
        [(2, 0), (2, 2), (2, 6), (6, 6), (6, 10), (10, 10), (10, 14), (2, 14), (2, 15)],
    )
    h_paths = (
        [(0, 6), (2, 6), (10, 6), (10, 10), (14, 10), (14, 6), (15, 6)],
        [(0, 6), (6, 6), (6, 2), (10, 2), (10, 6), (15, 6)],
        [(0, 6), (2, 6), (6, 6), (10, 6), (15, 6)],
        [(0, 6), (2, 6), (6, 6), (6, 10), (14, 10), (14, 6), (15, 6)],
    )
    pts = _line_points(v_paths[variant]) + _line_points(h_paths[variant])
    _draw_crack_points(tile, pts, core, edge, mid, anchors)
    return edge_fade_to_base(tile, base, keep_points=anchors)


def _spalled_brickwork_tile(base, stage):
    tile = base.copy()
    darken = (0.94, 0.88, 0.81)[stage]
    for y in range(16):
        for x in range(16):
            r, g, b, _ = tile.getpixel((x, y))
            tile.putpixel((x, y), (_clamp8(r * darken), _clamp8(g * darken), _clamp8(b * darken), 255))
    return edge_fade_to_base(tile, base)


def _asphalt_variant(base, variant, raveled):
    tile = base.copy()
    if not raveled:
        # 退色ムラ＋微細ひび（内部2..13中心）
        cracks = (
            [(3, 3), (6, 5), (9, 5), (12, 8)],
            [(4, 11), (7, 9), (10, 8), (12, 4)],
            [(3, 6), (7, 6), (10, 9), (12, 12)],
            [(5, 3), (6, 7), (9, 10), (13, 11)],
        )
        for px, py in _line_points(cracks[variant]):
            if 2 <= px <= 13 and 2 <= py <= 13:
                r, g, b, _ = tile.getpixel((px, py))
                tile.putpixel((px, py), (_clamp8(r * 0.72), _clamp8(g * 0.72), _clamp8(b * 0.72), 255))
        fade_boxes = (
            (3, 8, 8, 12),
            (7, 3, 12, 7),
            (4, 3, 9, 8),
            (6, 7, 12, 12),
        )[variant]
        for y in range(fade_boxes[1], fade_boxes[3] + 1):
            for x in range(fade_boxes[0], fade_boxes[2] + 1):
                r, g, b, _ = tile.getpixel((x, y))
                tile.putpixel((x, y), (_clamp8(r + 8), _clamp8(g + 8), _clamp8(b + 7), 255))
    else:
        # 骨材脱落（粒状の明暗凹凸を内部2..13へ配置）
        pits = (
            ((3, 3), (5, 4), (8, 3), (11, 5), (4, 8), (7, 9), (10, 8), (12, 11), (6, 12)),
            ((4, 3), (7, 4), (10, 3), (3, 7), (6, 7), (9, 8), (12, 6), (5, 11), (11, 12)),
            ((3, 5), (6, 3), (9, 4), (12, 5), (5, 8), (8, 10), (11, 9), (4, 12), (9, 12)),
            ((5, 3), (8, 4), (11, 3), (4, 6), (7, 7), (10, 7), (12, 9), (3, 10), (8, 12)),
        )[variant]
        for px, py in pits:
            r, g, b, _ = tile.getpixel((px, py))
            tile.putpixel((px, py), (_clamp8(r * 0.68), _clamp8(g * 0.68), _clamp8(b * 0.68), 255))
            if px + 1 <= 13:
                r2, g2, b2, _ = tile.getpixel((px + 1, py))
                tile.putpixel((px + 1, py), (_clamp8(r2 + 12), _clamp8(g2 + 11), _clamp8(b2 + 10), 255))
    return edge_fade_to_base(tile, base)


def ruin_tile(entry, atlas, variant=0, concrete_base=None):
    """劣化建材16x16タイルを生成する。variantは0..3（全面cube複数variant対象のみ使用）。"""
    id = entry["id"]
    index = entry["sprite"]

    if id.endswith("_mesh"):
        if "rc_mesh" in entry["shape"]:
            stage = 0 if id.startswith("lightly_") else (2 if id.startswith("severely_") else 1)
            base = concrete_base if concrete_base is not None else concrete_base_tile(_crop_ruin_cell(atlas, 6))
            return _spalled_rc_mesh_tile(base, atlas, stage)
        x, y = index % 8, index // 8
        w, h = atlas.size
        bounds = ((x + 0.12) * w / 8, (y + 0.12) * h / 5, (x + 0.88) * w / 8, (y + 0.88) * h / 5)
        tile = ImageEnhance.Color(atlas.crop(tuple(round(v) for v in bounds)).convert("RGB")
                                  .resize((16, 16), Image.Resampling.BOX)).enhance(0.72).convert("RGBA")
        if id == "thinned_rebar_mesh":
            for py in range(16):
                for px in range(16):
                    r, g, b, _ = tile.getpixel((px, py))
                    tile.putpixel((px, py), (max(0, int(r * 0.78)), max(0, int(g * 0.68)), max(0, int(b * 0.66)), 255))
        elif id == "broken_rebar_mesh":
            for py in range(16):
                for px in range(16):
                    r, g, b, _ = tile.getpixel((px, py))
                    tile.putpixel((px, py), (max(0, int(r * 0.60)), max(0, int(g * 0.56)), max(0, int(b * 0.54)), 255))
        return tile

    if id.endswith(("_glass_window", "_glass_pane")):
        tile = Image.new("RGBA", (16, 16))
        draw = ImageDraw.Draw(tile)
        draw.rectangle((0, 0, 15, 15), outline=(81, 84, 77, 255))
        if id == "broken_glass_pane":
            shards = {
                (1, 13): (126, 137, 125, 255), (2, 13): (171, 186, 175, 255), (3, 13): (159, 177, 165, 255),
                (1, 12): (171, 186, 175, 255), (2, 12): (159, 177, 165, 255),
                (1, 11): (126, 137, 125, 255), (2, 11): (159, 177, 165, 255), (1, 10): (183, 199, 187, 255),
                (3, 2): (159, 177, 165, 255), (4, 2): (171, 186, 175, 255), (5, 2): (126, 137, 125, 255), (6, 2): (171, 186, 175, 255),
                (4, 3): (159, 177, 165, 255), (5, 3): (171, 186, 175, 255), (6, 3): (126, 137, 125, 255),
                (5, 4): (159, 177, 165, 255), (6, 4): (171, 186, 175, 255), (6, 5): (183, 199, 187, 255),
            }
            for (px, py), color in shards.items():
                draw.point((px, py), fill=color)
                draw.point((15 - px, py), fill=color)
            return tile
        draw.line([(3, 11), (10, 4)], fill=(171, 186, 175, 255))
        if id.startswith("clouded"):
            for py in range(2, 14, 3):
                for px in range(2, 14, 4):
                    draw.point((px, py), fill=(126, 137, 125, 255))
        if id.startswith("cracked"):
            draw.line([(3, 2), (8, 8), (5, 14)], fill=(183, 199, 187, 255))
            draw.line([(8, 8), (14, 6)], fill=(183, 199, 187, 255))
        if id.startswith("broken"):
            draw.line([(2, 5), (6, 2)], fill=(159, 177, 165, 255))
        return tile

    base = concrete_base if concrete_base is not None else concrete_base_tile(_crop_ruin_cell(atlas, 6))

    # コンクリート・RCの風化/ひび
    if id.startswith("weathered_concrete"):
        return _weathered_concrete_tile(base, variant, is_rc=False)
    if id.startswith("weathered_reinforced_concrete"):
        return _weathered_concrete_tile(base, variant, is_rc=True)
    if id.startswith("cracked_concrete"):
        return _cracked_concrete_tile(base, variant, is_rc=False)
    if id.startswith("cracked_reinforced_concrete"):
        return _cracked_concrete_tile(base, variant, is_rc=True)

    # 無筋・中空コンクリートの3段階欠損
    if id in ("lightly_broken_concrete", "broken_concrete", "severely_broken_concrete",
              "lightly_broken_hollow_concrete", "broken_hollow_concrete", "severely_broken_hollow_concrete"):
        stage = 0 if id.startswith("lightly_") else (2 if id.startswith("severely_") else 1)
        return _broken_concrete_tile(base, atlas, index, stage)

    # 普通レンガ積み全段階（共通4段ランニングボンド目地グリッド）
    if "brickwork" in id:
        brick_base = _brickwork_base(atlas)
        if id.startswith("intact_brickwork"):
            return brick_base
        if id.startswith("weathered_brickwork"):
            return _weathered_brickwork_tile(brick_base, variant)
        if id.startswith("cracked_brickwork"):
            return _cracked_brickwork_tile(brick_base, variant)
        stage = 0 if id.startswith("lightly_") else (2 if id.startswith("severely_") else 1)
        return _spalled_brickwork_tile(brick_base, stage)

    # アスファルト全面3段階
    if id in ("intact_asphalt", "weathered_asphalt", "raveled_asphalt"):
        asphalt_base = flatten_and_seamless(_crop_ruin_cell(atlas, 16), margin=3, lowfreq_strength=0.65)
        if id == "intact_asphalt":
            return asphalt_base
        return _asphalt_variant(asphalt_base, variant, raveled=(id == "raveled_asphalt"))

    # その他の劣化建材（木材・鉄骨・がれき・旧RC等）もシームレス化を適用
    tile = flatten_and_seamless(_crop_ruin_cell(atlas, index), margin=3, lowfreq_strength=0.6)
    if "timber" in id and ("split" in id or "rotten" in id):
        draw = ImageDraw.Draw(tile)
        draw.line([(7, 2), (7, 5), (8, 8), (7, 12), (8, 13)], fill=(46, 39, 31, 255))
    return tile
