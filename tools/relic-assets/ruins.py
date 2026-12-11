"""GPT image原稿の40面を16pxへ整え、シームレス化・コンクリート色調統一・Pコン陰影・ひび複数variantを生成する。"""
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

# コンクリート・RC健全母材の厳密な明るいセメント灰パレット:
# 全色が H=38..50°, S=4.0..6.0%, V=67.5..69.5% (ΔV<=1.8%, σ_V<=0.50%, ΔS<=1.5%) を8bit量子化後でも満たす。
CONCRETE_BASE_PALETTE = (
    (173, 171, 165),  # H=45.0°, S=4.62%, V=67.84%
    (174, 171, 165),  # H=40.0°, S=5.17%, V=68.24%
    (174, 172, 166),  # H=45.0°, S=4.60%, V=68.24%
    (175, 173, 166),  # H=46.7°, S=5.14%, V=68.63%
    (175, 173, 167),  # H=45.0°, S=4.57%, V=68.63%
    (176, 174, 167),  # H=46.7°, S=5.11%, V=69.02%
)

# 健全RCの型枠セパレータ（Pコン）凹み核と4近傍ベベル陰影:
# 核: H=46.7°, S=7.63%, V=46.27% (母材比ΔV≈22.2%)
# 上・左内側影: H=48.0°, S=6.25%, V=62.75% / 下・右受光縁: H=46.7°, S=5.03%, V=70.20%
RC_PCON_CORE = (118, 116, 109)
RC_PCON_SHADOW = (160, 158, 150)
RC_PCON_RIM = (179, 177, 170)
RC_PCON_POINTS = ((3, 3), (3, 12), (12, 3), (12, 12))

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
            out.putpixel((px, py), RC_PCON_CORE + (255,))
            out.putpixel((px, py - 1), RC_PCON_SHADOW + (255,))
            out.putpixel((px - 1, py), RC_PCON_SHADOW + (255,))
            out.putpixel((px, py + 1), RC_PCON_RIM + (255,))
            out.putpixel((px + 1, py), RC_PCON_RIM + (255,))
    return out


def reinforced_concrete_fence_tile(concrete_base):
    """鉄筋コンクリート柵専用16x16テクスチャ。
    - [0..6, 0..16): 横木全面・スタブ用の無地セメント灰
    - [6..10, 0..16): 縦柱側面(4x16)用 レール高さ(v=2, 8)の中央Pコン
    - [10..14, 1..5): 縦柱の上面・下面(4x4)用 中央Pコンベベル
    """
    out = concrete_base.copy()
    # 縦柱上面・下面(4x4: u=10..13, v=1..4) 中央2x2ベベルPコン
    out.putpixel((11, 2), RC_PCON_CORE + (255,))
    out.putpixel((12, 2), RC_PCON_SHADOW + (255,))
    out.putpixel((11, 3), RC_PCON_SHADOW + (255,))
    out.putpixel((12, 3), RC_PCON_RIM + (255,))
    # 縦柱側面(4x16: u=6..9, v=0..15) 上レール(y=12..15 -> v=2)と下レール(y=6..9 -> v=8)の中央行にPコン
    for v in (2, 8):
        out.putpixel((7, v - 1), RC_PCON_SHADOW + (255,))
        out.putpixel((7, v), RC_PCON_CORE + (255,))
        out.putpixel((7, v + 1), RC_PCON_RIM + (255,))
        out.putpixel((8, v), RC_PCON_RIM + (255,))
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


def _weathered_concrete_tile(base, variant):
    tile = base.copy()
    # 内部 (2..13) 中心に低彩度セメント灰の風化汚れ・雨だれ筋を4パターンで配置
    stain_patterns = (
        [(3, 3, 5), (7, 4, 4), (11, 5, 6), (5, 9, 4), (12, 3, 4)],
        [(4, 2, 6), (9, 5, 5), (12, 4, 5), (3, 8, 5), (8, 10, 3)],
        [(2, 4, 5), (6, 3, 6), (10, 6, 5), (13, 4, 4), (4, 10, 3)],
        [(5, 3, 5), (11, 2, 6), (3, 6, 5), (8, 7, 5), (12, 9, 4)],
    )
    stain_dark = hsv_to_rgb8(42.0, 7.2, 60.8)
    stain_mid = hsv_to_rgb8(43.0, 6.4, 63.8)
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
    return edge_fade_to_base(tile, base)


def _cracked_concrete_tile(base, variant):
    """無筋・RC共通のひび割れタイル。対辺アンカー T=(6,0), B=(6,15), L=(0,10), R=(15,10) を共有。"""
    tile = base.copy()
    core = hsv_to_rgb8(40.0, 6.5, 42.5)   # V=38..47%
    mid = hsv_to_rgb8(42.0, 6.0, 57.5)    # V=56..63% (1px内側)
    edge = hsv_to_rgb8(44.0, 5.6, 60.5)   # V=56..63% (最外縁アンカーのみ)
    anchors = set()

    # 各variantは2+2対角分離または3+1非対称構成とし、アンカー直後(dist=1..2)で必ず屈曲させる。
    # 四隅近傍への割れはdist=1で止め、アンカー以外のdist=0外周画素は暗くしない。
    variant_paths = (
        # v0: 2+2対角分離 {T↔L} + {B↔R} + 角分岐
        (
            [(6, 0), (5, 1), (4, 3), (3, 5), (2, 7), (1, 9), (0, 10)],
            [(4, 3), (3, 2), (2, 1)],
            [(6, 15), (7, 14), (9, 12), (11, 11), (13, 10), (14, 9), (15, 10)],
            [(11, 11), (12, 12), (13, 13), (14, 14)],
            [(11, 4), (12, 3), (13, 2), (14, 1)],
        ),
        # v1: 2+2対角分離 {T↔R} + {L↔B} + 角分岐
        (
            [(6, 0), (7, 1), (8, 3), (10, 5), (12, 7), (14, 9), (15, 10)],
            [(10, 5), (12, 3), (14, 2)],
            [(7, 1), (5, 2), (3, 3), (1, 2)],
            [(0, 10), (1, 11), (3, 12), (5, 14), (6, 15)],
            [(3, 12), (2, 13), (1, 14)],
            [(5, 14), (7, 13), (9, 12), (11, 13), (13, 14)],
        ),
        # v2: 3+1非対称Y {T, L, B} + 独立斜め {R→右上/右下}
        (
            [(6, 0), (5, 1), (4, 3), (6, 5), (7, 7), (6, 9), (7, 11), (5, 13), (5, 14), (6, 15)],
            [(0, 10), (1, 9), (3, 9), (5, 8), (6, 9)],
            [(4, 3), (3, 2), (1, 1)],
            [(3, 9), (2, 11), (1, 13), (1, 14)],
            [(15, 10), (14, 9), (12, 8), (11, 6), (12, 4), (13, 2), (14, 1)],
            [(12, 8), (13, 10), (13, 12), (14, 13)],
        ),
        # v3: 3+1非対称Y {L, R, B} + 独立斜め {T→左上/右上}
        (
            [(0, 10), (1, 11), (3, 11), (5, 10), (7, 9), (9, 10), (11, 11), (13, 10), (14, 9), (15, 10)],
            [(6, 15), (7, 14), (7, 12), (8, 10), (9, 10)],
            [(3, 11), (2, 12), (1, 13)],
            [(11, 11), (12, 12), (13, 13), (14, 14)],
            [(6, 0), (7, 1), (8, 3), (10, 4), (12, 3), (13, 2), (14, 1)],
            [(7, 1), (5, 2), (3, 2), (2, 1)],
        ),
    )
    pts = []
    for path in variant_paths[variant]:
        pts.extend(_line_points(path))
    _draw_crack_points(tile, pts, core, edge, mid, anchors)
    return edge_fade_to_base(tile, base, keep_points=anchors)


def _spalled_rc_mesh_tile(base, atlas, stage):
    """剥離RC 3段階の個別破断面テクスチャ（低彩度コンクリート破断面を軽度→中度→重度で段階化）。"""
    w, h = atlas.size
    raw = atlas.crop((round(3.05 * w / 8), round(0.15 * h / 5), round(3.40 * w / 8), round(0.75 * h / 5)))
    raw = raw.convert("RGB").resize((16, 16), Image.Resampling.BOX).convert("RGBA")
    grid = _detail_grid(flatten_and_seamless(raw, margin=2, lowfreq_strength=0.6))
    for y in range(16):
        avg = 0.5 * (grid[y][0] + grid[y][15])
        grid[y][0] = grid[y][15] = avg
    for x in range(16):
        avg = 0.5 * (grid[0][x] + grid[15][x])
        grid[0][x] = grid[15][x] = avg

    tile = Image.new("RGBA", (16, 16))
    # 軽度→中度→重度で明度を下げつつ凹凸コントラストを強める (H=38..50°, S=4.5..8.0%, V=57.5..66.5%)
    base_v = (64.5, 62.3, 60.1)[stage]
    amp_v = (0.95, 1.55, 2.25)[stage]
    sat = (5.2, 5.8, 6.5)[stage]
    for y in range(16):
        for x in range(16):
            v_target = max(57.8, min(66.2, base_v + grid[y][x] * amp_v))
            tile.putpixel((x, y), hsv_to_rgb8(45.0, sat, v_target) + (255,))
    return tile


def _broken_concrete_tile(base, atlas, sprite_index, stage):
    """無筋・中空コンクリートの軽度/中度/重度欠損タイル。破断面をV=57.5..66.5%へ整える。"""
    raw = flatten_and_seamless(_crop_ruin_cell(atlas, sprite_index), margin=2, lowfreq_strength=0.6)
    grid = _detail_grid(raw)
    tile = base.copy()
    strength = (0.45, 0.70, 0.92)[stage]
    for y in range(16):
        for x in range(16):
            v_target = max(58.0, min(66.2, 64.0 - stage * 1.2 + grid[y][x] * 2.1))
            frac = hsv_to_rgb8(43.0, 5.6 + stage * 0.4, v_target)
            cur = tile.getpixel((x, y))[:3]
            tile.putpixel((x, y), blend_rgb(cur, frac, strength) + (255,))
    return edge_fade_to_base(tile, base)


def _concrete_rubble_tile(atlas, sprite_index, mean_v, amp_v, sat):
    """コンクリート系がれき・旧剥離RCの明度を新セメント灰へ揃える。"""
    raw = flatten_and_seamless(_crop_ruin_cell(atlas, sprite_index), margin=3, lowfreq_strength=0.6)
    grid = _detail_grid(raw)
    tile = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            v_target = max(48.0, min(71.5, mean_v + grid[y][x] * amp_v))
            tile.putpixel((x, y), hsv_to_rgb8(43.0, sat, v_target) + (255,))
    return tile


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
    """レンガひび割れタイル。共通目地アンカー T=(2,0), B=(2,15), L=(0,6), R=(15,6) を共有。"""
    tile = base.copy()
    core = (56, 44, 40)
    mid = (84, 70, 62)
    edge = (104, 90, 80)
    anchors = set()

    # 2+2対角分離または3+1構成、アンカー直後(dist=1..2)で必ず屈曲し、軸平行連続ひびを4px以下に抑える。
    variant_paths = (
        # v0: 2+2対角分離 {T↔L} + {B↔R} + 角分岐
        (
            [(2, 0), (3, 1), (3, 3), (2, 5), (1, 5), (0, 6)],
            [(3, 1), (2, 2), (1, 2)],
            [(2, 15), (3, 14), (5, 13), (7, 11), (9, 10), (11, 8), (13, 7), (14, 7), (15, 6)],
            [(9, 10), (11, 11), (13, 13), (14, 14)],
            [(11, 8), (12, 6), (13, 4), (14, 2)],
            [(3, 14), (2, 13), (1, 13)],
        ),
        # v1: 2+2対角分離 {T↔R} + {L↔B} + 角分岐
        (
            [(2, 0), (3, 1), (5, 2), (7, 3), (9, 4), (11, 5), (13, 5), (14, 5), (15, 6)],
            [(9, 4), (11, 3), (13, 2), (14, 1)],
            [(0, 6), (1, 7), (2, 9), (3, 11), (3, 13), (3, 14), (2, 15)],
            [(2, 9), (1, 11), (1, 13)],
            [(3, 11), (5, 11), (7, 12), (10, 13), (12, 13), (14, 14)],
        ),
        # v2: 3+1非対称Y {T, L, B} + 独立斜め {R→右上/右下}
        (
            [(2, 0), (1, 1), (2, 3), (4, 5), (5, 7), (4, 9), (5, 11), (3, 13), (3, 14), (2, 15)],
            [(0, 6), (1, 7), (2, 8), (4, 8), (5, 7)],
            [(3, 13), (2, 13), (1, 14)],
            [(15, 6), (14, 5), (12, 4), (10, 3), (12, 2), (14, 1)],
            [(12, 4), (10, 6), (11, 9), (13, 12), (14, 13)],
        ),
        # v3: 3+1非対称Y {L, R, B} + 独立斜め {T→右上}
        (
            [(0, 6), (1, 7), (3, 8), (5, 7), (7, 6), (9, 7), (11, 8), (13, 7), (14, 7), (15, 6)],
            [(2, 15), (3, 14), (4, 12), (5, 10), (5, 7)],
            [(4, 12), (2, 12), (1, 13)],
            [(11, 8), (12, 10), (13, 12), (14, 14)],
            [(2, 0), (3, 1), (5, 2), (7, 3), (10, 4), (12, 3), (14, 1)],
        ),
    )
    pts = []
    for path in variant_paths[variant]:
        pts.extend(_line_points(path))
    _draw_crack_points(tile, pts, core, edge, mid, anchors)
    return edge_fade_to_base(tile, base, keep_points=anchors)


def _spalled_brickwork_tile(base, stage):
    """レンガ剥落3段階の凹み内部破断面テクスチャ（欠けた素焼き片と粗いモルタル破断面）。"""
    grid = _detail_grid(base)
    for y in range(16):
        avg = 0.5 * (grid[y][0] + grid[y][15])
        grid[y][0] = grid[y][15] = avg
    for x in range(16):
        avg = 0.5 * (grid[0][x] + grid[15][x])
        grid[0][x] = grid[15][x] = avg

    tile = base.copy()
    darken = (0.90, 0.83, 0.75)[stage]
    chip_amp = (4.0, 7.0, 10.0)[stage]
    mortar_dust = (132, 124, 112)
    dust_blend = (0.12, 0.22, 0.30)[stage]
    for y in range(16):
        for x in range(16):
            r, g, b, _ = tile.getpixel((x, y))
            delta = grid[y][x] * chip_amp
            col = (_clamp8(r * darken + delta), _clamp8(g * darken + delta), _clamp8(b * darken + delta))
            if (x * 3 + y * 5) % (7 - stage) == 0:
                col = blend_rgb(col, mortar_dust, dust_blend)
            tile.putpixel((x, y), col + (255,))
    return flatten_and_seamless(tile, margin=2, lowfreq_strength=0.35)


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

    # コンクリート・RCの風化/ひび（無筋・RCでひび割れを完全統一）
    if id.startswith(("weathered_concrete", "weathered_reinforced_concrete")):
        return _weathered_concrete_tile(base, variant)
    if id.startswith(("cracked_concrete", "cracked_reinforced_concrete")):
        return _cracked_concrete_tile(base, variant)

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

    # 鋼材4段階（大・中・小鉄骨・平鋼板・波板）は隣接セル境界の赤茶・青灰にじみを除外して切り出す
    if index in (20, 21, 22, 23):
        return flatten_and_seamless(_crop_ruin_cell(atlas, index, inset=0.14), margin=3, lowfreq_strength=0.75)

    # コンクリート系がれき・旧互換剥離RC（明るいセメント灰へ連動調整）
    if id == "concrete_rubble":
        return _concrete_rubble_tile(atlas, index, mean_v=63.0, amp_v=5.5, sat=6.0)
    if id == "reinforced_concrete_rubble":
        return _concrete_rubble_tile(atlas, index, mean_v=62.0, amp_v=6.0, sat=6.5)
    if id == "spalled_reinforced_concrete":
        return _concrete_rubble_tile(atlas, index, mean_v=62.5, amp_v=4.5, sat=6.2)
    if id == "severely_spalled_reinforced_concrete":
        return _concrete_rubble_tile(atlas, index, mean_v=60.5, amp_v=5.0, sat=6.8)

    # その他の劣化建材（木材・レンガがれき等）もシームレス化を適用
    tile = flatten_and_seamless(_crop_ruin_cell(atlas, index), margin=3, lowfreq_strength=0.6)
    if "timber" in id and ("split" in id or "rotten" in id):
        draw = ImageDraw.Draw(tile)
        draw.line([(7, 2), (7, 5), (8, 8), (7, 12), (8, 13)], fill=(46, 39, 31, 255))
    return tile
