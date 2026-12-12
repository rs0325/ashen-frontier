#!/usr/bin/env python3
"""Deterministic 16x16 texture generator for modules/kinetics (Issue #249).

Uses shared templates (spur_gear_8, concentric_ring_grid, validate_sprite, build_preview_sheet)
from tools/item_templates/. No external images or vanilla assets are copied.
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path
from typing import Dict, List, Tuple

from PIL import Image

REPO_ROOT = Path(__file__).resolve().parents[2]
TOOLS_DIR = REPO_ROOT / "tools"
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))

from item_templates import (
    RGB,
    build_preview_sheet,
    concentric_ring_grid,
    load_template,
    render_grid,
    symmetrize_diagonal,
    validate_sprite,
)

ITEM_OUT = REPO_ROOT / "modules/kinetics/src/main/resources/assets/ashen_frontier/textures/item"
BLOCK_OUT = REPO_ROOT / "modules/kinetics/src/main/resources/assets/ashen_frontier/textures/block"
PREVIEW_PATH = Path(__file__).resolve().parent / "preview.png"

# --- Hue-shifted stepped palettes (no pure #000000) ---

WOOD_PAL: Dict[str, RGB] = {
    "k": (0x2E, 0x1E, 0x13),  # dark outline
    "o": (0x4A, 0x31, 0x1F),  # lit outline
    "1": (0x64, 0x45, 0x2B),  # deep shadow
    "2": (0x7E, 0x5A, 0x38),  # shadow
    "3": (0x9A, 0x71, 0x48),  # midtone
    "4": (0xB6, 0x8B, 0x5E),  # light
    "5": (0xCF, 0xA6, 0x78),  # highlight
}

LIGHT_WOOD_PAL: Dict[str, RGB] = {
    "k": (0x34, 0x24, 0x17),
    "o": (0x52, 0x3A, 0x25),
    "1": (0x74, 0x55, 0x37),
    "2": (0x92, 0x6E, 0x47),
    "3": (0xB0, 0x89, 0x5D),
    "4": (0xCA, 0xA4, 0x76),
    "5": (0xDF, 0xBE, 0x92),
}

CLOTH_BELT_PAL: Dict[str, RGB] = {
    "k": (0x36, 0x2E, 0x22),
    "o": (0x54, 0x48, 0x36),
    "1": (0x72, 0x63, 0x4A),
    "2": (0x8F, 0x7E, 0x60),
    "3": (0xAD, 0x9A, 0x78),
    "4": (0xC9, 0xB6, 0x92),
    "c": (0x62, 0x4A, 0x30),  # stitched cordage seam
}

STEEL_PAL: Dict[str, RGB] = {
    "k": (0x24, 0x28, 0x2E),
    "o": (0x3B, 0x41, 0x4A),
    "1": (0x52, 0x59, 0x64),
    "2": (0x6E, 0x76, 0x82),
    "3": (0x8D, 0x95, 0xA1),
    "4": (0xAE, 0xB6, 0xC1),
    "r": (0x7C, 0x48, 0x2E),  # slight rust accent
}

COMBINED_WOOD_FIBER_PAL: Dict[str, RGB] = {
    **WOOD_PAL,
    "e": (0x52, 0x44, 0x2C),
    "f": (0x92, 0x7D, 0x52),
    "g": (0xBA, 0xA3, 0x70),
}

STONE_PAL: Dict[str, RGB] = {
    "k": (0x2A, 0x2B, 0x2E),
    "o": (0x46, 0x48, 0x4D),
    "1": (0x62, 0x65, 0x6A),
    "2": (0x7D, 0x80, 0x85),
    "3": (0x98, 0x9B, 0x9F),
    "4": (0xB3, 0xB5, 0xB8),
    "5": (0xCB, 0xCD, 0xCF),
}

OIL_FLASK_PAL: Dict[str, RGB] = {
    "k": (0x36, 0x22, 0x16),  # dark terracotta/amber outline
    "o": (0x56, 0x38, 0x24),  # lit terracotta outline
    "1": (0x80, 0x4E, 0x2D),  # terracotta shadow
    "2": (0xA3, 0x68, 0x3E),  # terracotta mid
    "3": (0xBE, 0x84, 0x56),  # terracotta light
    "a": (0x9A, 0x6C, 0x14),  # deep oil amber
    "b": (0xC9, 0x95, 0x1E),  # mid oil gold
    "c": (0xE5, 0xBA, 0x3A),  # bright oil highlight
    "w": (0x7C, 0x5D, 0x3A),  # cork stopper
    "h": (0xA4, 0x80, 0x52),  # cork highlight
}

FLINT_SAW_PAL: Dict[str, RGB] = {
    "k": (0x2B, 0x20, 0x18),  # dark wood/flint outline
    "o": (0x48, 0x35, 0x24),  # lit wood outline
    "1": (0x6A, 0x4A, 0x2D),  # wood shadow
    "2": (0x8D, 0x66, 0x40),  # wood mid
    "3": (0xB2, 0x88, 0x5B),  # wood light
    "c": (0x7E, 0x6D, 0x4E),  # cordage lashing
    "f": (0x3F, 0x44, 0x4C),  # flint dark
    "g": (0x67, 0x6E, 0x77),  # flint mid
    "h": (0x9A, 0xA2, 0xAC),  # flint edge highlight
}

CERAMIC_PAL: Dict[str, RGB] = {
    "k": (0x3A, 0x22, 0x18),
    "o": (0x5A, 0x35, 0x24),
    "1": (0x7E, 0x4B, 0x32),
    "2": (0x9E, 0x62, 0x42),
    "3": (0xBC, 0x7C, 0x56),
    "4": (0xD2, 0x98, 0x72),
}

JA_NAMES: Dict[str, str] = {
    "timber_board": "整材板",
    "woven_belt": "織布伝動ベルト",
    "millstone_disc": "石臼盤",
    "plant_oil": "植物潤滑油",
    "flint_saw_blade": "火打石の鋸刃",
    "wooden_mallet": "木槌",
    "hand_crank": "人力クランク",
    "wooden_shaft": "木製軸",
    "small_wooden_gear": "木製小歯車",
    "large_wooden_gear": "木製大歯車",
    "wooden_pulley": "木製プーリー",
    "waterwheel": "木製水車",
    "windmill": "帆布風車",
}


def make_timber_board() -> Image.Image:
    grid = [
        "................",
        "................",
        "................",
        "..oooooooooooo..",
        ".o554443443322k.",
        ".o443332332221k.",
        ".o433433223211k.",
        ".o332332212111k.",
        ".o443322221111k.",
        ".o332221211111k.",
        ".o222111111111k.",
        "..kkkkkkkkkkkk..",
        "................",
        "................",
        "................",
        "................",
    ]
    return render_grid(grid, LIGHT_WOOD_PAL)


def make_woven_belt() -> Image.Image:
    grid = [
        "................",
        "................",
        ".....oooooo.....",
        "...oo443322kk...",
        "..o443c221121k..",
        ".o43321kk11211k.",
        ".o33c1k..k11c1k.",
        ".o3221k..k1211k.",
        ".o3211k..k1211k.",
        ".o22c1k..k11c1k.",
        ".o22111kk11111k.",
        "..k211c111111k..",
        "...kk111111kk...",
        ".....kkkkkk.....",
        "................",
        "................",
    ]
    return render_grid(grid, CLOTH_BELT_PAL)


def make_wooden_mallet() -> Image.Image:
    # 45-degree diagonal handheld tool: bottom-left handle -> top-right mallet head
    raw = [
        "................",
        ".........ooo....",
        "........o543o...",
        ".......o54321k..",
        "......o443211k..",
        ".......o32111k..",
        "........o211k...",
        ".......ogf21k...",
        "......o4egk.....",
        ".....o432k......",
        "....o432k.......",
        "...o432k........",
        "..o432k.........",
        ".o432k..........",
        "..kkk...........",
        "................",
    ]
    return render_grid(raw, COMBINED_WOOD_FIBER_PAL)


def make_hand_crank_icon() -> Image.Image:
    grid = [
        "................",
        "..........ooo...",
        ".........o543k..",
        ".........o432k..",
        ".........o321k..",
        "........oo21k...",
        ".......o4321k...",
        "......o4321k....",
        ".....o4321k.....",
        "....o4321k......",
        "...o432k........",
        "..o43f2k........",
        "..o32e1k........",
        "..o2111k........",
        "...kkkk.........",
        "................",
    ]
    return render_grid(grid, COMBINED_WOOD_FIBER_PAL)


def make_wooden_shaft_icon() -> Image.Image:
    raw = [
        "................",
        "...........ooo..",
        "..........o543k.",
        ".........o5432k.",
        "........o4432k..",
        ".......o4332k...",
        "......o4332k....",
        ".....o4322k.....",
        "....o4322k......",
        "...o4321k.......",
        "..o4321k........",
        ".o4321k.........",
        ".o321k..........",
        ".o21k...........",
        "..kk............",
        "................",
    ]
    return render_grid(symmetrize_diagonal(raw), WOOD_PAL)


def make_small_wooden_gear_icon() -> Image.Image:
    # Reuse shared #234 template spur_gear_8
    grid = load_template("spur_gear_8")
    pal: Dict[str, RGB] = {
        "k": WOOD_PAL["o"],
        "o": WOOD_PAL["k"],
        "1": WOOD_PAL["1"],
        "2": WOOD_PAL["2"],
        "3": WOOD_PAL["3"],
        "4": WOOD_PAL["4"],
        "5": WOOD_PAL["5"],
    }
    return render_grid(grid, pal)


def make_large_wooden_gear_icon() -> Image.Image:
    # Larger 12-tooth wooden gear silhouette matching spur_gear_8 style (1px transparent margin)
    grid = [
        "................",
        ".....oo..oo.....",
        "....o54oo43k....",
        "..oo4433322kk...",
        ".o54332221121k..",
        ".o4322k22k111k..",
        "..o32k4321k1k...",
        ".o43223..1111k..",
        ".o33212..1111k..",
        "..o21k2111k1k...",
        ".o3211k11k111k..",
        ".o22111111111k..",
        "..kk1111111kk...",
        "....k11kk11k....",
        ".....kk..kk.....",
        "................",
    ]
    return render_grid(grid, LIGHT_WOOD_PAL)


def make_wooden_pulley_icon() -> Image.Image:
    grid = concentric_ring_grid(
        outer_r=6.2,
        inner_r=1.6,
        levels=("1", "2", "3", "4"),
        outer_lit="o",
        outer_dark="k",
        inner_edge="k",
        decorator=lambda x, y, dist, ch: "1" if 4.0 <= dist <= 5.0 else ch,
    )
    return render_grid(grid, WOOD_PAL)


def make_waterwheel_icon() -> Image.Image:
    # 8-paddle wooden waterwheel silhouette (1px transparent margin)
    grid = [
        "................",
        "......oooo......",
        "....oo5432kk....",
        "...o44332211k...",
        "..o54o3221k21k..",
        "..o432o43k111k..",
        ".o543o4321k111k.",
        ".o43223kk11111k.",
        ".o33212kk11111k.",
        ".o321k2111k111k.",
        "..o211k11k111k..",
        "..o21k1111k11k..",
        "...k11111111k...",
        "....kk1111kk....",
        "......kkkk......",
        "................",
    ]
    return render_grid(grid, WOOD_PAL)


def make_windmill_icon() -> Image.Image:
    # 4-blade canvas sail windmill on wooden spars (1px transparent margin)
    grid = [
        "................",
        ".oooo...........",
        ".o443o.....ooo..",
        "..o433o...o432k.",
        "..o3322o.o432k..",
        "...o3221o332k...",
        "....oo2132kk....",
        ".....o3221k.....",
        ".....o2111k.....",
        "....oo2112kk....",
        "...o432o1211k...",
        "..o432o.o1111k..",
        ".o432o...o1111k.",
        "..ooo.....k111k.",
        "...........kkkk.",
        "................",
    ]
    sail_pal: Dict[str, RGB] = {
        "k": (0x32, 0x26, 0x1A),
        "o": (0x54, 0x43, 0x2E),
        "1": (0x78, 0x62, 0x44),
        "2": (0x9C, 0x86, 0x62),
        "3": (0xBE, 0xAA, 0x84),
        "4": (0xD8, 0xC8, 0xA6),
    }
    return render_grid(grid, sail_pal)


def make_block_windmill_sail() -> Image.Image:
    img = Image.new("RGBA", (16, 16), (*CLOTH_BELT_PAL["3"], 255))
    px = img.load()
    for y in range(16):
        for x in range(16):
            if x == 0 or y == 0 or x == 15 or y == 15:
                col = WOOD_PAL["o"] if (x == 0 or y == 0) else WOOD_PAL["k"]
            elif x % 5 == 0 or y % 5 == 0:
                col = CLOTH_BELT_PAL["2"]
            elif (x + y) % 3 == 0:
                col = CLOTH_BELT_PAL["4"]
            else:
                col = CLOTH_BELT_PAL["3"]
            px[x, y] = (*col, 255)
    return img


def make_millstone_disc_icon() -> Image.Image:
    def groove(x: int, y: int, dist: float, ch: str) -> str:
        if 2.2 <= dist <= 5.4 and (x == 7 or x == 8 or y == 7 or y == 8):
            return "1"
        return ch

    grid = concentric_ring_grid(
        outer_r=6.5,
        inner_r=1.6,
        levels=("2", "3", "4", "5"),
        outer_lit="o",
        outer_dark="k",
        inner_edge="k",
        decorator=groove,
    )
    return render_grid(grid, STONE_PAL)


def make_plant_oil_icon() -> Image.Image:
    grid = [
        "................",
        "......oooo......",
        "......ohwk......",
        ".....oo21kk.....",
        "......o21k......",
        ".....o3221k.....",
        "....o3cbba1k....",
        "...o3cbbbaa1k...",
        "...o2cbbaaa1k...",
        "...o2bbbaaa1k...",
        "...o2baaaaa1k...",
        "...o12111111k...",
        "....k211111k....",
        ".....k1111k.....",
        "......kkkk......",
        "................",
    ]
    return render_grid(grid, OIL_FLASK_PAL)


def make_flint_saw_blade_icon() -> Image.Image:
    # 45-degree diagonal handheld saw blade (bottom-left handle -> top-right flint-toothed blade)
    grid = [
        "................",
        "...........oo...",
        "..........o32k..",
        ".........o32hgk.",
        "........o32hgfk.",
        ".......o32hgfk..",
        "......o32hgfk...",
        ".....o32hgfk....",
        "....o32hgfk.....",
        "...o32hgfk......",
        "...o2c1fk.......",
        "..o32c1k........",
        ".o3211k.........",
        ".o211k..........",
        "..kkk...........",
        "................",
    ]
    return render_grid(grid, FLINT_SAW_PAL)


# --- 16x16 Block Textures (full tile, opaque) ---

def make_block_wood_plank(pal: Dict[str, RGB], accent: RGB | None = None, border: bool = True, hole: bool = False) -> Image.Image:
    img = Image.new("RGBA", (16, 16), (*pal["3"], 255))
    px = img.load()
    for y in range(16):
        for x in range(16):
            # Subtle wood grain
            grain = ((x * 3 + y * 7) % 5)
            col = pal["3"] if grain < 2 else (pal["2"] if grain < 4 else pal["4"])
            if y % 4 == 0:
                col = pal["1"]
            if border and (x == 0 or y == 0 or x == 15 or y == 15):
                col = pal["o"] if (x == 0 or y == 0) else pal["k"]
            elif border and (x == 1 or y == 1 or x == 14 or y == 14):
                col = pal["2"]
            px[x, y] = (*col, 255)
    if accent is not None:
        for (ax, ay) in ((2, 2), (13, 2), (2, 13), (13, 13)):
            px[ax, ay] = (*accent, 255)
    if hole:
        for y in range(5, 11):
            for x in range(5, 11):
                if x in (5, 10) or y in (5, 10):
                    px[x, y] = (*pal["k"], 255)
                else:
                    px[x, y] = (*pal["1"], 255)
        for y in range(6, 10):
            for x in range(6, 10):
                px[x, y] = (*(accent if accent is not None else pal["4"]), 255)
    return img


def make_block_shaft_side() -> Image.Image:
    img = Image.new("RGBA", (16, 16), (*WOOD_PAL["3"], 255))
    px = img.load()
    for y in range(16):
        for x in range(16):
            if x % 4 == 0:
                col = WOOD_PAL["1"]
            elif x % 4 == 1:
                col = WOOD_PAL["4"]
            elif (x + y) % 5 == 0:
                col = WOOD_PAL["2"]
            else:
                col = WOOD_PAL["3"]
            px[x, y] = (*col, 255)
    return img


def make_block_shaft_end() -> Image.Image:
    img = Image.new("RGBA", (16, 16), (*LIGHT_WOOD_PAL["3"], 255))
    px = img.load()
    for y in range(16):
        for x in range(16):
            d = max(abs(x - 7.5), abs(y - 7.5))
            if d > 6.5:
                col = WOOD_PAL["k"]
            elif d > 4.5:
                col = WOOD_PAL["2"]
            elif d > 2.5:
                col = LIGHT_WOOD_PAL["4"]
            else:
                col = LIGHT_WOOD_PAL["2"]
            px[x, y] = (*col, 255)
    return img


def make_block_clutch_side() -> Image.Image:
    img = make_block_wood_plank(WOOD_PAL, accent=CLOTH_BELT_PAL["4"], border=True, hole=False)
    px = img.load()
    # Reddish/ochre shear pin band across center
    for y in range(6, 10):
        for x in range(2, 14):
            px[x, y] = (*(STEEL_PAL["2"] if y in (6, 9) else CLOTH_BELT_PAL["3"]), 255)
    return img


def make_block_millstone_top() -> Image.Image:
    img = Image.new("RGBA", (16, 16), (*STONE_PAL["3"], 255))
    px = img.load()
    for y in range(16):
        for x in range(16):
            d = ((x - 7.5) ** 2 + (y - 7.5) ** 2) ** 0.5
            if d > 7.4:
                col = WOOD_PAL["1"]
            elif d > 6.5:
                col = STONE_PAL["k"]
            elif d < 2.2:
                col = WOOD_PAL["4"] if d < 1.3 else STONE_PAL["k"]
            elif x in (7, 8) or y in (7, 8):
                col = STONE_PAL["1"]
            else:
                col = STONE_PAL["4"] if (x + y) % 3 == 0 else STONE_PAL["3"]
            px[x, y] = (*col, 255)
    return img


def make_block_millstone_side() -> Image.Image:
    img = Image.new("RGBA", (16, 16), (*STONE_PAL["3"], 255))
    px = img.load()
    for y in range(16):
        for x in range(16):
            if y in (0, 1, 14, 15):
                col = WOOD_PAL["2"] if y in (1, 14) else WOOD_PAL["k"]
            elif y == 8:
                col = STONE_PAL["k"]
            else:
                v = (x * 5 + y * 3) % 4
                col = STONE_PAL["2"] if v == 0 else (STONE_PAL["4"] if v == 3 else STONE_PAL["3"])
            px[x, y] = (*col, 255)
    return img


def make_block_sawmill_front() -> Image.Image:
    img = make_block_wood_plank(WOOD_PAL, accent=CLOTH_BELT_PAL["3"], border=True, hole=False)
    px = img.load()
    for y in range(4, 12):
        for x in range(3, 13):
            if y in (4, 11) or x in (3, 12):
                px[x, y] = (*WOOD_PAL["k"], 255)
            elif x in (7, 8):
                px[x, y] = (*(STONE_PAL["5"] if y % 2 == 0 else STONE_PAL["1"]), 255)
            else:
                px[x, y] = (*WOOD_PAL["1"], 255)
    return img


def make_block_bellows_front() -> Image.Image:
    img = make_block_wood_plank(WOOD_PAL, accent=CERAMIC_PAL["3"], border=True, hole=False)
    px = img.load()
    for y in range(5, 11):
        for x in range(5, 11):
            if x in (5, 10) or y in (5, 10):
                px[x, y] = (*CERAMIC_PAL["k"], 255)
            elif x in (7, 8) and y in (7, 8):
                px[x, y] = (*WOOD_PAL["k"], 255)
            else:
                px[x, y] = (*CERAMIC_PAL["3"], 255)
    return img


def make_block_bellows_side() -> Image.Image:
    img = make_block_wood_plank(WOOD_PAL, accent=None, border=True, hole=False)
    px = img.load()
    for y in range(3, 13):
        for x in range(2, 14):
            col = CLOTH_BELT_PAL["1"] if y % 2 == 0 else CLOTH_BELT_PAL["3"]
            px[x, y] = (*col, 255)
    return img


def make_block_pump_front() -> Image.Image:
    img = make_block_wood_plank(WOOD_PAL, accent=CERAMIC_PAL["2"], border=True, hole=False)
    px = img.load()
    for y in range(3, 14):
        for x in range(6, 10):
            col = CERAMIC_PAL["k"] if x in (6, 9) else CERAMIC_PAL["3"]
            px[x, y] = (*col, 255)
    for x in range(9, 14):
        px[x, 7] = (*CERAMIC_PAL["k"], 255)
        px[x, 8] = (*CERAMIC_PAL["2"], 255)
        px[x, 9] = (*CERAMIC_PAL["k"], 255)
    return img


def generate_all(sheet_out: Path | None) -> None:
    ITEM_OUT.mkdir(parents=True, exist_ok=True)
    BLOCK_OUT.mkdir(parents=True, exist_ok=True)

    item_sprites: Dict[str, Image.Image] = {
        "timber_board": make_timber_board(),
        "woven_belt": make_woven_belt(),
        "millstone_disc": make_millstone_disc_icon(),
        "plant_oil": make_plant_oil_icon(),
        "flint_saw_blade": make_flint_saw_blade_icon(),
        "wooden_mallet": make_wooden_mallet(),
        "hand_crank": make_hand_crank_icon(),
        "wooden_shaft": make_wooden_shaft_icon(),
        "small_wooden_gear": make_small_wooden_gear_icon(),
        "large_wooden_gear": make_large_wooden_gear_icon(),
        "wooden_pulley": make_wooden_pulley_icon(),
        "waterwheel": make_waterwheel_icon(),
        "windmill": make_windmill_icon(),
    }

    stats: Dict[str, Tuple[int, int, str]] = {}
    for name, img in item_sprites.items():
        n_colors, n_px, bbox = validate_sprite(name, img)
        stats[name] = (n_colors, n_px, f"{bbox}")
        img.save(ITEM_OUT / f"{name}.png")

    block_textures: Dict[str, Image.Image] = {
        "wooden_shaft": make_block_shaft_side(),
        "wooden_shaft_end": make_block_shaft_end(),
        "wooden_bearing_block": make_block_wood_plank(WOOD_PAL, accent=CLOTH_BELT_PAL["3"], border=True, hole=False),
        "wooden_bearing_block_end": make_block_wood_plank(WOOD_PAL, accent=LIGHT_WOOD_PAL["4"], border=True, hole=True),
        "salvaged_bearing_block": make_block_wood_plank(STEEL_PAL, accent=STEEL_PAL["r"], border=True, hole=False),
        "salvaged_bearing_block_end": make_block_wood_plank(STEEL_PAL, accent=STEEL_PAL["4"], border=True, hole=True),
        "wooden_gearbox": make_block_wood_plank(WOOD_PAL, accent=WOOD_PAL["1"], border=True, hole=False),
        "wooden_gearbox_port": make_block_wood_plank(WOOD_PAL, accent=LIGHT_WOOD_PAL["5"], border=True, hole=True),
        "salvaged_gearbox": make_block_wood_plank(STEEL_PAL, accent=STEEL_PAL["r"], border=True, hole=False),
        "salvaged_gearbox_port": make_block_wood_plank(STEEL_PAL, accent=STEEL_PAL["4"], border=True, hole=True),
        "wooden_clutch": make_block_clutch_side(),
        "wooden_clutch_end": make_block_wood_plank(WOOD_PAL, accent=CLOTH_BELT_PAL["4"], border=True, hole=True),
        "wooden_pulley_side": make_block_wood_plank(LIGHT_WOOD_PAL, accent=CLOTH_BELT_PAL["3"], border=True, hole=False),
        "wooden_pulley_end": make_block_shaft_end(),
        "wooden_gear_side": make_block_wood_plank(LIGHT_WOOD_PAL, accent=WOOD_PAL["k"], border=True, hole=False),
        "waterwheel_paddle": make_block_wood_plank(WOOD_PAL, accent=LIGHT_WOOD_PAL["4"], border=True, hole=False),
        "windmill_sail": make_block_windmill_sail(),
        "millstone_top": make_block_millstone_top(),
        "millstone_bottom": make_block_millstone_top(),
        "millstone_side": make_block_millstone_side(),
        "sawmill_front": make_block_sawmill_front(),
        "sawmill_side": make_block_wood_plank(WOOD_PAL, accent=CLOTH_BELT_PAL["3"], border=True, hole=True),
        "sawmill_top": make_block_wood_plank(LIGHT_WOOD_PAL, accent=STONE_PAL["3"], border=True, hole=False),
        "mechanical_bellows_front": make_block_bellows_front(),
        "mechanical_bellows_side": make_block_bellows_side(),
        "mechanical_bellows_back": make_block_wood_plank(WOOD_PAL, accent=LIGHT_WOOD_PAL["4"], border=True, hole=True),
        "mechanical_pump_front": make_block_pump_front(),
        "mechanical_pump_side": make_block_wood_plank(WOOD_PAL, accent=CERAMIC_PAL["3"], border=True, hole=True),
        "mechanical_pump_top": make_block_wood_plank(WOOD_PAL, accent=LIGHT_WOOD_PAL["4"], border=True, hole=True),
    }

    for name, img in block_textures.items():
        img.save(BLOCK_OUT / f"{name}.png")

    build_preview_sheet(
        item_sprites,
        stats,
        PREVIEW_PATH,
        title="Ashen Frontier Kinetics (#249/#252/#253) 16x16 Item Icons",
        cols=4,
        ja_names=JA_NAMES,
    )
    if sheet_out is not None:
        sheet_out.parent.mkdir(parents=True, exist_ok=True)
        build_preview_sheet(
            item_sprites,
            stats,
            sheet_out,
            title="Issue #253 Kinetics 16x16 Icons (ID + Japanese Name)",
            cols=4,
            ja_names=JA_NAMES,
        )
    print(f"Generated {len(item_sprites)} item icons and {len(block_textures)} block textures.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--sheet-out", type=Path, default=None)
    args = parser.parse_args()
    generate_all(args.sheet_out)
