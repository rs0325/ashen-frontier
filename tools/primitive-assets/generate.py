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
import hashlib
from pathlib import Path
from typing import Dict, List, Tuple

from PIL import Image, ImageDraw, ImageFont

REPO_ROOT = Path(__file__).resolve().parents[2]
OUT_DIR = REPO_ROOT / "modules/primitive/src/main/resources/assets/ashen_frontier/textures/item"
PREVIEW_PATH = Path(__file__).resolve().parent / "preview.png"

RGB = Tuple[int, int, int]
RGBA = Tuple[int, int, int, int]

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

POT_GRID: List[str] = [
    "................",
    "................",
    ".....dddddd.....",
    "...ddhhgghhbb...",
    "...dhaacccafb...",
    "..ddhhhgghhfdd..",
    ".dhghggffffee fb".replace(" ", ""),
    ".dgfgggffffee bb".replace(" ", ""),
    "..dgggffffeeeb..",
    "..dgggffffeeeb..",
    "..dggfffffeeeb..",
    "...dggffffeeeb..",
    "...degfffeeeb...",
    "....deeeeeeb....",
    ".....bbbbbb.....",
    "................",
]

# Fired ceramic_pot has subtle bottom soot ('c'/'b') matching sample
CERAMIC_POT_GRID: List[str] = [
    "................",
    "................",
    ".....dddddd.....",
    "...ddhhgghhbb...",
    "...dhaacccafb...",
    "..ddhhhgghhfdd..",
    ".dhghggfffeefb..",
    ".dgfgggfffeebb..",
    "..dgggffffeeeb..",
    "..dgggffffeeeb..",
    "..dggfffffeeeb..",
    "...dggffffeeeb..",
    "...degfffeeeb...",
    "....deeeeeeb....",
    ".....bbbbbb.....",
    "................",
]

# Green & dried pots share the same clean hollow pot silhouette without firing soot
GREEN_POT_GRID: List[str] = [
    "................",
    "................",
    ".....dddddd.....",
    "...ddhhgghhbb...",
    "...dhaacccafb...",
    "..ddhhhgghhfdd..",
    ".dhghggfffeefb..",
    ".dgfgggfffeebb..",
    "..dgggffffeeeb..",
    "..dgggffffeeeb..",
    "..dggfffffeeeb..",
    "...dggffffeeeb..",
    "...degfffeeeb...",
    "....deeeefeed...",
    ".....bbbbbb.....",
    "................",
]

DRIED_POT_GRID: List[str] = [
    "................",
    "................",
    ".....dddddd.....",
    "...ddhhgghhbb...",
    "...dhaacccafb...",
    "..ddhhhgghhfdd..",
    ".dhghggfffeefb..",
    ".dgfgggfffeebb..",
    "..dgggffffeeeb..",
    "..dgggffffeeeb..",
    "..dggfffffeeeb..",
    "...dggffffeeeb..",
    "...degfffeeeb...",
    "....deeeeeeb....",
    ".....bbbbbb.....",
    "................",
]

def symmetrize_diagonal(grid: List[str]) -> List[str]:
    """Mirror upper-left triangle (x + y < 15) across x + y = 15 onto lower-right."""
    rows = [list(r) for r in grid]
    for y in range(16):
        for x in range(16):
            if x + y < 15:
                rows[15 - x][15 - y] = rows[y][x]
    return ["".join(r) for r in rows]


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
    "green_pot": (GREEN_CLAY_PALETTE, GREEN_POT_GRID),
    "dried_pot": (DRIED_CLAY_PALETTE, DRIED_POT_GRID),
    "ceramic_pot": (FIRED_CLAY_PALETTE, CERAMIC_POT_GRID),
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


def render_item(palette: Dict[str, RGB], grid: List[str]) -> Image.Image:
    assert len(grid) == 16, f"Expected 16 rows, got {len(grid)}"
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    for y, row in enumerate(grid):
        assert len(row) == 16, f"Row {y} has length {len(row)}"
        for x, ch in enumerate(row):
            if ch != ".":
                r, g, b = palette[ch]
                px[x, y] = (r, g, b, 255)
    return img


def enforce_diagonal_symmetry(img: Image.Image) -> Image.Image:
    """Verify diagonal symmetry across x + y = 15: (x, y) == (15 - y, 15 - x)."""
    px = img.load()
    mismatches = []
    for y in range(16):
        for x in range(16):
            sx, sy = 15 - y, 15 - x
            if px[x, y] != px[sx, sy]:
                mismatches.append(((x, y), px[x, y], (sx, sy), px[sx, sy]))
    if mismatches:
        raise ValueError(f"Diagonal symmetry violation (first 5): {mismatches[:5]}")
    return img


def validate_item(name: str, img: Image.Image) -> Tuple[int, int, str]:
    assert img.size == (16, 16), f"{name}: size {img.size}"
    px = img.load()
    colors = set()
    min_x, min_y, max_x, max_y = 16, 16, -1, -1
    opaque_count = 0
    for y in range(16):
        for x in range(16):
            r, g, b, a = px[x, y]
            assert a in (0, 255), f"{name}: non-binary alpha {a} at ({x},{y})"
            if a == 255:
                assert (r, g, b) != (0, 0, 0), f"{name}: pure black pixel at ({x},{y})"
                colors.add((r, g, b))
                opaque_count += 1
                min_x = min(min_x, x)
                min_y = min(min_y, y)
                max_x = max(max_x, x)
                max_y = max(max_y, y)
    assert 1 <= min_x and max_x <= 14 and 1 <= min_y and max_y <= 14, (
        f"{name}: bbox ({min_x},{min_y})..({max_x},{max_y}) violates 1px margin"
    )
    assert 5 <= len(colors) <= 16, f"{name}: color count {len(colors)} out of [5..16]"
    if name in SYMMETRIC_ITEMS:
        enforce_diagonal_symmetry(img)
    digest = hashlib.sha256(img.tobytes()).hexdigest()
    return len(colors), opaque_count, digest


def draw_checkerboard(size: int, cell: int = 8) -> Image.Image:
    bg = Image.new("RGBA", (size, size))
    px = bg.load()
    c1 = (54, 57, 63, 255)
    c2 = (68, 72, 80, 255)
    for y in range(size):
        for x in range(size):
            px[x, y] = c1 if ((x // cell) + (y // cell)) % 2 == 0 else c2
    return bg


def build_preview(items: Dict[str, Image.Image], stats: Dict[str, Tuple[int, int, str]], out_path: Path) -> None:
    cols = 4
    rows = (len(items) + cols - 1) // cols
    cell_w, cell_h = 220, 148
    pad = 16
    header_h = 36
    w = cols * cell_w + pad * 2
    h = rows * cell_h + pad * 2 + header_h
    sheet = Image.new("RGBA", (w, h), (30, 32, 36, 255))
    draw = ImageDraw.Draw(sheet)
    font = ImageFont.load_default()
    draw.text(
        (pad, 12),
        "Ashen Frontier - modules/primitive 16x16 Item Textures (16 items)",
        fill=(235, 238, 242, 255),
        font=font,
    )

    zoom_px = 80  # 5x of 16x16
    for idx, (name, img) in enumerate(items.items()):
        r_idx, c_idx = divmod(idx, cols)
        x0 = pad + c_idx * cell_w
        y0 = header_h + pad + r_idx * cell_h
        n_colors, n_px, _ = stats[name]
        draw.text((x0, y0), f"{name}", fill=(245, 220, 140, 255), font=font)
        draw.text((x0, y0 + 13), f"{n_colors} colors / {n_px} px", fill=(170, 210, 175, 255), font=font)

        # Zoomed checkered tile
        chk = draw_checkerboard(zoom_px, cell=10)
        zoomed = img.resize((zoom_px, zoom_px), Image.Resampling.NEAREST)
        chk.alpha_composite(zoomed)
        sheet.alpha_composite(chk, (x0, y0 + 28))

        # Native 16x16 slot
        slot = Image.new("RGBA", (24, 24), (139, 139, 139, 255))
        slot.alpha_composite(img, (4, 4))
        sheet.alpha_composite(slot, (x0 + zoom_px + 12, y0 + 52))

        # Palette swatches
        pal_cols = sorted({c[:3] for c in img.get_flattened_data() if c[3] > 0})
        for p_i, rgb in enumerate(pal_cols[:16]):
            sx = x0 + (p_i % 8) * 11
            sy = y0 + 28 + zoom_px + 6 + (p_i // 8) * 11
            draw.rectangle([sx, sy, sx + 9, sy + 9], fill=(*rgb, 255), outline=(20, 20, 22, 255))

    out_path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(out_path)


def build_comparison(
    before_dir: Path, after_items: Dict[str, Image.Image], stats: Dict[str, Tuple[int, int, str]], out_path: Path
) -> None:
    cols = 4
    rows = (len(after_items) + cols - 1) // cols
    cell_w, cell_h = 260, 145
    pad = 16
    header_h = 36
    w = cols * cell_w + pad * 2
    h = rows * cell_h + pad * 2 + header_h
    sheet = Image.new("RGBA", (w, h), (26, 28, 32, 255))
    draw = ImageDraw.Draw(sheet)
    font = ImageFont.load_default()
    draw.text(
        (pad, 12),
        "Primitive 16 Items: Before (Left) vs After (Right)",
        fill=(235, 238, 242, 255),
        font=font,
    )

    zoom_px = 80
    for idx, (name, after_img) in enumerate(after_items.items()):
        r_idx, c_idx = divmod(idx, cols)
        x0 = pad + c_idx * cell_w
        y0 = header_h + pad + r_idx * cell_h
        n_colors, n_px, _ = stats[name]

        before_path = before_dir / f"{name}.png"
        before_img = Image.open(before_path).convert("RGBA")
        b_colors = len({c[:3] for c in before_img.get_flattened_data() if c[3] > 0})
        draw.text((x0, y0), f"{name}", fill=(245, 220, 140, 255), font=font)
        draw.text((x0, y0 + 13), f"{b_colors}c -> {n_colors}c ({n_px}px)", fill=(170, 210, 175, 255), font=font)

        chk_b = draw_checkerboard(zoom_px, cell=10)
        chk_b.alpha_composite(before_img.resize((zoom_px, zoom_px), Image.Resampling.NEAREST))
        sheet.alpha_composite(chk_b, (x0, y0 + 28))

        chk_a = draw_checkerboard(zoom_px, cell=10)
        chk_a.alpha_composite(after_img.resize((zoom_px, zoom_px), Image.Resampling.NEAREST))
        sheet.alpha_composite(chk_a, (x0 + zoom_px + 10, y0 + 28))

        slot = Image.new("RGBA", (24, 24), (139, 139, 139, 255))
        slot.alpha_composite(after_img, (4, 4))
        sheet.alpha_composite(slot, (x0 + zoom_px * 2 + 20, y0 + 52))

    out_path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(out_path)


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
        img = render_item(palette, grid)
        n_colors, n_px, digest = validate_item(name, img)
        if digest in hashes:
            raise ValueError(f"Duplicate texture hash between {name} and {hashes[digest]}")
        hashes[digest] = name
        rendered[name] = img
        stats[name] = (n_colors, n_px, digest)
        img.save(OUT_DIR / f"{name}.png", format="PNG")

    build_preview(rendered, stats, PREVIEW_PATH)

    if args.comparison_before and args.comparison_out:
        build_comparison(args.comparison_before, rendered, stats, args.comparison_out)

    print(f"Generated {len(rendered)} textures in {OUT_DIR}")
    print(f"Generated preview sheet at {PREVIEW_PATH}")


if __name__ == "__main__":
    main()
