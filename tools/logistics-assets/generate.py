#!/usr/bin/env python3
"""Deterministic 16x16 texture generator for modules/logistics (Issue #254).

Uses shared helpers (validate_sprite, build_preview_sheet, render_grid) from tools/item_templates/.
No external images or vanilla assets are copied.
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path
from typing import Dict, Tuple

from PIL import Image

REPO_ROOT = Path(__file__).resolve().parents[2]
TOOLS_DIR = REPO_ROOT / "tools"
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))

from item_templates import RGB, build_preview_sheet, render_grid, validate_sprite

ITEM_OUT = REPO_ROOT / "modules/logistics/src/main/resources/assets/ashen_frontier/textures/item"
BLOCK_OUT = REPO_ROOT / "modules/logistics/src/main/resources/assets/ashen_frontier/textures/block"
PREVIEW_PATH = Path(__file__).resolve().parent / "preview.png"

WOOD_PAL: Dict[str, RGB] = {
    "k": (0x2E, 0x1E, 0x13),
    "o": (0x4A, 0x31, 0x1F),
    "1": (0x64, 0x45, 0x2B),
    "2": (0x7E, 0x5A, 0x38),
    "3": (0x9A, 0x71, 0x48),
    "4": (0xB6, 0x8B, 0x5E),
    "5": (0xCF, 0xA6, 0x78),
}

CLOTH_BELT_PAL: Dict[str, RGB] = {
    "a": (0x36, 0x2E, 0x22),
    "b": (0x54, 0x48, 0x36),
    "c": (0x72, 0x63, 0x4A),
    "d": (0x8F, 0x7E, 0x60),
    "e": (0xAD, 0x9A, 0x78),
    "f": (0xC9, 0xB6, 0x92),
}

COMBINED_PAL: Dict[str, RGB] = {
    **WOOD_PAL,
    "c": (0x6F, 0x60, 0x48),  # woven belt dark
    "d": (0x92, 0x80, 0x61),  # woven belt mid
    "e": (0xB8, 0xA4, 0x81),  # woven belt light
    "s": (0x74, 0x7A, 0x82),  # stone counterweight mid
    "t": (0x9B, 0xA1, 0xA8),  # stone counterweight light
    "r": (0x8E, 0x4A, 0x32),  # cordage / latch accent
}

JA_NAMES: Dict[str, str] = {
    "wooden_crate": "木製運搬箱",
    "wooden_chute": "木製シュート",
    "belt_conveyor": "織布ベルトコンベア",
    "mechanical_sorter": "機械式仕分け器",
}


def make_wooden_crate_icon() -> Image.Image:
    grid = [
        "................",
        "..oooooooooooo..",
        ".o555444443332k.",
        ".o544333332211k.",
        ".o44o443322o21k.",
        ".o43o332211o21k.",
        ".o43o3r22r1o21k.",
        ".o33o221111o11k.",
        ".o33o222111o11k.",
        ".o32o2r11r1o11k.",
        ".o32o111111o11k.",
        ".o22o111111o11k.",
        ".o222221111111k.",
        ".o211111111111k.",
        "..kkkkkkkkkkkk..",
        "................",
    ]
    return render_grid(grid, COMBINED_PAL)


def make_wooden_chute_icon() -> Image.Image:
    grid = [
        "................",
        ".oooooooooooooo.",
        ".o554443332211k.",
        ".o443322211111k.",
        "..o4332211111k..",
        "..o432211111k...",
        "...o3221111k....",
        "...o321r11k.....",
        "....o2111k......",
        "....o2111k......",
        "....o2111k......",
        "....o2111k......",
        "....o1111k......",
        "....o1111k......",
        ".....kkkk.......",
        "................",
    ]
    return render_grid(grid, COMBINED_PAL)


def make_belt_conveyor_icon() -> Image.Image:
    grid = [
        "................",
        "................",
        "................",
        "................",
        "...oooooooooo...",
        "..oeeeeddddcck..",
        ".oeeeedddccc22k.",
        ".odddccc221111k.",
        ".o43o32o32o211k.",
        ".o432222222111k.",
        ".o322111111111k.",
        "..kkkkkkkkkkkk..",
        "................",
        "................",
        "................",
        "................",
    ]
    return render_grid(grid, COMBINED_PAL)


def make_mechanical_sorter_icon() -> Image.Image:
    grid = [
        "................",
        "..oooooooooooo..",
        ".o544333222111k.",
        ".o43o332221o11k.",
        ".o43o322211o11k.",
        ".o33o22tt11o11k.",
        ".o32o2tss11o11k.",
        ".o32o22ss11o11k.",
        ".o32o2r22r1o11k.",
        ".o22o21oo11o11k.",
        ".o22o11oo11o11k.",
        ".o21o11oo11o11k.",
        ".o21111oo11111k.",
        ".o11111oo11111k.",
        "..kkkkk..kkkkk..",
        "................",
    ]
    return render_grid(grid, COMBINED_PAL)


def make_wood_panel(frame: bool = True, diagonal: bool = False, slat_band: bool = False, accent: RGB | None = None) -> Image.Image:
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 255))
    px = img.load()
    for y in range(16):
        for x in range(16):
            if frame and (x in (0, 15) or y in (0, 15)):
                col = WOOD_PAL["o"] if (x == 0 or y == 0) else WOOD_PAL["k"]
            elif frame and (x in (1, 14) or y in (1, 14)):
                col = WOOD_PAL["4"] if (x == 1 or y == 1) else WOOD_PAL["1"]
            elif diagonal and abs(x - y) <= 1 and 2 <= x <= 13:
                col = WOOD_PAL["4"] if x <= y else WOOD_PAL["2"]
            elif slat_band and y in (7, 8):
                col = accent if accent else WOOD_PAL["1"]
            else:
                plank = (y // 4) % 2
                grain = (x + y * 3) % 5 == 0
                if y % 4 == 0:
                    col = WOOD_PAL["1"]
                elif plank == 0:
                    col = WOOD_PAL["4"] if grain else WOOD_PAL["3"]
                else:
                    col = WOOD_PAL["3"] if grain else WOOD_PAL["2"]
            px[x, y] = (*col, 255)
    return img


def make_belt_top() -> Image.Image:
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 255))
    px = img.load()
    for y in range(16):
        for x in range(16):
            if x in (0, 15):
                col = WOOD_PAL["o"] if x == 0 else WOOD_PAL["k"]
            elif x in (1, 14):
                col = WOOD_PAL["3"]
            elif y % 4 == 0:
                col = CLOTH_BELT_PAL["b"]
            elif (x + y) % 2 == 0:
                col = CLOTH_BELT_PAL["e"]
            else:
                col = CLOTH_BELT_PAL["d"]
            px[x, y] = (*col, 255)
    return img


def make_belt_side() -> Image.Image:
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 255))
    px = img.load()
    for y in range(16):
        for x in range(16):
            if y < 3:
                col = CLOTH_BELT_PAL["e"] if y == 0 else CLOTH_BELT_PAL["c"]
            elif y in (3, 15):
                col = WOOD_PAL["k"]
            elif x in (2, 3, 12, 13) and 5 <= y <= 13:
                col = WOOD_PAL["5"] if x in (2, 12) else WOOD_PAL["1"]
            else:
                col = WOOD_PAL["3"] if y % 2 == 0 else WOOD_PAL["2"]
            px[x, y] = (*col, 255)
    return img


def make_sorter_port(accent: RGB) -> Image.Image:
    img = make_wood_panel(frame=True, diagonal=False)
    px = img.load()
    for y in range(5, 11):
        for x in range(5, 11):
            if x in (5, 10) or y in (5, 10):
                px[x, y] = (*accent, 255)
            else:
                px[x, y] = (*WOOD_PAL["k"], 255)
    return img


def generate_all(sheet_out: Path | None) -> None:
    ITEM_OUT.mkdir(parents=True, exist_ok=True)
    BLOCK_OUT.mkdir(parents=True, exist_ok=True)

    item_sprites: Dict[str, Image.Image] = {
        "wooden_crate": make_wooden_crate_icon(),
        "wooden_chute": make_wooden_chute_icon(),
        "belt_conveyor": make_belt_conveyor_icon(),
        "mechanical_sorter": make_mechanical_sorter_icon(),
    }

    stats: Dict[str, Tuple[int, int, str]] = {}
    for name, img in item_sprites.items():
        n_colors, n_px, bbox = validate_sprite(name, img)
        stats[name] = (n_colors, n_px, f"{bbox}")
        img.save(ITEM_OUT / f"{name}.png")

    block_textures: Dict[str, Image.Image] = {
        "wooden_crate_side": make_wood_panel(frame=True, diagonal=True),
        "wooden_crate_top": make_wood_panel(frame=True, slat_band=True, accent=COMBINED_PAL["r"]),
        "wooden_chute_side": make_wood_panel(frame=True, slat_band=True, accent=WOOD_PAL["k"]),
        "wooden_chute_top": make_sorter_port(WOOD_PAL["4"]),
        "wooden_chute_closed": make_wood_panel(frame=True, slat_band=True, accent=COMBINED_PAL["r"]),
        "belt_conveyor_top": make_belt_top(),
        "belt_conveyor_side": make_belt_side(),
        "mechanical_sorter_top": make_sorter_port(COMBINED_PAL["t"]),
        "mechanical_sorter_side": make_wood_panel(frame=True, slat_band=True, accent=COMBINED_PAL["s"]),
        "mechanical_sorter_front": make_sorter_port(WOOD_PAL["5"]),
        "mechanical_sorter_branch": make_sorter_port(COMBINED_PAL["r"]),
    }

    for name, img in block_textures.items():
        img.save(BLOCK_OUT / f"{name}.png")

    build_preview_sheet(
        item_sprites,
        stats,
        PREVIEW_PATH,
        title="Ashen Frontier Logistics (#254) 16x16 Item Icons",
        cols=4,
        ja_names=JA_NAMES,
    )
    if sheet_out is not None:
        sheet_out.parent.mkdir(parents=True, exist_ok=True)
        build_preview_sheet(
            item_sprites,
            stats,
            sheet_out,
            title="Issue #254 Logistics 16x16 Icons (ID + Japanese Name)",
            cols=4,
            ja_names=JA_NAMES,
        )
    print(f"Generated {len(item_sprites)} item icons and {len(block_textures)} block textures.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--sheet-out", type=Path, default=None)
    args = parser.parse_args()
    generate_all(args.sheet_out)
