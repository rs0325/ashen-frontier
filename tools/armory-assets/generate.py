"""Ashen Frontier Armory 16x16アイテムアイコン（11種）および着用防具テクスチャ（64x32 2レイヤー）の決定的生成。"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path
from typing import Dict, List, Tuple

from PIL import Image

_ROOT = Path(__file__).resolve().parents[2]
_TOOLS_DIR = _ROOT / "tools"
if str(_TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(_TOOLS_DIR))

from item_templates import build_preview_sheet, hex_rgba, load_template, make_palette, render_grid, validate_sprite

_ARMORY_ITEM_DIR = _ROOT / "modules/armory/src/main/resources/assets/ashen_frontier/textures/item"
_ARMORY_ARMOR_DIR = _ROOT / "modules/armory/src/main/resources/assets/ashen_frontier/textures/models/armor"
_CORE_ARMOR_DIR = _ROOT / "core/src/main/resources/assets/ashen_frontier/textures/models/armor"

JA_NAMES: Dict[str, str] = {
    "cloth_dust_mask": "布製防じんマスク",
    "cartridge_respirator": "カートリッジ式防じんマスク",
    "fiber_hat": "編み笠",
    "padded_hood": "中綿入り防寒頭巾",
    "fiber_tunic": "繊維の上衣",
    "fiber_rain_cape": "繊維の雨蓑",
    "padded_work_coat": "中綿入り防寒衣",
    "fiber_trousers": "繊維の作業ズボン",
    "padded_trousers": "中綿入り防寒ズボン",
    "fiber_boots": "繊維の編み靴",
    "fiber_gloves": "繊維の手袋",
}

# =============================================================================
# 1. 16x16 アイテムアイコン定義（共有テンプレート＋部位別シルエット）
# =============================================================================

_CHESTPLATE_GRID = load_template("equipment_chestplate")
_BOOTS_GRID = load_template("equipment_boots")
_GLOVES_GRID = load_template("equipment_gloves")

# ズボン（バニラ *_leggings 系の正面レギンス輪郭）
_LEGGINGS_GRID = [
    "................",
    "................",
    "....kkkkkkkk....",
    "...k00000000o...",
    "...k44332211o...",
    "...k43322211o...",
    "...k332kk211o...",
    "...k322oo211o...",
    "...k32o..k11o...",
    "...k32o..k11o...",
    "...k22o..k11o...",
    "...k21o..k11o...",
    "...k21o..k11o...",
    "...k00o..k00o...",
    "....oo....oo....",
    "................",
]

# 中綿入り防寒ズボン（横キルティング帯入りレギンス輪郭）
_PADDED_LEGGINGS_GRID = [
    "................",
    "................",
    "....kkkkkkkk....",
    "...k00000000o...",
    "...k44332211o...",
    "...kaaaaaakko...",
    "...k332kk211o...",
    "...k322oo211o...",
    "...k32o..k11o...",
    "...kaao..kako...",
    "...k22o..k11o...",
    "...k21o..k11o...",
    "...kaao..kako...",
    "...k00o..k00o...",
    "....oo....oo....",
    "................",
]

# 布製防じんマスク（口元を覆う布マスク＋左右耳掛け紐＋鼻当てステッチ）
_CLOTH_DUST_MASK_GRID = [
    "................",
    "................",
    "................",
    ".....kkkkkk.....",
    "....k444332o....",
    "..kkk454332kkk..",
    ".k0.k44aa22o.0o.",
    ".k0.k433221o.0o.",
    ".k0.k33aa11o.0o.",
    ".k0.k322211o.0o.",
    "..ook222111ooo..",
    "....k211111o....",
    ".....oooooo.....",
    "................",
    "................",
    "................",
]

# カートリッジ式防じんマスク（半面ゴム体＋左右円筒カートリッジ＋シールリング＋バンド）
_CARTRIDGE_RESPIRATOR_GRID = [
    "................",
    "................",
    ".....kkkkkk.....",
    "....k332211o....",
    "...k3222111oo...",
    "..k2k322211o1o..",
    ".k65k220011o56o.",
    ".k54k20aa01o45o.",
    ".k54k20aa01o45o.",
    ".k64k210011o46o.",
    "..ook211111ooo..",
    "....k111111o....",
    ".....k1001o.....",
    "......oooo......",
    "................",
    "................",
]

# 編み笠（広つばの円錐編み笠＋あご紐）
_FIBER_HAT_GRID = [
    "................",
    "................",
    ".......kk.......",
    "......k43o......",
    ".....k4432o.....",
    "....k43aa21o....",
    "...k44332211o...",
    "..k4332221111o..",
    ".k433200001111o.",
    ".k322111111111o.",
    "..oooo1111oooo..",
    ".....k0..0o.....",
    ".....k0..0o.....",
    "......k00o......",
    ".......oo.......",
    "................",
]

# 中綿入り防寒頭巾（ヘルメット正面輪郭＋口元防風布＋キルティング）
_PADDED_HOOD_GRID = [
    "................",
    "................",
    ".....kkkkkk.....",
    "...kk443322kk...",
    "..k4443322111o..",
    "..k43aaaaaa11o..",
    "..k4322222111o..",
    "..k32k0000k11o..",
    "..k32k0000k11o..",
    "..k32k4321k11o..",
    "..k3223221111o..",
    "...k22aaaa11o...",
    "...k21111111o...",
    "....oooooooo....",
    "................",
    "................",
]

# 繊維の雨蓑（肩張り＋重層わら・茅葺き段＋首元紐結び）
_FIBER_RAIN_CAPE_GRID = [
    "................",
    "................",
    "...kkk....kkk...",
    "..k432k..k211o..",
    ".k44320kk02111o.",
    ".k433200002111o.",
    ".k33aaaaaaaa11o.",
    ".k333222221111o.",
    ".k22aaaaaaaa11o.",
    "..ok32222111ko..",
    "...k22aaaa11o...",
    "...k32222111o...",
    "...k22111111o...",
    "...k21k11o11o...",
    "....oo.oo.oo....",
    "................",
]

ITEM_SPECS: Dict[str, Tuple[List[str], Dict[str, Tuple[int, int, int, int]]]] = {
    "cloth_dust_mask": (
        _CLOTH_DUST_MASK_GRID,
        make_palette(
            o="3b3428", k="594f3d", a="9c8f73",
            **{"0": "786a50", "1": "968a72", "2": "b0a489", "3": "c7bc9f", "4": "dbd2b8", "5": "eae3cc"},
        ),
    ),
    "cartridge_respirator": (
        _CARTRIDGE_RESPIRATOR_GRID,
        make_palette(
            o="1d2126", k="30363e", a="7d8791",
            **{
                "0": "272d34", "1": "3d454e", "2": "545e68", "3": "6d7882",
                "4": "5a6a52", "5": "76886b", "6": "3b4736",
            },
        ),
    ),
    "fiber_hat": (
        _FIBER_HAT_GRID,
        make_palette(
            o="3a2e1d", k="59472d", a="8c7349",
            **{"0": "6b5536", "1": "947b4e", "2": "ad925f", "3": "c4aa74", "4": "d9c28c"},
        ),
    ),
    "padded_hood": (
        _PADDED_HOOD_GRID,
        make_palette(
            o="2d2019", k="473328", a="8f6f54",
            **{"0": "201a17", "1": "5c4334", "2": "735542", "3": "8c6a53", "4": "a68066"},
        ),
    ),
    "fiber_tunic": (
        _CHESTPLATE_GRID,
        make_palette(
            o="382f22", k="544734", a="786245",
            **{"0": "857358", "1": "8c7c60", "2": "a49374", "3": "bcab8a", "4": "d1c2a1"},
        ),
    ),
    "fiber_rain_cape": (
        _FIBER_RAIN_CAPE_GRID,
        make_palette(
            o="2e301e", k="474a2f", a="666944",
            **{"0": "5e4c32", "1": "75784d", "2": "8e9160", "3": "a8aa74", "4": "c0c28b"},
        ),
    ),
    "padded_work_coat": (
        _CHESTPLATE_GRID,
        make_palette(
            o="2c1d16", k="452e23", a="9c7c5e",
            **{"0": "4d3427", "1": "5e3e2f", "2": "754f3d", "3": "8f634d", "4": "a87960"},
        ),
    ),
    "fiber_trousers": (
        _LEGGINGS_GRID,
        make_palette(
            o="362e23", k="524636",
            **{"0": "6b5a42", "1": "82745c", "2": "9a8b70", "3": "b0a184", "4": "c4b698"},
        ),
    ),
    "padded_trousers": (
        _PADDED_LEGGINGS_GRID,
        make_palette(
            o="2b1e18", k="442f26", a="947458",
            **{"0": "4f372a", "1": "593c2e", "2": "704c3b", "3": "875e49", "4": "a0735b"},
        ),
    ),
    "fiber_boots": (
        _BOOTS_GRID,
        make_palette(
            o="362a1d", k="52412c",
            **{"0": "4f3c26", "1": "856e4c", "2": "9e855f", "3": "b69d73", "4": "ccb489", "5": "6e583b"},
        ),
    ),
    "fiber_gloves": (
        _GLOVES_GRID,
        make_palette(
            o="382e21", k="544633",
            **{"0": "6e5a3f", "1": "8f7e61", "2": "a89677", "3": "bfa988", "4": "d4c09e"},
        ),
    ),
}

# =============================================================================
# 2. 64x32 バニラ2レイヤー着用テクスチャ生成ヘルパー
# =============================================================================

def _fill_rect(img: Image.Image, x0: int, y0: int, w: int, h: int, color: str) -> None:
    rgba = hex_rgba(color)
    px = img.load()
    for y in range(y0, y0 + h):
        for x in range(x0, x0 + w):
            px[x, y] = rgba


def _fill_striped(img: Image.Image, x0: int, y0: int, w: int, h: int, c1: str, c2: str, step: int = 2) -> None:
    rgba1, rgba2 = hex_rgba(c1), hex_rgba(c2)
    px = img.load()
    for y in range(y0, y0 + h):
        for x in range(x0, x0 + w):
            px[x, y] = rgba1 if ((y - y0) // step) % 2 == 0 else rgba2


def _draw_head_full(img: Image.Image, main: str, shade: str, trim: str) -> None:
    _fill_rect(img, 8, 0, 8, 8, main)      # top
    _fill_rect(img, 16, 0, 8, 8, shade)    # bottom
    _fill_rect(img, 0, 8, 32, 8, main)     # sides + front + back
    _fill_rect(img, 0, 14, 32, 2, trim)    # bottom trim
    # Leave eyes visible on front (8..15, 8..15)
    px = img.load()
    for y in range(10, 13):
        for x in range(9, 15):
            px[x, y] = (0, 0, 0, 0)


def _draw_chest_and_arms(img: Image.Image, main: str, shade: str, trim: str, quilted: bool = False) -> None:
    # Torso (16..39, 16..31)
    _fill_rect(img, 20, 16, 8, 4, main)
    _fill_rect(img, 28, 16, 8, 4, shade)
    if quilted:
        _fill_striped(img, 16, 20, 24, 12, main, shade, step=2)
    else:
        _fill_rect(img, 16, 20, 24, 12, main)
    _fill_rect(img, 16, 29, 24, 2, trim)   # belt / hem
    _fill_rect(img, 23, 20, 2, 12, shade)  # center placket
    # Arms (40..55, 16..31)
    _fill_rect(img, 44, 16, 4, 4, main)
    _fill_rect(img, 48, 16, 4, 4, shade)
    if quilted:
        _fill_striped(img, 40, 20, 16, 10, main, shade, step=2)
    else:
        _fill_rect(img, 40, 20, 16, 10, main)
    _fill_rect(img, 40, 28, 16, 2, trim)   # cuff


def _draw_boots(img: Image.Image, main: str, sole: str, trim: str) -> None:
    # Boots live on lower leg box (0..15, 26..31) and sole (8..11, 16..19)
    _fill_rect(img, 0, 26, 16, 4, main)
    _fill_rect(img, 0, 26, 16, 1, trim)
    _fill_rect(img, 0, 30, 16, 2, sole)
    _fill_rect(img, 8, 16, 4, 4, sole)


def _draw_leggings(img: Image.Image, main: str, shade: str, trim: str, quilted: bool = False) -> None:
    # Pelvis / waist on torso lower rows (16..39, 27..31)
    _fill_rect(img, 16, 27, 24, 2, trim)
    _fill_rect(img, 16, 29, 24, 3, main)
    # Legs (0..15, 20..31)
    if quilted:
        _fill_striped(img, 0, 20, 16, 11, main, shade, step=2)
    else:
        _fill_rect(img, 0, 20, 16, 11, main)
    _fill_rect(img, 0, 30, 16, 2, shade)


def build_armor_textures() -> Dict[Path, Image.Image]:
    out: Dict[Path, Image.Image] = {}

    # 1. core work_relic (work_jacket + work_boots)
    l1 = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    l2 = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    _draw_chest_and_arms(l1, "3c5268", "2b3c4d", "c8a446", quilted=False)
    _draw_boots(l1, "5c4230", "2c211b", "7a5a42")
    out[_CORE_ARMOR_DIR / "work_relic_layer_1.png"] = l1
    out[_CORE_ARMOR_DIR / "work_relic_layer_2.png"] = l2

    # 2. cloth_mask
    l1 = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    l2 = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    _fill_rect(l1, 9, 12, 6, 4, "d6ccb2")    # mouth/nose cloth front
    _fill_rect(l1, 10, 13, 4, 2, "c4b99d")   # pleat
    _fill_rect(l1, 0, 13, 9, 1, "7d6e54")    # right strap
    _fill_rect(l1, 15, 13, 17, 1, "7d6e54")  # left+back strap
    out[_ARMORY_ARMOR_DIR / "cloth_mask_layer_1.png"] = l1
    out[_ARMORY_ARMOR_DIR / "cloth_mask_layer_2.png"] = l2

    # 3. cartridge_respirator
    l1 = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    l2 = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    _fill_rect(l1, 9, 12, 6, 4, "3f4750")    # rubber half-mask
    _fill_rect(l1, 11, 13, 2, 2, "272d34")   # exhalation valve
    _fill_rect(l1, 7, 13, 2, 3, "66785c")    # right canister
    _fill_rect(l1, 15, 13, 2, 3, "66785c")   # left canister
    _fill_rect(l1, 0, 13, 7, 1, "2e343b")    # right strap
    _fill_rect(l1, 17, 13, 15, 1, "2e343b")  # left+back strap
    out[_ARMORY_ARMOR_DIR / "cartridge_respirator_layer_1.png"] = l1
    out[_ARMORY_ARMOR_DIR / "cartridge_respirator_layer_2.png"] = l2

    # 4. fiber_hat
    l1 = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    l2 = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    _fill_rect(l1, 8, 0, 8, 8, "c7ad75")     # crown top
    _fill_rect(l1, 0, 8, 32, 3, "b3965d")    # upper brim
    _fill_rect(l1, 0, 10, 32, 1, "7d643d")   # cord band
    out[_ARMORY_ARMOR_DIR / "fiber_hat_layer_1.png"] = l1
    out[_ARMORY_ARMOR_DIR / "fiber_hat_layer_2.png"] = l2

    # 5. fiber_clothing (fiber_tunic + fiber_boots on layer_1, fiber_trousers on layer_2)
    l1 = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    l2 = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    _draw_chest_and_arms(l1, "b8a684", "968566", "6e5b41", quilted=False)
    _draw_boots(l1, "ad9368", "59452d", "786141")
    _draw_leggings(l2, "a89879", "8a7b60", "695840", quilted=False)
    out[_ARMORY_ARMOR_DIR / "fiber_clothing_layer_1.png"] = l1
    out[_ARMORY_ARMOR_DIR / "fiber_clothing_layer_2.png"] = l2

    # 6. fiber_rain_cape
    l1 = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    l2 = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    _draw_chest_and_arms(l1, "9ea16b", "7d8052", "5c4b32", quilted=True)
    out[_ARMORY_ARMOR_DIR / "fiber_rain_cape_layer_1.png"] = l1
    out[_ARMORY_ARMOR_DIR / "fiber_rain_cape_layer_2.png"] = l2

    # 7. padded_clothing (padded_hood + padded_work_coat on layer_1, padded_trousers on layer_2)
    l1 = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    l2 = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    _draw_head_full(l1, "825d48", "664736", "9e7d60")
    _draw_chest_and_arms(l1, "825743", "634031", "9e7d60", quilted=True)
    _draw_leggings(l2, "7c5442", "5e3e30", "947458", quilted=True)
    out[_ARMORY_ARMOR_DIR / "padded_clothing_layer_1.png"] = l1
    out[_ARMORY_ARMOR_DIR / "padded_clothing_layer_2.png"] = l2

    return out


def main() -> None:
    parser = argparse.ArgumentParser(description="Generate Ashen Frontier Armory textures.")
    parser.add_argument("--sheet", type=Path, default=None, help="Optional preview sheet PNG path.")
    args = parser.parse_args()

    _ARMORY_ITEM_DIR.mkdir(parents=True, exist_ok=True)
    _ARMORY_ARMOR_DIR.mkdir(parents=True, exist_ok=True)
    _CORE_ARMOR_DIR.mkdir(parents=True, exist_ok=True)

    rendered: Dict[str, Image.Image] = {}
    stats: Dict[str, Tuple[int, int, str]] = {}
    hashes: Dict[str, str] = {}

    for item_id, (grid, palette) in ITEM_SPECS.items():
        img = render_grid(grid, palette)
        stats[item_id] = validate_sprite(item_id, img, hashes=hashes)
        rendered[item_id] = img
        img.save(_ARMORY_ITEM_DIR / f"{item_id}.png")

    armor_imgs = build_armor_textures()
    for path, img in armor_imgs.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        img.save(path)

    if args.sheet is not None:
        build_preview_sheet(
            rendered,
            stats,
            args.sheet,
            title="Issue #248 Armory 16x16 Item Textures (11 items)",
            cols=4,
            ja_names=JA_NAMES,
        )

    print(f"Generated {len(rendered)} item icons and {len(armor_imgs)} armor layer textures.")


if __name__ == "__main__":
    main()
