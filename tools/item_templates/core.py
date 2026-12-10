"""16x16ピクセルアートの共通パレット・レンダラ・対称化・スタイル検証。"""
from __future__ import annotations

import hashlib
from typing import Dict, FrozenSet, List, Mapping, MutableMapping, Optional, Sequence, Tuple, Union

from PIL import Image

RGB = Tuple[int, int, int]
RGBA = Tuple[int, int, int, int]
ColorInput = Union[str, RGB, RGBA]


def hex_rgb(code: str) -> RGB:
    s = code.lstrip("#")
    if len(s) != 6:
        raise ValueError(f"6桁16進カラーコードではありません: {code!r}")
    return (int(s[0:2], 16), int(s[2:4], 16), int(s[4:6], 16))


def hex_rgba(code: str) -> RGBA:
    r, g, b = hex_rgb(code)
    return (r, g, b, 255)


def make_palette(
    mapping: Optional[Mapping[str, ColorInput]] = None,
    **kwargs: ColorInput,
) -> Dict[str, RGBA]:
    """記号 -> RGBA 辞書を構築する。'.' は常に完全透明。"""
    table: Dict[str, RGBA] = {".": (0, 0, 0, 0)}
    items = list(mapping.items()) if mapping else []
    items.extend(kwargs.items())
    for key, val in items:
        if isinstance(val, str):
            table[key] = hex_rgba(val)
        elif len(val) == 3:
            table[key] = (val[0], val[1], val[2], 255)
        elif len(val) == 4:
            table[key] = (val[0], val[1], val[2], val[3])
        else:
            raise ValueError(f"不正なカラー指定: {key}={val!r}")
    return table


def render_grid(grid: Sequence[str], palette: Mapping[str, ColorInput]) -> Image.Image:
    """16x16記号グリッドとパレットからRGBA画像を決定的に生成する。"""
    if len(grid) != 16 or any(len(row) != 16 for row in grid):
        raise ValueError("Grid must be 16x16")
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    for y, row in enumerate(grid):
        for x, ch in enumerate(row):
            if ch == ".":
                continue
            val = palette[ch]
            if isinstance(val, str):
                px[x, y] = hex_rgba(val)
            elif len(val) == 3:
                px[x, y] = (val[0], val[1], val[2], 255)
            else:
                px[x, y] = val
    return img


def symmetrize_diagonal(grid: Sequence[str]) -> List[str]:
    """左上三角 (x + y < 15) を対角軸 x + y = 15 で右下へ鏡映する。"""
    rows = [list(r) for r in grid]
    for y in range(16):
        for x in range(16):
            if x + y < 15:
                rows[15 - x][15 - y] = rows[y][x]
    return ["".join(r) for r in rows]


def ground_bottom(grid: Sequence[str]) -> List[str]:
    """最下段の不透明ピクセルが y=15 に接地するよう下へシフトする。"""
    last_non_empty = max(i for i, row in enumerate(grid) if any(ch != "." for ch in row))
    shift = 15 - last_non_empty
    if shift <= 0:
        return list(grid)
    return (["." * 16] * shift) + list(grid[: 16 - shift])


def silhouette_mask(img: Image.Image) -> FrozenSet[Tuple[int, int]]:
    """不透明ピクセル座標の集合を返す。"""
    px = img.load()
    w, h = img.size
    return frozenset((x, y) for y in range(h) for x in range(w) if px[x, y][3] == 255)


def validate_sprite(
    name: str,
    img: Image.Image,
    *,
    hashes: Optional[MutableMapping[str, str]] = None,
    grounded_bottom: bool = False,
    symmetric_diagonal: bool = False,
    symmetric_4way: bool = False,
    symmetric_8way_alpha: bool = False,
) -> Tuple[int, int, str]:
    """16x16アイテム作風ルールを検証し、(色数, 不透明画素数, SHA-256) を返す。"""
    if img.size != (16, 16):
        raise ValueError(f"{name}: 16x16ではありません ({img.size})")
    px = img.load()
    colors = set()
    min_x, min_y, max_x, max_y = 16, 16, -1, -1
    opaque_count = 0
    for y in range(16):
        for x in range(16):
            r, g, b, a = px[x, y]
            if a not in (0, 255):
                raise ValueError(f"{name}: 非二値アルファ ({x},{y})={a}")
            if a == 255:
                if (r, g, b) == (0, 0, 0):
                    raise ValueError(f"{name}: 純黒ピクセル禁止 ({x},{y})")
                colors.add((r, g, b))
                opaque_count += 1
                min_x = min(min_x, x)
                min_y = min(min_y, y)
                max_x = max(max_x, x)
                max_y = max(max_y, y)
    if not (5 <= len(colors) <= 16):
        raise ValueError(f"{name}: 色数が範囲外 ({len(colors)} not in 5..16)")
    if min_x < 1 or max_x > 14 or min_y < 1:
        raise ValueError(f"{name}: 外周1px余白違反 bbox=({min_x},{min_y})..({max_x},{max_y})")
    if grounded_bottom:
        if max_y != 15:
            raise ValueError(f"{name}: crossブロックは y=15 に接地が必要 (max_y={max_y})")
    else:
        if max_y > 14:
            raise ValueError(f"{name}: 下端1px余白違反 max_y={max_y}")

    if symmetric_diagonal or symmetric_4way:
        for y in range(16):
            for x in range(16):
                if px[x, y] != px[15 - y, 15 - x]:
                    raise ValueError(f"{name}: 対角軸(x+y=15)非対称 ({x},{y})")
                if symmetric_4way and px[x, y] != px[y, x]:
                    raise ValueError(f"{name}: 直交軸(x=y)非対称 ({x},{y})")

    if symmetric_8way_alpha:
        for y in range(16):
            for x in range(16):
                a = px[x, y][3]
                for sx, sy in (
                    (15 - x, y),
                    (x, 15 - y),
                    (15 - x, 15 - y),
                    (y, x),
                    (15 - y, x),
                    (y, 15 - x),
                    (15 - y, 15 - x),
                ):
                    if px[sx, sy][3] != a:
                        raise ValueError(f"{name}: 8方向シルエット非対称 ({x},{y}) vs ({sx},{sy})")

    digest = hashlib.sha256(img.tobytes()).hexdigest()
    if hashes is not None:
        if digest in hashes:
            raise ValueError(f"テクスチャハッシュ重複: {name} と {hashes[digest]}")
        hashes[digest] = name
    return len(colors), opaque_count, digest
