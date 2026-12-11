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

JA_NAMES: Dict[str, str] = {
    "timber_board": "整材板",
    "woven_belt": "織布伝動ベルト",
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
        "..oo44o32k21kk..",
        ".o54o232211k21k.",
        ".o4322o43k1111k.",
        "o54o2o4321k1k11k",
        "o432243kk111111k",
        "o332132kk111111k",
        "o32o1k2111k1k11k",
        ".o2111k11k1111k.",
        ".o21k111111k11k.",
        "..kk11k11k11kk..",
        "....kk1111kk....",
        "......kkkk......",
        "................",
    ]
    # Enforce 1px transparent margin (cols 0 and 15 must be '.')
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


def generate_all(sheet_out: Path | None) -> None:
    ITEM_OUT.mkdir(parents=True, exist_ok=True)
    BLOCK_OUT.mkdir(parents=True, exist_ok=True)

    item_sprites: Dict[str, Image.Image] = {
        "timber_board": make_timber_board(),
        "woven_belt": make_woven_belt(),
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
    }

    for name, img in block_textures.items():
        img.save(BLOCK_OUT / f"{name}.png")

    build_preview_sheet(
        item_sprites,
        stats,
        PREVIEW_PATH,
        title="Ashen Frontier Kinetics (#249) 16x16 Item Icons",
        cols=4,
        ja_names=JA_NAMES,
    )
    if sheet_out is not None:
        build_preview_sheet(
            item_sprites,
            stats,
            sheet_out,
            title="Issue #249 Kinetics 16x16 Icons (ID + Japanese Name)",
            cols=4,
            ja_names=JA_NAMES,
        )
    print(f"Generated {len(item_sprites)} item icons and {len(block_textures)} block textures.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--sheet-out", type=Path, default=None)
    args = parser.parse_args()
    generate_all(args.sheet_out)
