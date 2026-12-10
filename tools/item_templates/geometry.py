"""中心(7.5, 7.5)基準の正規の円・同心円リング・楕円ラスタライザ。"""
from __future__ import annotations

import math
from typing import Callable, List, Optional, Set, Tuple

Coord = Tuple[int, int]


def circle_mask(
    radius: float,
    cx: float = 7.5,
    cy: float = 7.5,
    size: int = 16,
) -> Set[Coord]:
    """ユークリッド距離 <= radius の対称円マスクを返す。"""
    r2 = radius * radius + 1e-9
    return {
        (x, y)
        for y in range(size)
        for x in range(size)
        if (x - cx) ** 2 + (y - cy) ** 2 <= r2
    }


def ring_mask(
    outer_r: float,
    inner_r: float,
    cx: float = 7.5,
    cy: float = 7.5,
    size: int = 16,
) -> Set[Coord]:
    """inner_r < dist <= outer_r の同心円リングマスクを返す。"""
    return circle_mask(outer_r, cx, cy, size) - circle_mask(inner_r, cx, cy, size)


def ellipse_mask(
    rx: float,
    ry: float,
    cx: float = 7.5,
    cy: float = 7.5,
    size: int = 16,
) -> Set[Coord]:
    """正規の楕円マスクを返す。"""
    return {
        (x, y)
        for y in range(size)
        for x in range(size)
        if ((x - cx) / rx) ** 2 + ((y - cy) / ry) ** 2 <= 1.0 + 1e-9
    }


def outline_mask(mask: Set[Coord]) -> Set[Coord]:
    """4近傍にマスク外ピクセルを持つ境界ピクセル集合を返す。"""
    out: Set[Coord] = set()
    for x, y in mask:
        if any((x + dx, y + dy) not in mask for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
            out.add((x, y))
    return out


def nw_shade_level(x: int, y: int, levels: Tuple[str, ...], cx: float = 7.5, cy: float = 7.5) -> str:
    """左上(-X, -Y)光源に基づく段階記号を返す（levels は暗->明の順）。"""
    # 投影値: 左上で正(+1付近)、右下で負(-1付近)
    proj = (-(x - cx) - (y - cy)) / 13.0
    t = max(0.0, min(1.0, (proj + 0.72) / 1.44))
    idx = min(len(levels) - 1, int(t * len(levels)))
    return levels[idx]


def concentric_ring_grid(
    outer_r: float,
    inner_r: float = 0.0,
    *,
    levels: Tuple[str, ...] = ("1", "2", "3", "4"),
    outer_lit: str = "k",
    outer_dark: str = "o",
    inner_edge: Optional[str] = "o",
    decorator: Optional[Callable[[int, int, float, str], str]] = None,
    cx: float = 7.5,
    cy: float = 7.5,
) -> List[str]:
    """正規の円・同心円リングから16x16記号グリッドを生成する。

    outer_r <= 6.9 で外周1px透明余白 [1..14, 1..14] を保証し、
    8方向対称シルエットと左上光源のセルアウト輪郭・陰影を付与する。
    """
    mask = ring_mask(outer_r, inner_r, cx, cy) if inner_r > 0 else circle_mask(outer_r, cx, cy)
    outer_circle = circle_mask(outer_r, cx, cy)
    outer_border = outline_mask(outer_circle)
    inner_hole = circle_mask(inner_r, cx, cy) if inner_r > 0 else set()

    rows: List[List[str]] = [["."] * 16 for _ in range(16)]
    for x, y in mask:
        dist = math.hypot(x - cx, y - cy)
        if (x, y) in outer_border:
            ch = outer_lit if (x - cx) + (y - cy) < 0.0 else outer_dark
        elif inner_edge is not None and any(
            (x + dx, y + dy) in inner_hole for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))
        ):
            ch = inner_edge
        else:
            ch = nw_shade_level(x, y, levels, cx, cy)
        if decorator is not None:
            ch = decorator(x, y, dist, ch)
        rows[y][x] = ch
    return ["".join(r) for r in rows]
