"""16x16ドット絵作風ガイドに基づく自然素材アイテム・地上自然物の決定的生成。

原鉱・炭系は tools/item_templates/ の共有テンプレートをデータ駆動で適用する。
"""
from __future__ import annotations

import sys
from pathlib import Path

_TOOLS_DIR = Path(__file__).resolve().parents[1]
if str(_TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(_TOOLS_DIR))

from item_templates import ground_bottom, load_template, make_palette, render_grid

# =============================================================================
# 1. 原鉱・炭系 (27種) の共有テンプレート割当テーブル（1か所で切替可能）
#    確定（推奨案A）:
#      - 金属原鉱15種 + 塊状非金属原鉱6種 -> raw_ore_cluster
#      - 炭系4種 + 黒鉛原鉱1種            -> raw_coal_lump
#      - 石英原鉱1種                      -> raw_crystal_cluster
# =============================================================================

RAW_MINERAL_TEMPLATES = {
    # 金属原鉱 (15種)
    "raw_hematite": "raw_ore_cluster",
    "raw_magnetite": "raw_ore_cluster",
    "raw_chalcopyrite": "raw_ore_cluster",
    "raw_cassiterite": "raw_ore_cluster",
    "raw_galena": "raw_ore_cluster",
    "raw_sphalerite": "raw_ore_cluster",
    "raw_pentlandite": "raw_ore_cluster",
    "raw_bauxite": "raw_ore_cluster",
    "raw_rutile": "raw_ore_cluster",
    "raw_chromite": "raw_ore_cluster",
    "raw_pyrolusite": "raw_ore_cluster",
    "raw_molybdenite": "raw_ore_cluster",
    "raw_scheelite": "raw_ore_cluster",
    "raw_uraninite": "raw_ore_cluster",
    "raw_cobaltite": "raw_ore_cluster",
    # 非金属・工業鉱物原鉱 (8種)
    "raw_monazite": "raw_ore_cluster",
    "raw_pyrite": "raw_ore_cluster",
    "raw_apatite": "raw_ore_cluster",
    "raw_sulfur": "raw_ore_cluster",
    "raw_nitrate": "raw_ore_cluster",
    "raw_spodumene": "raw_ore_cluster",
    "raw_graphite": "raw_coal_lump",
    "raw_quartz": "raw_crystal_cluster",
    # 炭系 (4種)
    "raw_peat": "raw_coal_lump",
    "raw_lignite": "raw_coal_lump",
    "raw_bituminous_coal": "raw_coal_lump",
    "raw_anthracite": "raw_coal_lump",
}


def _ore_pal(o, k, c1, c2, c3, c4, c5, a=None):
    return make_palette(
        o=o, k=k, a=(a if a is not None else c2),
        **{"1": c1, "2": c2, "3": c3, "4": c4, "5": c5},
    )


_RAW_MINERAL_PALETTES = {
    # --- 金属原鉱 (15種) ---
    # 赤鉄鉱: 赤褐鉄鉱 + 銀灰の金属光沢筋
    "raw_hematite": _ore_pal("3b1916", "5e2922", "7a372b", "944436", "ad5442", "c76f5a", "e09079", a="848c99"),
    # 磁鉄鉱: 冷青黒鉄光沢
    "raw_magnetite": _ore_pal("141821", "232a38", "323a4a", "444e61", "5c687d", "7d8ca3", "a6b6cc"),
    # 黄銅鉱: 真鍮金 + 青紫の斑銅イリデッセンス
    "raw_chalcopyrite": _ore_pal("3d3214", "615020", "806a2b", "9e8537", "baa24a", "d6c069", "f0e390", a="576a94"),
    # 錫石: 深茶褐の重鉱石
    "raw_cassiterite": _ore_pal("2b1d17", "453027", "5c4034", "735244", "8c6756", "a8816e", "cca996"),
    # 方鉛鉱: 銀鉛灰の金属光沢
    "raw_galena": _ore_pal("2a2c36", "464957", "606475", "7c7f91", "9b9cae", "babbc9", "dcdde8"),
    # 閃亜鉛鉱: 琥珀褐の樹脂光沢
    "raw_sphalerite": _ore_pal("36230f", "573a18", "755122", "8c632b", "a17636", "bd8f48", "deb26a"),
    # ペントランド鉱: 淡青銅〜黄灰のニッケル硫化鉱
    "raw_pentlandite": _ore_pal("362e1c", "54492d", "6e603e", "877750", "a19063", "bdab7b", "dbd0a2"),
    # ボーキサイト: 赤橙土色の豆状塊
    "raw_bauxite": _ore_pal("422214", "663721", "854a2d", "a15a37", "bd6d44", "d98b5b", "eba97c"),
    # ルチル: 暗紅褐のチタン鉱
    "raw_rutile": _ore_pal("331916", "4f2822", "693830", "824a40", "9c5e52", "b8786b", "d49b8f"),
    # クロム鉄鉱: オリーブ緑黒
    "raw_chromite": _ore_pal("1a2112", "2d381e", "3d4a2b", "4e5e38", "657849", "809460", "a2b87f"),
    # 軟マンガン鉱: 紫灰黒
    "raw_pyrolusite": _ore_pal("1f1a24", "332b3b", "443b4f", "594e66", "726582", "8d809e", "b0a3c2"),
    # 輝水鉛鉱: 青銀灰の金属光沢
    "raw_molybdenite": _ore_pal("242b38", "3c485c", "52627a", "6a7c96", "8597b0", "a6b8cf", "cfe0f2"),
    # 灰重石: 淡象牙〜クリーム灰
    "raw_scheelite": _ore_pal("59503d", "82765c", "a19374", "bdb092", "d4c7a3", "e6dcc0", "f5efdc"),
    # 閃ウラン鉱: 深緑黒 + 黄緑ウラン脈
    "raw_uraninite": _ore_pal("161f18", "263629", "354a38", "455c47", "59735b", "728f73", "8ead8f", a="a4cc58"),
    # 輝コバルト鉱: 銀桃色の金属光沢
    "raw_cobaltite": _ore_pal("47383b", "6b555a", "876d72", "a1868a", "b9a0a3", "d4bec1", "f0e3e5"),

    # --- 非金属・工業鉱物原鉱 (8種) ---
    # モナザイト: 蜂蜜色
    "raw_monazite": _ore_pal("4a3a1b", "6e572a", "8c7038", "a38446", "b99855", "d2b26f", "ebd094"),
    # 黄鉄鉱: 淡金黄の金属光沢
    "raw_pyrite": _ore_pal("3b3116", "5e4e22", "7d6c30", "9e8d45", "bfa962", "dbc981", "f2e7ad"),
    # 燐灰石: 緑柱石調の青緑
    "raw_apatite": _ore_pal("233829", "38573e", "4b7050", "658f68", "85ab7e", "a9c79d", "d1e6c1"),
    # 硫黄: 鮮明な硫黄黄
    "raw_sulfur": _ore_pal("574712", "826c1d", "a68b29", "c7aa3a", "e3c451", "f2da74", "faf0a5"),
    # 硝石: 淡クリーム白
    "raw_nitrate": _ore_pal("5e5a4e", "8a8576", "aba696", "c7c2b0", "e4dfcd", "f0ece0", "faf8f0"),
    # リチア輝石: 淡紫灰
    "raw_spodumene": _ore_pal("3c3045", "5a4a66", "766485", "9581a3", "b4a0ba", "d1bfd4", "eadfeb"),
    # 黒鉛: 鈍い鉛銀灰の炭系光沢
    "raw_graphite": _ore_pal("24272c", "3a3e46", "515660", "686e7a", "828996", "9ea6b3", "bcc4d1"),
    # 石英: 透明感のある白灰結晶
    "raw_quartz": _ore_pal("565966", "7c8090", "9ca0b0", "bebfc9", "dcdad6", "eeebe6", "faf8f4"),

    # --- 炭系 (4種: 泥炭 -> 褐炭 -> 瀝青炭 -> 無煙炭) ---
    # 泥炭: 黄土茶
    "raw_peat": _ore_pal("332417", "4f3924", "664c32", "7d5f40", "947451", "ad8d68", "c4a580"),
    # 褐炭: 赤褐茶
    "raw_lignite": _ore_pal("261810", "3d271a", "523524", "66432e", "7d543b", "96694d", "b07f60"),
    # 瀝青炭: 漆黒〜濃炭灰
    "raw_bituminous_coal": _ore_pal("141315", "222124", "2e2c30", "3b393e", "4e4c52", "65636b", "82808a"),
    # 無煙炭: 藍銀ガラス光沢の硬質炭
    "raw_anthracite": _ore_pal("0c0f14", "151b24", "1f2633", "2a3345", "3d4b63", "62789e", "a3bce0"),
}


# =============================================================================
# 2. 地表採集・生物 (item 7種 + cross block 7種 + loose_pebble)
# =============================================================================

# 礫 (pebble / loose_pebble): 大小3つの丸い川原石の集まり
_PEBBLE_GRID = [
    "................",
    "................",
    "....kkkkk.......",
    "..kk54433k......",
    ".k54433221o.....",
    ".k43322111okkk..",
    "..o211111o5432o.",
    "..kk111oo43211o.",
    ".k432o..o2111oo.",
    ".o211o...oooo...",
    "..ooo...........",
    "................",
    "................",
    "................",
    "................",
    "................",
]
_PEBBLE_PAL = make_palette(
    o="3b3b38", k="575752",
    **{"1": "70706a", "2": "8a8982", "3": "a3a29a", "4": "bcbab0", "5": "d6d4c9"},
)

# 火打石 (flint / loose_flint): 鋭い貝殻状断口を持つ黒〜青灰石
_FLINT_GRID = [
    "................",
    ".........kk.....",
    "........k54k....",
    ".......k5432o...",
    "......k43321o...",
    ".....k543211o...",
    "....k4322111o...",
    "...k43211111o...",
    "..k32111111oo...",
    "..k211111oo.....",
    "...oo11oo.......",
    ".....oo.........",
    "................",
    "................",
    "................",
    "................",
]
_FLINT_PAL = make_palette(
    o="1b1e24", k="2c313b",
    **{"1": "3b414d", "2": "4e5563", "3": "656e7f", "4": "838d9e", "5": "a8b2c2"},
)

# 枯れ枝 (dry_branch / fallen_branch): 分岐した枯れ枝
_DRY_BRANCH_GRID = [
    "................",
    "...........kk...",
    "..........k43o..",
    "......kk.k43o...",
    ".....k43ok32o...",
    "......o32o2o....",
    ".......o321o....",
    "......k432o.....",
    ".....k432o......",
    "....k432o.......",
    "...k321o........",
    "..k321o.........",
    "..o21o..........",
    "...oo...........",
    "................",
    "................",
]
_DRY_BRANCH_PAL = make_palette(
    o="2e1f14", k="473121",
    **{"1": "5e422c", "2": "78563a", "3": "946c4b", "4": "b08660"},
)

# 植物繊維 (plant_fiber): 斜めに置かれた中央結束の藁・繊維束
_PLANT_FIBER_GRID = [
    "................",
    "..........k..k..",
    ".........k4kk4k.",
    "........k43o32o.",
    ".......k43232o..",
    "......k32a21o...",
    ".....k32aa1o....",
    "....k32aa1o.....",
    "...k43a21o......",
    "..k432o21o......",
    ".k43o..o1o......",
    "..oo....o.......",
    "................",
    "................",
    "................",
    "................",
]
_PLANT_FIBER_PAL = make_palette(
    o="42331b", k="634d29",
    **{"1": "85693a", "2": "a6854d", "3": "c4a264", "4": "dec082", "a": "735032"},
)

# 枯草 (dead_grass, cross block専用: y=15接地): 根元から広がる枯れ草の房
_DEAD_GRASS_GRID = [
    "................",
    "................",
    ".......k........",
    "..k...k4k....k..",
    ".k4k..k3o...k4k.",
    ".k32o.k32o.k32o.",
    "..o21ok21ok21o..",
    "...o21o21o21o...",
    "..k.o211111o.k..",
    ".k4k.o11211ok3k.",
    "..o2o.o121o.o1o.",
    "...o1o.o1o.o1o..",
    "....o1111111o...",
    ".....o11111o....",
    "....o1111111o...",
    "....ooooooooo...",
]
_DEAD_GRASS_PAL = make_palette(
    o="3b2d17", k="594524",
    **{"1": "755c32", "2": "947642", "3": "b39356", "4": "cfaf70"},
)

# 繊維束 (fiber_bundle, cross block専用: y=15接地): 地面に立てた束ねた繊維の房
_FIBER_BUNDLE_GRID = [
    "................",
    ".....k..k..k....",
    "....k4kk4kk4k...",
    "....k43o32o3o...",
    ".....o3232o2o...",
    ".....k212111o...",
    ".....kaaaaao....",
    ".....k32211o....",
    "....k4321111o...",
    "....k3211211o...",
    "...k321122111o..",
    "...k211111111o..",
    "...o111121111o..",
    "....o1121111o...",
    "...o111111111o..",
    "...ooooooooooo..",
]
_FIBER_BUNDLE_PAL = make_palette(
    o="403119", k="614b27",
    **{"1": "826637", "2": "a3824a", "3": "c29f61", "4": "dcbe7f", "a": "704e30"},
)

# 保存種子 (preserved_seed / seed_specimen): 粒群
_SEED_GRID = [
    "................",
    "................",
    "................",
    "....kkk..kkk....",
    "...k432ok432o...",
    "...k321o.o21o...",
    "....ooo...oo....",
    "..kkk..kkk......",
    ".k432ok432o.....",
    ".k321ok321o.....",
    "..ooo..ooo......",
    ".....kkk........",
    "....k432o.......",
    "....o211o.......",
    ".....ooo........",
    "................",
]
_SEED_PAL = make_palette(
    o="362413", k="54381e",
    **{"1": "734e2b", "2": "91663b", "3": "b0814e", "4": "cca06b"},
)

# 保存菌類 (preserved_fungus / fungus_specimen): 傘と柄
_FUNGUS_GRID = [
    "................",
    ".....kkkkkk.....",
    "...kk443332k....",
    "..k44a33a321o...",
    ".k43333332211o..",
    ".k33a33222111o..",
    ".o2221111111oo..",
    "..oooookkkooo...",
    "......k543o.....",
    "......k432o.....",
    "......k432o.....",
    "......k321o.....",
    "......o211o.....",
    ".......ooo......",
    "................",
    "................",
]
_FUNGUS_PAL = make_palette(
    o="3b281c", k="593e2b",
    **{"1": "78563c", "2": "966f50", "3": "b58b68", "4": "cfa986", "5": "e6cbb0", "a": "d9c2a3"},
)

# 天然ゴム植物の種子 (rubber_plant_seed / rubber_plant_propagule): 斑紋のある楕円種子
_RUBBER_SEED_GRID = [
    "................",
    "................",
    ".....kkkkkk.....",
    "...kk443322kk...",
    "..k443a32a111o..",
    ".k43333a22111o..",
    ".k33a222a1111o..",
    ".k3222a111111o..",
    "..o211111111oo..",
    "...oo11111oo....",
    ".....ooooo......",
    "................",
    "................",
    "................",
    "................",
    "................",
]
_RUBBER_SEED_PAL = make_palette(
    o="2b1c14", k="452e21",
    **{"1": "5c3f2e", "2": "75533e", "3": "8f6a52", "4": "ab8469", "a": "3d261a"},
)

# =============================================================================
# 3. 栽培作物ブロック5種 + 収穫物アイテム4種 (#111)
# =============================================================================

# 大麦 (barley_crop): 黄金の穂と細い葉が伸びる穀物株
_BARLEY_CROP_GRID = [
    "................",
    "....kk....kk....",
    "...k54o..k54o...",
    "...k43o.k543o...",
    "..k543o.k432o...",
    "..k432o..k32o...",
    "...k32o.k432o...",
    "...k21o.k321o...",
    "..kggoo.k21oo...",
    ".kg21o.kg21o.kk.",
    "..o11o.k21o.k4o.",
    "...o1o.o11o.k3o.",
    "...k2o.k21o.o1o.",
    "..k21o.o11o.o1o.",
    "..o11o.o11o.o1o.",
    "..oooo.oooo.ooo.",
]
_BARLEY_CROP_PAL = make_palette(
    o="3d3217", k="5c4b22", g="4e632b",
    **{"1": "6b7d39", "2": "8fa349", "3": "bfa652", "4": "d9c16c", "5": "f0dc8c"},
)

# 大豆 (soybean_crop): 複数茎が茂る大豆の株と垂れ下がる豆莢（ステージ3成熟）
_SOYBEAN_CROP_GRID = [
    "................",
    "................",
    "..kk....kk..kk..",
    ".k43k..k43kk43k.",
    ".k321kk3221321o.",
    "..o21k4321121oo.",
    ".kk1kaak11kaak..",
    ".k43kab1k3kab1o.",
    ".k32kaa1o2kaa1o.",
    "..o1121o.o121oo.",
    "..k2111o.k211o..",
    "..o1111o.o111o..",
    "...o11o...o11o..",
    "...k21o...k21o..",
    "...o11o...o11o..",
    "...oooo...oooo..",
]
_SOYBEAN_CROP_PAL = make_palette(
    o="1e3319", k="2f4f26", a="a8bf58", b="d1e384",
    **{"1": "3d6630", "2": "50803e", "3": "689c4f", "4": "87b867"},
)

# 葉菜 (leafy_crop): 畝に並ぶ複数株の葉菜（ステージ3成熟）
_LEAFY_CROP_GRID = [
    "................",
    "................",
    "................",
    "................",
    "...kkk...kkk....",
    "..k432k.k432k...",
    ".k43211k43211k..",
    ".k321a1k321a1o..",
    ".k321a1o321a1o..",
    "..o21a1o21a1oo..",
    ".k321a1k321a1k..",
    ".k211aa1211aa1o.",
    "..o11aa1o11aa1o.",
    "...ooaao..ooaao.",
    "...o1aa1o.o1aa1.",
    "...oooooo.ooooo.",
]
_LEAFY_CROP_PAL = make_palette(
    o="19331c", k="274f2b", a="b8cc9d",
    **{"1": "35693a", "2": "47854b", "3": "60a362", "4": "82c27e"},
)

# 亜麻 (flax_crop): 細い茎の先に淡い青花が咲く繊維作物
_FLAX_CROP_GRID = [
    "................",
    "....kk....kk....",
    "...kbbk..kbbk...",
    "...kcck..kcck...",
    "....kk....kk....",
    "....k3o..k3o....",
    "...k32o.k32o.k..",
    "...o21o.o21kbbk.",
    "..k321o..o2kcck.",
    "..o211o.k321kk..",
    "...o11o.o211o3o.",
    "...k21o..o11o2o.",
    "...o11o..k21o1o.",
    "...o11o..o11o1o.",
    "...o11o..o11o1o.",
    "...oooo..oooooo.",
]
_FLAX_CROP_PAL = make_palette(
    o="233622", k="355233", b="7ea1c9", c="aecbf0",
    **{"1": "446b41", "2": "598755", "3": "73a36d"},
)

# 萌芽更新するヤナギ (coppice_willow): 切り株から細長い枝葉が萌芽する株
_COPPICE_WILLOW_GRID = [
    "................",
    "..kk....kk..kk..",
    ".k43k..k43kk43k.",
    "..k32o.k32ok32o.",
    "..k32o..k21o21o.",
    "...o21o.k21o1o..",
    "..k321o.o11o1o..",
    "...o11o.o11o1o..",
    "....o1o.o1o.oo..",
    "....k1o.k1o.....",
    "...kwwk.kwwk....",
    "..kwwwkkwwwok...",
    "..kwwddwwddwo...",
    "..kwdddwwddwo...",
    "..kdddddddddo...",
    "..ooooooooooo...",
]
_COPPICE_WILLOW_PAL = make_palette(
    o="29241a", k="423828", w="7d684c", d="5e4c36",
    **{"1": "4a663b", "2": "61824d", "3": "7ca163", "4": "9cc27e"},
)

# 麦粒 (barley_grain): 束ねた黄金色の大麦の穂と穀粒
_BARLEY_GRAIN_GRID = [
    "................",
    ".........kkk....",
    "........k543k...",
    ".......k5432o...",
    "......k54321o...",
    ".....k54321oo...",
    "....k54321ok....",
    "...k54321o43k...",
    "..k4321oo321o...",
    "..k321o.k211o...",
    "...o21o.o11oo...",
    "..k32o...oo.....",
    ".k32o...........",
    "..oo............",
    "................",
    "................",
]
_BARLEY_GRAIN_PAL = make_palette(
    o="473514", k="6b501f",
    **{"1": "8c6b2b", "2": "ad873b", "3": "cca44e", "4": "e3be68", "5": "f5db8c"},
)

# 大豆 (soybean): ふっくらした豆莢と粒
_SOYBEAN_GRID = [
    "................",
    "................",
    ".......kkkk.....",
    ".....kk4433k....",
    "....k4433221o...",
    "...k43322211o...",
    "..k43221111oo...",
    "..k322111oo.....",
    "..o2111oo.kkk...",
    "...ooo...kbbak..",
    "........kbbbaa..",
    "........kbaaa1o.",
    ".........oaaa1o.",
    "..........oooo..",
    "................",
    "................",
]
_SOYBEAN_PAL = make_palette(
    o="2a3819", k="425926", a="c2aa65", b="e6d491",
    **{"1": "597834", "2": "739943", "3": "91b858", "4": "b2d674"},
)

# 葉菜 (leafy_greens): 束ねた新鮮な青菜
_LEAFY_GREENS_GRID = [
    "................",
    "................",
    "......kkkkk.....",
    "....kk44333k....",
    "...k44332221k...",
    "..k4332233211o..",
    "..k3322322111o..",
    "..k322221111oo..",
    "...o2211111oo...",
    "....o11aa1oo....",
    ".....oaaao......",
    "....kaaaao......",
    "...kaaa1o.......",
    "...oaa1o........",
    "....ooo.........",
    "................",
]
_LEAFY_GREENS_PAL = make_palette(
    o="19331c", k="264f2b", a="c2d6a7",
    **{"1": "336939", "2": "46874c", "3": "60a863", "4": "84c781"},
)

# ヒラタケ (oyster_mushroom): 重なり合う扇形の淡灰褐色ヒラタケ群
_OYSTER_MUSHROOM_GRID = [
    "................",
    "................",
    ".....kkkkkk.....",
    "...kk554433k....",
    "..k554433221o...",
    "..k443322111o...",
    "...oo22111oo....",
    "..kkk1aaaa1kk...",
    ".k5432aaaa432k..",
    ".k4321aaaa321o..",
    "..o211a11a11oo..",
    "...ooo1111ooo...",
    ".....k2111o.....",
    "......o11o......",
    ".......oo.......",
    "................",
]
_OYSTER_MUSHROOM_PAL = make_palette(
    o="3b342e", k="595048", a="d9cfc3",
    **{"1": "756a60", "2": "918579", "3": "ada195", "4": "c9beb2", "5": "e3dad0"},
)


_ITEM_SPECS = {
    **{
        item_id: (load_template(template_name), _RAW_MINERAL_PALETTES[item_id])
        for item_id, template_name in RAW_MINERAL_TEMPLATES.items()
    },
    "pebble": (_PEBBLE_GRID, _PEBBLE_PAL),
    "flint": (_FLINT_GRID, _FLINT_PAL),
    "dry_branch": (_DRY_BRANCH_GRID, _DRY_BRANCH_PAL),
    "plant_fiber": (_PLANT_FIBER_GRID, _PLANT_FIBER_PAL),
    "preserved_seed": (_SEED_GRID, _SEED_PAL),
    "preserved_fungus": (_FUNGUS_GRID, _FUNGUS_PAL),
    "rubber_plant_seed": (_RUBBER_SEED_GRID, _RUBBER_SEED_PAL),
    "barley_grain": (_BARLEY_GRAIN_GRID, _BARLEY_GRAIN_PAL),
    "soybean": (_SOYBEAN_GRID, _SOYBEAN_PAL),
    "leafy_greens": (_LEAFY_GREENS_GRID, _LEAFY_GREENS_PAL),
    "oyster_mushroom": (_OYSTER_MUSHROOM_GRID, _OYSTER_MUSHROOM_PAL),
}

_BLOCK_SPECS = {
    "dead_grass": (_DEAD_GRASS_GRID, _DEAD_GRASS_PAL),
    "fiber_bundle": (_FIBER_BUNDLE_GRID, _FIBER_BUNDLE_PAL),
    "loose_pebble": (_PEBBLE_GRID, _PEBBLE_PAL),
    "loose_flint": (ground_bottom(_FLINT_GRID), _FLINT_PAL),
    "fallen_branch": (ground_bottom(_DRY_BRANCH_GRID), _DRY_BRANCH_PAL),
    "seed_specimen": (ground_bottom(_SEED_GRID), _SEED_PAL),
    "fungus_specimen": (ground_bottom(_FUNGUS_GRID), _FUNGUS_PAL),
    "rubber_plant_propagule": (ground_bottom(_RUBBER_SEED_GRID), _RUBBER_SEED_PAL),
    "barley_crop": (_BARLEY_CROP_GRID, _BARLEY_CROP_PAL),
    "soybean_crop": (_SOYBEAN_CROP_GRID, _SOYBEAN_CROP_PAL),
    "leafy_crop": (_LEAFY_CROP_GRID, _LEAFY_CROP_PAL),
    "flax_crop": (_FLAX_CROP_GRID, _FLAX_CROP_PAL),
    "coppice_willow": (_COPPICE_WILLOW_GRID, _COPPICE_WILLOW_PAL),
}

GROUNDED_BLOCK_IDS = frozenset(k for k in _BLOCK_SPECS if k != "loose_pebble")


def has_sprite(entry_id):
    return entry_id in _ITEM_SPECS or entry_id in _BLOCK_SPECS


def render_sprite(entry_id):
    if entry_id in _ITEM_SPECS:
        grid, pal = _ITEM_SPECS[entry_id]
        return render_grid(grid, pal)
    if entry_id in _BLOCK_SPECS:
        grid, pal = _BLOCK_SPECS[entry_id]
        return render_grid(grid, pal)
    raise KeyError(f"Unknown nature sprite id: {entry_id}")
