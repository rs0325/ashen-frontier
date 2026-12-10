#!/usr/bin/env python3
"""Deterministic 16x16 pixel-art generator for modules/primitive item textures.

Generates all 16 item textures in:
  modules/primitive/src/main/resources/assets/ashen_frontier/textures/item/
and a verification preview sheet in:
  tools/primitive-assets/preview.png

No external images, vanilla assets, or network APIs are used.
Requires only Pillow 13.0.0.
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
    build_comparison_sheet,
    build_preview_sheet,
    load_template,
    render_grid,
    symmetrize_diagonal,
    validate_sprite,
)

OUT_DIR = REPO_ROOT / "modules/primitive/src/main/resources/assets/ashen_frontier/textures/item"
PREVIEW_PATH = Path(__file__).resolve().parent / "preview.png"

# --- Palettes (hue-shifted stepped ramps, material-colored cel-out outlines) ---

# Stone / flint (cool-neutral stepped ramp, 6 shades)
STONE_PALETTE: Dict[str, RGB] = {
    "k": (0x2A, 0x2D, 0x32),  # darkest outline (shadow side)
    "o": (0x40, 0x44, 0x4A),  # light outline (lit side)
    "s": (0x58, 0x5C, 0x62),  # shadow
    "m": (0x76, 0x7A, 0x80),  # midtone
    "l": (0x95, 0x99, 0x9D),  # light
    "h": (0xBA, 0xBE, 0xC0),  # sharp edge highlight
}

# Warm river-cobble cortex accents (for chopper heel)
COBBLE_PALETTE: Dict[str, RGB] = {
    **STONE_PALETTE,
    "c": (0x5E, 0x55, 0x4B),  # cobble shadow
    "r": (0x78, 0x6D, 0x5F),  # cobble mid
    "t": (0x91, 0x84, 0x74),  # cobble light
}

# Wood handle / stick (warm brown stepped ramp, 5 shades)
WOOD_PALETTE: Dict[str, RGB] = {
    "K": (0x34, 0x22, 0x16),  # darkest outline
    "O": (0x4E, 0x34, 0x21),  # light outline
    "S": (0x70, 0x4E, 0x31),  # shadow
    "M": (0x8E, 0x66, 0x41),  # midtone
    "L": (0xAC, 0x80, 0x54),  # highlight
}

# Fiber lashing / cordage (warm straw/ochre, 3-6 shades)
FIBER_LASH_PALETTE: Dict[str, RGB] = {
    "e": (0x52, 0x44, 0x2C),  # fiber shadow
    "f": (0x92, 0x7D, 0x52),  # fiber mid
    "g": (0xBA, 0xA3, 0x70),  # fiber highlight
}

CORDAGE_PALETTE: Dict[str, RGB] = {
    "k": (0x38, 0x2E, 0x1D),  # darkest outline
    "o": (0x52, 0x44, 0x2C),  # light outline
    "s": (0x70, 0x5E, 0x3E),  # shadow
    "m": (0x92, 0x7D, 0x52),  # midtone
    "l": (0xBA, 0xA3, 0x70),  # light
    "h": (0xD4, 0xBE, 0x8A),  # highlight
}

CLOTH_PALETTE: Dict[str, RGB] = {
    "k": (0x3C, 0x34, 0x26),  # darkest outline
    "o": (0x58, 0x4C, 0x38),  # light outline
    "s": (0x78, 0x69, 0x4E),  # shadow / weave dark
    "m": (0x99, 0x87, 0x66),  # midtone
    "l": (0xB8, 0xA4, 0x80),  # light / weave bright
    "h": (0xD1, 0xBF, 0x9B),  # highlight fold
}

TINDER_PALETTE: Dict[str, RGB] = {
    "k": (0x3B, 0x2B, 0x18),  # darkest outline
    "o": (0x57, 0x41, 0x24),  # light outline
    "s": (0x75, 0x59, 0x33),  # shadow
    "m": (0x96, 0x74, 0x46),  # midtone
    "l": (0xB5, 0x90, 0x5B),  # light
    "h": (0xCF, 0xA9, 0x72),  # highlight wisp
}

# Pottery 3 stages (matching sample ceramic_pot 8-color structure)
GREEN_CLAY_PALETTE: Dict[str, RGB] = {
    "a": (0x1B, 0x1F, 0x22),  # interior cavity
    "b": (0x25, 0x2A, 0x2E),  # darkest outline
    "c": (0x32, 0x38, 0x3D),  # deep shadow
    "d": (0x3E, 0x46, 0x4C),  # light outline
    "e": (0x52, 0x5B, 0x63),  # shadow
    "f": (0x69, 0x74, 0x7D),  # midtone
    "g": (0x83, 0x8E, 0x97),  # light
    "h": (0x9E, 0xA9, 0xB2),  # wet specular highlight
}

DRIED_CLAY_PALETTE: Dict[str, RGB] = {
    "a": (0x2B, 0x22, 0x17),  # interior cavity
    "b": (0x3B, 0x30, 0x21),  # darkest outline
    "c": (0x4D, 0x3F, 0x2C),  # deep shadow
    "d": (0x5C, 0x4C, 0x36),  # light outline
    "e": (0x7A, 0x66, 0x4A),  # shadow
    "f": (0x99, 0x82, 0x60),  # midtone
    "g": (0xB5, 0x9D, 0x78),  # light
    "h": (0xCE, 0xB7, 0x91),  # highlight
}

FIRED_CLAY_PALETTE: Dict[str, RGB] = {
    "a": (0x28, 0x17, 0x12),  # interior cavity / bottom soot
    "b": (0x36, 0x1E, 0x15),  # darkest outline / soot
    "c": (0x44, 0x27, 0x1D),  # deep shadow
    "d": (0x54, 0x2F, 0x21),  # light outline
    "e": (0x72, 0x40, 0x2C),  # shadow
    "f": (0x94, 0x58, 0x3D),  # midtone
    "g": (0xB3, 0x71, 0x4F),  # light
    "h": (0xCE, 0x8E, 0x68),  # highlight
}

HAFTED_TOOL_PALETTE: Dict[str, RGB] = {
    **STONE_PALETTE,
    **WOOD_PALETTE,
    **FIBER_LASH_PALETTE,
}

DIGGING_STICK_PALETTE: Dict[str, RGB] = {
    **WOOD_PALETTE,
    "T": (0x3C, 0x26, 0x19),  # fire-hardened tip outline
    "P": (0x5E, 0x3E, 0x27),  # fire-hardened tip body
}

FIRE_DRILL_PALETTE: Dict[str, RGB] = {
    **WOOD_PALETTE,
    **FIBER_LASH_PALETTE,
    "C": (0x24, 0x19, 0x14),  # charred drill tip
}

# --- 16x16 Pixel Art Grids ('.' = transparent) ---

POT_GRID: List[str] = load_template("pottery_pot")


ITEM_SPECS: Dict[str, Tuple[Dict[str, RGB], List[str]]] = {
    # 1. Lithics (3)
    "chopper": (
        COBBLE_PALETTE,
        [
            "................",
            "................",
            ".....oooooo.....",
            "...oohhhllsoo...",
            "..oohhhllmmssk..",
            "..ohhlmmmsrrck..",
            ".oohlmmssrrccck.",
            ".ohlmmssrrtrcck.",
            ".ohmmssrrttrcck.",
            "..omssrrttrccck.",
            "..kssrrttrccck..",
            "...krrttrccck...",
            "....kcccccck....",
            ".....kkkkkk.....",
            "................",
            "................",
        ],
    ),
    # Biface: diagonal symmetric along x + y = 15: (x, y) == (15 - y, 15 - x)
    "biface": (
        STONE_PALETTE,
        symmetrize_diagonal([
            "................",
            "............oo..",
            "...........ohho.",
            ".........oohlh..",
            "........ohlml...",
            ".......ohlms....",
            "......ohlmm.....",
            ".....ohlms......",
            "....oohlmm......",
            "....ohlms.......",
            "...khlms........",
            "..kklms.........",
            "..ksmm..........",
            ".kkml...........",
            ".kk.............",
            "................",
        ]),
    ),
    "stone_flake": (
        STONE_PALETTE,
        [
            "................",
            "................",
            ".......ooo......",
            ".....oohhlo.....",
            "....ohhhllmo....",
            "...oohhllmmsk...",
            "..oohhllmmssk...",
            "..ohlmmssskk....",
            "...olmmsskk.....",
            "....ommssk......",
            ".....omsk.......",
            "......okk.......",
            ".......k........",
            "................",
            "................",
            "................",
        ],
    ),
    # 2. Hafted & Stick Tools (4, all 45° bottom-left handle -> top-right head)
    "hafted_axe": (
        HAFTED_TOOL_PALETTE,
        [
            "................",
            "......oooo......",
            "....oohhlkOD....".replace("D", "O"),
            "...ohhhllmsfgK..",
            "..ohhllmsfegfk..",
            "..ohlmsseefek...",
            "..ohlmskkgfms...",
            "...ohhsfkkSmss..",
            "....ook.OMSKkk..",
            ".......OMSK.....",
            "......OMSK......",
            ".....OMSK.......",
            "....OMSK........",
            "...OMSK.........",
            "..KMLK..........",
            "................",
        ],
    ),
    "stone_adze": (
        HAFTED_TOOL_PALETTE,
        [
            "................",
            ".......oooo.....",
            "......ohhlmo....",
            ".....ohhlmmsko..",
            "....oohllmfgKO..",
            "....ohlmmefgK...",
            ".....ookegfOK...",
            ".......OMSK.....",
            "......OMSK......",
            ".....OMSK.......",
            "....OMSK........",
            "...OMSK.........",
            "..OMSK..........",
            ".OMSK...........",
            ".KMK............",
            "................",
        ],
    ),
    # Digging stick: diagonal symmetric along x + y = 15
    "digging_stick": (
        DIGGING_STICK_PALETTE,
        symmetrize_diagonal([
            "................",
            ".............TT.",
            "............TPP.",
            "...........TPP..",
            "..........OPM...",
            ".........OML....",
            "........OMS.....",
            ".......OML......",
            "......OMS.......",
            ".....OML........",
            "....OMS.........",
            "...OML..........",
            "..OMS...........",
            ".OLM............",
            ".KK.............",
            "................",
        ]),
    ),
    "fire_drill": (
        FIRE_DRILL_PALETTE,
        [
            "................",
            "......OOO...OO..",
            "....OOOMK..OCCK.",
            "...OMSK.f.OMCK..",
            "..OMSK..fOMSK...",
            "..OSK..gOMSK....",
            ".OMK..gOMSK.....",
            ".OSK.fOMSK......",
            ".OSKfOMSK.......",
            ".OMfOMSK........",
            "..fOMSK.........",
            "..OMSK..........",
            ".OMSK...........",
            ".OLK............",
            ".KK.............",
            "................",
        ],
    ),
    # 3. Wood & Fiber Materials (4)
    # Tool handle: diagonal symmetric along x + y = 15
    "tool_handle": (
        WOOD_PALETTE,
        symmetrize_diagonal([
            "................",
            "............OO..",
            "...........OLL..",
            "..........OLM...",
            ".........OML....",
            "........OMS.....",
            ".......OML......",
            "......OMS.......",
            ".....OML........",
            "....OMS.........",
            "...OML..........",
            "..OMS...........",
            ".OLM............",
            ".OL.............",
            ".K..............",
            "................",
        ]),
    ),
    "cordage": (
        CORDAGE_PALETTE,
        [
            "................",
            "................",
            ".....oooooo.....",
            "...oohlllmmmo...",
            "..ohhlmkksmmlo..",
            ".oohlmk..ksmlmo.",
            ".ohlmk.oo.ksmmo.",
            ".ollmoohhmosmmk.",
            ".osmlmllmlssmmk.",
            "..kssmmmmssssk..",
            "...kksssssskk...",
            "....omlkkmmlo...",
            "....ksk..ksk....",
            "..........kk....",
            "................",
            "................",
        ],
    ),
    "fiber_cloth": (
        CLOTH_PALETTE,
        [
            "................",
            "................",
            "....oooooooo....",
            "...ohhllmmllo...",
            "..ohlmlmlmlmso..",
            "..omlmlmlmlmsk..",
            "..olmlmlmlmlsk..",
            "..omlmlmlmlmsk..",
            "..olmlmlmlmlsk..",
            "..omlmlmlmlmsk..",
            "..ossmsmsmsssk..",
            "..kskkskkskksk..",
            "...k..k..k..k...",
            "................",
            "................",
            "................",
        ],
    ),
    "tinder": (
        TINDER_PALETTE,
        [
            "................",
            ".......oo.......",
            ".....oohho..oo..",
            "....ohhllmoohlo.",
            "..oohllmmsshlmo.",
            ".ohhllmmssmlmsk.",
            ".ohlmssmmllmskk.",
            "..ksmmllmmssko..",
            ".oohlmmssmmllmo.",
            "..kssmmssssskk..",
            "...kkssmmsskk...",
            "....ksk..ksk....",
            "................",
            "................",
            "................",
            "................",
        ],
    ),
    # 4. Low-Temperature Pottery (5)
    "green_pot": (GREEN_CLAY_PALETTE, POT_GRID),
    "dried_pot": (DRIED_CLAY_PALETTE, POT_GRID),
    "ceramic_pot": (FIRED_CLAY_PALETTE, POT_GRID),
    "ceramic_lid": (
        FIRED_CLAY_PALETTE,
        [
            "................",
            "................",
            "................",
            "......dddd......",
            ".....dhggfb.....",
            "....ddhggfbb....",
            "..ddhhgfffeeed..",
            ".dhhgggfffffeeb.",
            ".dgfffffeeeeebb.",
            "..deeeeeeeeeeb..",
            "...dbbbbbbbbd...",
            ".....bbbbbb.....",
            "................",
            "................",
            "................",
            "................",
        ],
    ),
    "ceramic_tube": (
        FIRED_CLAY_PALETTE,
        [
            "................",
            "................",
            ".........dddd...",
            ".......ddhhggb..",
            "......dhhgaaacb.",
            ".....dhhggaaacb.",
            "....dhhggfaaacb.",
            "...dhhggffeeebb.",
            "..dhhggffeeebb..",
            "..dgggffeeebb...",
            "..dgfffeeebb....",
            "...deeeeebb.....",
            "....bbbbbb......",
            "................",
            "................",
            "................",
        ],
    ),
}

SYMMETRIC_ITEMS = {"tool_handle", "digging_stick", "biface"}


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--comparison-before", type=Path, default=None)
    parser.add_argument("--comparison-out", type=Path, default=None)
    args = parser.parse_args()

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    rendered: Dict[str, Image.Image] = {}
    stats: Dict[str, Tuple[int, int, str]] = {}
    hashes: Dict[str, str] = {}

    for name, (palette, grid) in ITEM_SPECS.items():
        img = render_grid(grid, palette)
        n_colors, n_px, digest = validate_sprite(
            name,
            img,
            hashes=hashes,
            symmetric_diagonal=name in SYMMETRIC_ITEMS,
        )
        rendered[name] = img
        stats[name] = (n_colors, n_px, digest)
        img.save(OUT_DIR / f"{name}.png", format="PNG")

    build_preview_sheet(
        rendered,
        stats,
        PREVIEW_PATH,
        title="Ashen Frontier - modules/primitive 16x16 Item Textures (16 items)",
    )

    if args.comparison_before and args.comparison_out:
        entries = [
            (name, name, Image.open(args.comparison_before / f"{name}.png"), img)
            for name, img in rendered.items()
        ]
        build_comparison_sheet(
            entries,
            args.comparison_out,
            title="Primitive 16 Items: Before (Left) vs After (Right)",
        )

    print(f"Generated {len(rendered)} textures in {OUT_DIR}")
    print(f"Generated preview sheet at {PREVIEW_PATH}")


if __name__ == "__main__":
    main()
