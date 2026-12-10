"""agricultureモジュールの16x16ドット絵アイテム素材・作物段階別テクスチャ・確認シートの決定的生成 (#111)。"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
TOOLS_DIR = ROOT / "tools"
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))
if str(ROOT / "tools/nature-assets") not in sys.path:
    sys.path.insert(0, str(ROOT / "tools/nature-assets"))

from item_templates import build_preview_sheet, make_palette, render_grid, validate_sprite
import items as nature_items

OUT = ROOT / "modules/agriculture/src/main/resources/assets/ashen_frontier/textures/item"
CORE_OUT = ROOT / "core/src/main/resources/assets/ashen_frontier/textures"

# 作物残渣 (crop_residue)
_CROP_RESIDUE_GRID = [
    "................",
    "................",
    "......kkk.......",
    "....kk443k......",
    "...k443321k.....",
    "..k4332211ok....",
    "..k332a11121k...",
    "..k32aa11221o...",
    "...o2aa22111o...",
    "...k3a22111oo...",
    "..k432211oo.....",
    "..k3211oo.......",
    "...o11o.........",
    "....oo..........",
    "................",
    "................",
]
_CROP_RESIDUE_PAL = make_palette(
    o="3b2d18", k="5c4626", a="806b4e",
    **{"1": "7a6035", "2": "997b45", "3": "b8985a", "4": "d4b777"},
)

# 薪 (fuelwood)
_FUELWOOD_GRID = [
    "................",
    "................",
    "................",
    ".....kkkkkk.....",
    "....k543322k....",
    "...k54322111o...",
    "..kk4322111oo...",
    ".k543k2111okk...",
    ".k4321oooo543k..",
    ".k3211111k4321o.",
    ".k2111111k3211o.",
    "..o111111o211oo.",
    "...oooooo111oo..",
    ".........ooo....",
    "................",
    "................",
]
_FUELWOOD_PAL = make_palette(
    o="291c12", k="453020",
    **{"1": "61442e", "2": "7d5a3e", "3": "9c7552", "4": "bf976d", "5": "dec095"},
)

# 堆肥 (compost)
_COMPOST_GRID = [
    "................",
    "................",
    "................",
    "......kkkk......",
    "....kk3322k.....",
    "...k4332211k....",
    "..k432a21111k...",
    "..k322211a111o..",
    ".k32111111111o..",
    ".k211a1111111o..",
    ".o2111111a11oo..",
    "..o11111111oo...",
    "...oo1111oo.....",
    ".....oooo.......",
    "................",
    "................",
]
_COMPOST_PAL = make_palette(
    o="17120d", k="261e16", a="5e4c2e",
    **{"1": "362b20", "2": "47392b", "3": "5c4b39", "4": "735f4a"},
)

AGRI_ITEMS = {
    "crop_residue": (_CROP_RESIDUE_GRID, _CROP_RESIDUE_PAL, "作物残渣"),
    "fuelwood": (_FUELWOOD_GRID, _FUELWOOD_PAL, "薪"),
    "compost": (_COMPOST_GRID, _COMPOST_PAL, "堆肥"),
}

# =============================================================================
# 作物5種の段階別テクスチャ (STAGE 0..2; STAGE 3 は nature_items の成熟版を使用)
# =============================================================================

_GREEN_SHOOT_PAL = make_palette(
    o="1d3318", k="2e4f26",
    **{"1": "3e6932", "2": "548742", "3": "70a655", "4": "92c472"},
)

_CROP_STAGES_0_TO_2 = {
    # 大麦: 発芽→緑茎→出穂前
    "barley_crop_stage0": ([
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "....kk....kk....",
        "...k43o..k43o...",
        "...k32o..k32o...",
        "...o21o..o21o...",
        "...oooo..oooo...",
    ], _GREEN_SHOOT_PAL, "大麦(芽)"),
    "barley_crop_stage1": ([
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "....kk....kk....",
        "...k43o..k43o...",
        "..k321o.k321o...",
        "...k21o..k21ok..",
        "...o21o.k321o3o.",
        "..k321o.o211o2o.",
        "..o211o..o11o1o.",
        "..o111o..o11o1o.",
        "..ooooo..oooooo.",
    ], _GREEN_SHOOT_PAL, "大麦(伸長)"),
    "barley_crop_stage2": ([
        "................",
        "................",
        "................",
        "....kk....kk....",
        "...k43o..k43o...",
        "...k32o.k432o...",
        "..k321o.k321o...",
        "..k211o..k21o...",
        "...kg1o.k321o...",
        "..kg21o.k211ok..",
        "..o111o.k211o3o.",
        "...o11o.o111o2o.",
        "...k21o.k211o1o.",
        "..k211o.o111o1o.",
        "..o111o.o111o1o.",
        "..ooooo.ooooooo.",
    ], nature_items._BARLEY_CROP_PAL, "大麦(出穂)"),

    # 大豆: 双葉→分枝→開花着莢前
    "soybean_crop_stage0": ([
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "...kk......kk...",
        "..k43k....k43k..",
        "..o21o....o21o..",
        "...o1o....o1o...",
        "...ooo....ooo...",
    ], _GREEN_SHOOT_PAL, "大豆(双葉)"),
    "soybean_crop_stage1": ([
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "..kk......kk....",
        ".k43k....k43k...",
        ".k321k..k321k...",
        "..o211kk221oo...",
        "...o111111o.....",
        "...k21o.k21o....",
        "...o11o.o11o....",
        "...oooo.oooo....",
    ], _GREEN_SHOOT_PAL, "大豆(生育)"),
    "soybean_crop_stage2": ([
        "................",
        "................",
        "................",
        "................",
        "................",
        "..kk....kk..kk..",
        ".k43k..k43kk43k.",
        ".k321kk3221321o.",
        "..o21k3221121oo.",
        "..k21k2211k21o..",
        "..o11121o.o11o..",
        "...o111o..k21o..",
        "...k211o..o11o..",
        "...o111o..o11o..",
        "...o11o...o11o..",
        "...oooo...oooo..",
    ], nature_items._SOYBEAN_CROP_PAL, "大豆(着莢)"),

    # 葉菜: 芽→小葉→結球前
    "leafy_crop_stage0": ([
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "..kk...kk...kk..",
        ".k43k.k43k.k43k.",
        ".o21o.o21o.o21o.",
        ".oooo.oooo.oooo.",
    ], _GREEN_SHOOT_PAL, "葉菜(芽)"),
    "leafy_crop_stage1": ([
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "...kk.....kk....",
        "..k43k...k43k...",
        ".k3211k.k3211k..",
        ".o21a1o.o21a1o..",
        "..o1a1o..o1a1o..",
        "..o1aa1..o1aa1..",
        "..ooooo..ooooo..",
    ], nature_items._LEAFY_CROP_PAL, "葉菜(小葉)"),
    "leafy_crop_stage2": ([
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "...kkk...kkk....",
        "..k432k.k432k...",
        ".k43211k43211k..",
        ".k321a1o321a1o..",
        "..o21a1o21a1oo..",
        "..o11aa111aa1o..",
        "...o1aa1o1aa1o..",
        "...o1aa1o1aa1o..",
        "...ooooooooooo..",
    ], nature_items._LEAFY_CROP_PAL, "葉菜(繁茂)"),

    # 亜麻: 芽→伸長→蕾
    "flax_crop_stage0": ([
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "....k......k....",
        "...k4o....k4o...",
        "...k3o....k3o...",
        "...o2o....o2o...",
        "...ooo....ooo...",
    ], _GREEN_SHOOT_PAL, "亜麻(芽)"),
    "flax_crop_stage1": ([
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "....k.....k.....",
        "...k4o...k4o....",
        "...k3o...k3o.k..",
        "..k32o...o2ok3o.",
        "..o21o..k321o2o.",
        "...o1o..o211o1o.",
        "...o1o...o11o1o.",
        "...o1o...o11o1o.",
        "...ooo...oooooo.",
    ], _GREEN_SHOOT_PAL, "亜麻(伸長)"),
    "flax_crop_stage2": ([
        "................",
        "................",
        "................",
        "....kk....kk....",
        "...k3bk..k3bk...",
        "....k3o...k3o...",
        "...k32o..k32o...",
        "...o21o..o21ok..",
        "..k321o..o21k3k.",
        "..o211o.k321o2o.",
        "...o11o.o211o1o.",
        "...k21o..o11o1o.",
        "...o11o..k21o1o.",
        "...o11o..o11o1o.",
        "...o11o..o11o1o.",
        "...oooo..oooooo.",
    ], nature_items._FLAX_CROP_PAL, "亜麻(蕾)"),

    # 萌芽ヤナギ: 切り株のみ→萌芽→若枝
    "coppice_willow_stage0": ([
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "...kkkk..kkkk...",
        "..khhhkkhhhhk...",
        "..kwwddwwddwo...",
        "..kwdddwwddwo...",
        "..kdddddddddo...",
        "..ooooooooooo...",
    ], make_palette(o="29241a", k="423828", w="7d684c", d="5e4c36", h="b39972"), "ヤナギ(切り株)"),
    "coppice_willow_stage1": ([
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "................",
        "...kk.....kk....",
        "..k43k...k43k...",
        "...k21o...k21o..",
        "...kwwk..kwwk...",
        "..kwwwkkwwwwk...",
        "..kwwddwwddwo...",
        "..kwdddwwddwo...",
        "..kdddddddddo...",
        "..ooooooooooo...",
    ], nature_items._COPPICE_WILLOW_PAL, "ヤナギ(萌芽)"),
    "coppice_willow_stage2": ([
        "................",
        "................",
        "................",
        "................",
        "..kk....kk..kk..",
        ".k43k..k43kk43k.",
        "..k32o.k32ok32o.",
        "...o21o.k21o1o..",
        "...o11o.o11o1o..",
        "....k1o.k1o.oo..",
        "...kwwk.kwwk....",
        "..kwwwkkwwwok...",
        "..kwwddwwddwo...",
        "..kwdddwwddwo...",
        "..kdddddddddo...",
        "..ooooooooooo...",
    ], nature_items._COPPICE_WILLOW_PAL, "ヤナギ(若枝)"),
}

CORE_NEW_CROPS = {
    "barley_crop": "大麦(成熟)",
    "soybean_crop": "大豆(成熟)",
    "leafy_crop": "葉菜(成熟)",
    "flax_crop": "亜麻(成熟)",
    "coppice_willow": "ヤナギ(成熟)",
}

CORE_NEW_HARVESTS = {
    "barley_grain": "麦粒",
    "soybean": "大豆",
    "leafy_greens": "葉菜",
    "oyster_mushroom": "ヒラタケ",
}


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--sheet", type=Path, default=HERE / "preview.png", help="確認シート出力先PNG")
    args = parser.parse_args()

    OUT.mkdir(parents=True, exist_ok=True)
    rendered = {}
    stats = {}
    ja_names = {}

    for item_id, (grid, pal, ja) in AGRI_ITEMS.items():
        img = render_grid(grid, pal)
        stats[item_id] = validate_sprite(item_id, img, grounded_bottom=False)
        img.save(OUT / f"{item_id}.png")
        rendered[item_id] = img
        ja_names[item_id] = ja

    for item_id, ja in CORE_NEW_HARVESTS.items():
        img = nature_items.render_sprite(item_id)
        stats[item_id] = validate_sprite(item_id, img, grounded_bottom=False)
        img.save(CORE_OUT / "item" / f"{item_id}.png")
        rendered[item_id] = img
        ja_names[item_id] = ja

    # 作物5種 × STAGE 0..3（stage3は成熟PNGと同じ）
    for crop_id, ja_mature in CORE_NEW_CROPS.items():
        for stage in range(3):
            sid = f"{crop_id}_stage{stage}"
            grid, pal, ja_stage = _CROP_STAGES_0_TO_2[sid]
            img = render_grid(grid, pal)
            stats[sid] = validate_sprite(sid, img, grounded_bottom=True)
            img.save(CORE_OUT / "block" / f"{sid}.png")
            rendered[sid] = img
            ja_names[sid] = ja_stage
        mature_img = nature_items.render_sprite(crop_id)
        s3 = f"{crop_id}_stage3"
        stats[s3] = validate_sprite(s3, mature_img, grounded_bottom=True)
        mature_img.save(CORE_OUT / "block" / f"{crop_id}.png")
        mature_img.save(CORE_OUT / "block" / f"{s3}.png")
        rendered[s3] = mature_img
        ja_names[s3] = ja_mature

    build_preview_sheet(
        rendered,
        stats,
        args.sheet,
        title="Issue #111: Items & Crop Stages 0-3 (16x16)",
        cols=4,
        ja_names=ja_names,
    )
    print(f"Generated {len(rendered)} textures and preview sheet at {args.sheet}")


if __name__ == "__main__":
    main()
