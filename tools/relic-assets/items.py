"""16x16ドット絵作風ガイドに基づく遺物アイテム50品＋土壌汚染測定器1品の決定的生成。"""
import math
import sys
from pathlib import Path

_TOOLS_DIR = Path(__file__).resolve().parents[1]
if str(_TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(_TOOLS_DIR))

from item_templates import concentric_ring_grid, load_template, make_palette, render_grid


def _palette(**mapping):
    return make_palette(**mapping)


# =============================================================================
# 1. 簡易工具2品＋土壌汚染測定器1品 (3品)
# =============================================================================

# 石の打撃具 (stone_hammer): 確定試作。左下木柄→右上両面石頭、持ち手軸(x+y=15)完全左右対称
_STONE_HAMMER_GRID = [
    "................",
    ".......441......",
    "......4ddb1100..",
    ".....4dbb96370..",
    ".....1b9968331..",
    "......1968c861..",
    ".......113869b1.",
    "......025169bd4.",
    ".....0252199bd4.",
    "....07a20.1bd4..",
    "...07a70...14...",
    "..07a70.........",
    ".07a70..........",
    ".0570...........",
    ".000............",
    "................",
]
_STONE_HAMMER_PAL = _palette(**{
    "0": "342216", "1": "2d2c2b", "2": "4e3421", "3": "52442c",
    "4": "44423f", "5": "704e31", "6": "5e5b56", "7": "8e6641",
    "8": "927d52", "9": "7c7871", "a": "ac8054", "b": "9a958c",
    "c": "baa370", "d": "b8b3aa",
})

# 簡易レンチ (simple_wrench): 確定試作。45°両口スパナ、持ち手軸(x+y=15)＋直交軸(x=y)完全4重対称
_SIMPLE_WRENCH_GRID = [
    "................",
    ".........101....",
    "........1550....",
    "........04500...",
    "........0344001.",
    "........0524550.",
    ".......05253451.",
    "......04250001..",
    "..10005240......",
    ".15435250.......",
    ".0554250........",
    ".1004430........",
    "...00540........",
    "....0551........",
    "....101.........",
    "................",
]
_SIMPLE_WRENCH_PAL = _palette(**{
    "0": "242930", "1": "3a424c", "2": "565f6a",
    "3": "7a8490", "4": "a0aab6", "5": "c8d1da",
})

# 土壌汚染測定器 (contamination_meter): 携帯計測器（右上プローブ・緑液晶窓・赤LED・ボタン）
_CONTAMINATION_METER_GRID = [
    "................",
    "...........kk...",
    "..........k98o..",
    ".........k87o...",
    "....kkkkk87o....",
    "...k54444432o...",
    "...k41gggg12o...",
    "...k41gGGg12o...",
    "...k41gGgG12o...",
    "...k41111112o...",
    "...k433rr332o...",
    "...k43023022o...",
    "...k33222221o...",
    "...k32222211o...",
    "....oooooooo....",
    "................",
]
_CONTAMINATION_METER_PAL = _palette(
    o="262c24", k="3e473a",
    r="cc4a3a", g="4e8c58", G="8fd182",
    **{
        "0": "2b3036", "1": "3d454c", "2": "616a5c", "3": "7e8774",
        "4": "9ea68e", "5": "bec4aa", "7": "6a727c", "8": "9aa4ae", "9": "c7d0d8",
    }
)


# =============================================================================
# 2. 金属・構造スクラップ (10品)
#    金属くず7種は共有テンプレート metal_scrap_pile を使用し色パレットで区別する。
# =============================================================================

_METAL_SCRAP_GRID = load_template("metal_scrap_pile")

# 鋼くず (steel_scrap): 中灰＋微錆茶
_STEEL_SCRAP_GRID = _METAL_SCRAP_GRID
_STEEL_SCRAP_PAL = _palette(
    o="22262c", k="383e46", a="7a4e36",
    **{"1": "4e5660", "2": "68717c", "3": "85909c", "4": "a4aeb9", "5": "c4cdd6"},
)

# 鉄くず (iron_scrap): 赤錆茶＋鮮やか赤錆
_IRON_SCRAP_GRID = _METAL_SCRAP_GRID
_IRON_SCRAP_PAL = _palette(
    o="2c1e19", k="463028", a="c76438",
    **{"1": "593f35", "2": "755140", "3": "916146", "4": "a87556", "5": "c29270"},
)

# 銅くず (copper_scrap): 赤銅＋緑青アクセント
_COPPER_SCRAP_GRID = _METAL_SCRAP_GRID
_COPPER_SCRAP_PAL = _palette(
    o="331c14", k="522d20", a="59917e",
    **{"1": "733d28", "2": "965234", "3": "b86942", "4": "d48759", "5": "e8ad7d"},
)

# 合金くず (alloy_scrap): 真鍮金
_ALLOY_SCRAP_GRID = _METAL_SCRAP_GRID
_ALLOY_SCRAP_PAL = _palette(
    o="302716", k="4d3f24", a="785e2a",
    **{"1": "6b5832", "2": "8a7442", "3": "ab9255", "4": "c7b06e", "5": "e0cc8c"},
)

# アルミニウムくず (aluminium_scrap): 高明度銀白
_ALUMINIUM_SCRAP_GRID = _METAL_SCRAP_GRID
_ALUMINIUM_SCRAP_PAL = _palette(
    o="474d54", k="68717a", a="98a3ad",
    **{"1": "8a949e", "2": "a8b2bc", "3": "c4cdd6", "4": "dce3ea", "5": "f0f5fa"},
)

# ステンレス鋼くず (stainless_steel_scrap): 冷青銀
_STAINLESS_STEEL_SCRAP_GRID = _METAL_SCRAP_GRID
_STAINLESS_STEEL_SCRAP_PAL = _palette(
    o="28333d", k="41505e", a="6a8499",
    **{"1": "5f7282", "2": "7f94a6", "3": "a1b6c7", "4": "c5d8e6", "5": "e4f0f8"},
)

# チタンくず (titanium_scrap): 紫味暗銀
_TITANIUM_SCRAP_GRID = _METAL_SCRAP_GRID
_TITANIUM_SCRAP_PAL = _palette(
    o="272430", k="403b4d", a="6a5f82",
    **{"1": "595369", "2": "746d87", "3": "9189a6", "4": "afa7c4", "5": "cfc8e0"},
)

# 木片 (wood_scrap): 裂けた2本のささくれ木片が斜め交差
_WOOD_SCRAP_GRID = [
    "................",
    "..........kk....",
    ".........k54o...",
    "........k432o...",
    "...kk..k4321o...",
    "..k54k.k321o....",
    "..k432k321o.....",
    "...k32221ok.....",
    "....k321o43k....",
    "...k43211321o...",
    "..k4321o2211o...",
    "..k321o..o11o...",
    ".k321o....oo....",
    ".k21o...........",
    "..oo............",
    "................",
]
_WOOD_SCRAP_PAL = _palette(
    o="302014", k="4c3320",
    **{"1": "6b4a2e", "2": "87603d", "3": "a3784f", "4": "bd9368", "5": "d6b287"}
)

# ガラス片 (glass_scrap): 鋭角に割れた大小2枚の半透明風ガラス破片
_GLASS_SCRAP_GRID = [
    "................",
    "........kk......",
    ".......k54o.....",
    "......k543o.....",
    ".....k43532o....",
    "....k435321o....",
    "...k432321o.....",
    "..k532221o.kk...",
    "..k42211o.k54o..",
    "...k211o.k5432o.",
    "....koo.k43521o.",
    ".......k32321o..",
    "......k32211o...",
    ".......ooooo....",
    "................",
    "................",
]
_GLASS_SCRAP_PAL = _palette(
    o="385566", k="567c91",
    **{"1": "76a2b8", "2": "98c2d6", "3": "b9dce8", "4": "d8eff5", "5": "f2fafc"}
)

# 断熱材片 (insulation_scrap): もこもこグラスウール綿＋片側アルミ箔裏打ち
_INSULATION_SCRAP_GRID = [
    "................",
    ".....kkkk.......",
    "....k5443kk.....",
    "...k5433443k....",
    "..k543223432k...",
    "..k432233221o...",
    ".k432332211oo...",
    ".k32222111oaao..",
    "..k221111oaAAo..",
    "..k21111oaA9ao..",
    "...o111oaA98o...",
    "....oooaA98o....",
    "......oa98o.....",
    ".......ooo......",
    "................",
    "................",
]
_INSULATION_SCRAP_PAL = _palette(
    o="4a3f2c", k="6b5c42",
    a="7f8891", A="c6d0d9",
    **{"1": "8c7b58", "2": "ab986e", "3": "c7b487", "4": "decda2", "5": "efe2be", "8": "596169", "9": "9fa8b0"}
)


# =============================================================================
# 3. 機械部品 (12品)
# =============================================================================

# 軸受 (bearing): 正規の14px対称円（外輪・8方向鋼球軌道・内輪・中央穴）
def _bearing_decorator(x, y, dist, ch):
    if ch in ("k", "o"):
        return ch
    if 3.2 <= dist < 4.85:
        angle = math.atan2(y - 7.5, x - 7.5)
        sector = abs(((angle + math.pi) % (math.pi / 4.0)) - math.pi / 8.0)
        if sector > 0.20:
            return "5" if (x - 7.5) + (y - 7.5) < 0.0 else "4"
        return "1"
    return ch


_BEARING_GRID = concentric_ring_grid(
    outer_r=6.9,
    inner_r=2.1,
    levels=("1", "2", "3", "4"),
    decorator=_bearing_decorator,
)
_BEARING_PAL = _palette(
    o="232830", k="3b424d",
    **{"1": "565f6c", "2": "737d8c", "3": "949fad", "4": "b8c2cf", "5": "dce4ee"}
)

# 歯車 (gear): 参考画像準拠の8方向放射歯＋中央2x2角穴の対称平歯車
_GEAR_GRID = load_template("spur_gear_8")
_GEAR_PAL = _palette(
    o="25282e", k="3e434c",
    **{"1": "595f6b", "2": "757d8a", "3": "959eab", "4": "b8c1cc", "5": "dce3ec"}
)

# 弁 (valve): 赤い丸ハンドルホイール付きT字真鍮ゲートバルブ
_VALVE_GRID = [
    "................",
    "....rrrrrrrr....",
    "...rRRrRRrRRr...",
    "...rRrrRRrrRr...",
    "....rrrrrrrr....",
    ".......k3o......",
    "......k431o.....",
    "..kk..k321o.kk..",
    ".k43kk4321kk31o.",
    ".k433432213211o.",
    ".k322322112111o.",
    ".k211211111111o.",
    "..oo..o111o.oo..",
    ".......ooo......",
    "................",
    "................",
]
_VALVE_PAL = _palette(
    o="332616", k="523e24", r="6e1c1c", R="c93c36",
    **{"1": "735a34", "2": "947644", "3": "b59457", "4": "d4b572"}
)

# モーター部品 (motor_part): 冷却フィン付き円筒筐体＋銅巻線覗き窓＋回転軸
_MOTOR_PART_GRID = [
    "................",
    "...........kk...",
    "..........k54o..",
    ".....kkkkk43o...",
    "....k4332k3o....",
    "...k432211o.....",
    "..k431cCC12o....",
    "..k32cCCc121o...",
    ".k431cCc1211o...",
    ".k322111211o....",
    ".k32121211o.....",
    "..k212121o......",
    "...k1211o.......",
    "....oooo........",
    "................",
    "................",
]
_MOTOR_PART_PAL = _palette(
    o="23272d", k="3c424c", c="8a482b", C="cf7b4c",
    **{"1": "535a66", "2": "707885", "3": "919aa8", "4": "b4becb", "5": "d8e0eb"}
)

# 精密機構 (precision_mechanism): 銀フレーム内の真鍮小歯車2枚＋ルビー軸受石
_PRECISION_MECHANISM_GRID = [
    "................",
    "....kkkkkkkk....",
    "...k43333322o...",
    "..k43bb222221o..",
    "..k3bBBb21431o..",
    "..k3bBrb24321o..",
    "..k32bb2132b1o..",
    "..k3221122bBbo..",
    "..k2243212bRbo..",
    "..k24321122bbo..",
    "..k2321122111o..",
    "...k21111111o...",
    "....oooooooo....",
    "................",
    "................",
    "................",
]
_PRECISION_MECHANISM_PAL = _palette(
    o="262b33", k="404854",
    b="8a6f36", B="cfb05f", r="b82e45", R="e8586e",
    **{"1": "5b6473", "2": "7b8696", "3": "a1acb8", "4": "cbd4de"}
)

# 配管片 (pipe_fragment): 両端フランジ付きL字エルボ鋼管
_PIPE_FRAGMENT_GRID = [
    "................",
    "........kkkkkk..",
    "........k4321o..",
    "........k3211o..",
    ".........k32o...",
    "........k4321o..",
    ".......k43211o..",
    "..kk..k43211o...",
    ".k43kk43211o....",
    ".k43343211o.....",
    ".k3223211o......",
    ".k211211o.......",
    "..oo.ooo........",
    "................",
    "................",
    "................",
]
_PIPE_FRAGMENT_PAL = _palette(
    o="282a2e", k="44474d",
    **{"1": "61656c", "2": "7e838c", "3": "9fa5ad", "4": "c2c8d0"}
)

# 締結部品 (fastener): 斜め六角ボルト＋右下に六角ナット
_FASTENER_GRID = [
    "................",
    "........kkkk....",
    ".......k5443k...",
    "......k543321o..",
    "......k432211o..",
    ".......k3211o...",
    "......k4321o....",
    ".....k3231o.....",
    "....k4321o.kkk..",
    "...k3231o.k432o.",
    "..k4321o.k42o1o.",
    ".k3221o..k3111o.",
    ".k211o....oooo..",
    "..ooo...........",
    "................",
    "................",
]
_FASTENER_PAL = _palette(
    o="24282e", k="3e454f",
    **{"1": "5a6370", "2": "798391", "3": "9aa5b3", "4": "bec7d4", "5": "dee5ee"}
)

# ばね (spring): 4段螺旋コイルスプリング
_SPRING_GRID = [
    "................",
    ".....kkkkkk.....",
    "....k544332o....",
    "....k321112o....",
    ".....o11234o....",
    "....k544321o....",
    "....k321112o....",
    ".....o11234o....",
    "....k544321o....",
    "....k321112o....",
    ".....o11234o....",
    "....k544321o....",
    "....k321111o....",
    ".....oooooo.....",
    "................",
    "................",
]
_SPRING_PAL = _palette(
    o="242830", k="3d4450",
    **{"1": "586170", "2": "788292", "3": "9ba5b5", "4": "bfc8d6", "5": "e0e7f0"}
)

# シールリング (seal_ring): 正規の14px対称円Oリング（黒ゴム＋左上ゴム艶）
_SEAL_RING_GRID = concentric_ring_grid(
    outer_r=6.9,
    inner_r=3.6,
    levels=("0", "1", "2", "3", "4"),
)
_SEAL_RING_PAL = _palette(
    o="16181c", k="262930",
    **{"0": "30343d", "1": "424752", "2": "59606e", "3": "767e8f", "4": "99a2b3"}
)

# 真空シール (vacuum_seal): 正規の14px対称金属フランジ＋内側橙バイトンリング＋4ボルト穴
_VACUUM_BOLTS = frozenset(((4, 4), (11, 4), (4, 11), (11, 11)))


def _vacuum_seal_decorator(x, y, dist, ch):
    if ch in ("k", "o"):
        return ch
    if (x, y) in _VACUUM_BOLTS:
        return "o"
    if dist <= 4.35:
        return "R" if (x - 7.5) + (y - 7.5) < 0.5 else "r"
    return ch


_VACUUM_SEAL_GRID = concentric_ring_grid(
    outer_r=6.9,
    inner_r=2.8,
    levels=("1", "2", "3", "4"),
    decorator=_vacuum_seal_decorator,
)
_VACUUM_SEAL_PAL = _palette(
    o="262a30", k="414852", r="8c3e1e", R="d97136",
    **{"1": "5f6875", "2": "808b99", "3": "a5b0bd", "4": "cad4e0"}
)

# 耐熱板 (heat_resistant_plate): 濃炭灰〜暗赤茶の角張った厚手セラミック耐熱タイル板
_HEAT_RESISTANT_PLATE_GRID = [
    "................",
    "......kkkkkkk...",
    ".....k4433322o..",
    "....k43222221o..",
    "...k432o22o211o.",
    "..k43222222211o.",
    ".k432221122211o.",
    ".k32221122211o..",
    ".k3222222211o...",
    ".k22o22o211o....",
    ".k21111111o.....",
    ".k1111111o......",
    "..ooooooo.......",
    "................",
    "................",
    "................",
]
_HEAT_RESISTANT_PLATE_PAL = _palette(
    o="241d1c", k="3d312f",
    **{"1": "574643", "2": "735d58", "3": "8f7670", "4": "ad938c"}
)

# 遮蔽板 (shielding_plate): 重厚な鉛青灰の面取り装甲板＋四隅リベット＋黄黒識別帯
_SHIELDING_PLATE_GRID = [
    "................",
    "...kkkkkkkkkk...",
    "..k4433333322k..",
    ".k4o32222222o1o.",
    ".k432222222211o.",
    ".k322222222211o.",
    ".k32yyyyyyyy11o.",
    ".k32y0y0y0y011o.",
    ".k322222222211o.",
    ".k322222222111o.",
    ".k222222221111o.",
    ".k2o11111111o1o.",
    "..o2111111111o..",
    "...oooooooooo...",
    "................",
    "................",
]
_SHIELDING_PLATE_PAL = _palette(
    o="1e232b", k="333b47", y="cca038",
    **{"0": "26292e", "1": "4a5463", "2": "667385", "3": "8593a6", "4": "a8b6c7"}
)


# =============================================================================
# 4. 電気・化学・光学 (13品)
# =============================================================================

# 回収した電池 (salvaged_battery): 金属正極突起＋深緑ボディ＋黄土帯の乾電池
_SALVAGED_BATTERY_GRID = [
    "................",
    "......kkkk......",
    "......k54o......",
    "....kk4332kk....",
    "...k3gggggg2o...",
    "...k3gGGGgg2o...",
    "...k3gggggg2o...",
    "...k3yyyyyy2o...",
    "...k3yYYyyy2o...",
    "...k3gGGggg2o...",
    "...k3gGGggg2o...",
    "...k3gggggg2o...",
    "...k43322211o...",
    "....oooooooo....",
    "................",
    "................",
]
_SALVAGED_BATTERY_PAL = _palette(
    o="1e2621", k="344038",
    g="396649", G="58916a", y="b0883a", Y="dec06a",
    **{"1": "596169", "2": "78828c", "3": "9aa4ae", "4": "bec7d0", "5": "e0e7ee"}
)

# 電子基板 (circuit_board): 緑PCB＋黒IC＋金エッジピン＋銅配線
_CIRCUIT_BOARD_GRID = [
    "................",
    "..kkkkkkkkkkkk..",
    ".k332222222221o.",
    ".k32y222222c21o.",
    ".k32y200002c21o.",
    ".k322201102221o.",
    ".k32c201102y21o.",
    ".k32c200002y21o.",
    ".k22c222222221o.",
    ".k2222yyyy2211o.",
    ".k211111111111o.",
    "..oY1Y1Y1Y1Y1o..",
    "..oY1Y1Y1Y1Y1o..",
    "...oooooooooo...",
    "................",
    "................",
]
_CIRCUIT_BOARD_PAL = _palette(
    o="182b1d", k="27472f",
    c="b87644", y="9e8238", Y="dbb856",
    **{"0": "202429", "1": "396344", "2": "4e855c", "3": "6da87a"}
)

# 巻線 (coil_winding): 上下フランジ付きボビン＋銅エナメル線＋リード線2本
_COIL_WINDING_GRID = [
    "................",
    "....kkkkkkkk....",
    "...k33222221o...",
    "....k432221o....",
    "....kcCCCcco....",
    "....kcccccc1....",
    "....kcCCCcco....",
    "....kcccccc1....",
    "....kcCCCcco....",
    "....kcccccc1....",
    "....kcCCCcco....",
    "...k33222221o...",
    "....ooo2o2oo....",
    ".......c.c......",
    ".......c.C......",
    "................",
]
_COIL_WINDING_PAL = _palette(
    o="26262a", k="40424a",
    c="9c5130", C="d98452",
    **{"1": "595e69", "2": "7a808d", "3": "a1a8b5", "4": "c4cbd6"}
)

# 電極 (electrode): 45°対称炭素棒＋右上真鍮端子キャップ
_ELECTRODE_GRID = [
    "................",
    "...........kk...",
    "..........kBBk..",
    ".........kBbBbo.",
    "........k3bBbo..",
    ".......k321bo...",
    "......k3210o....",
    ".....k3210o.....",
    "....k3210o......",
    "...k3210o.......",
    "..k3210o........",
    ".k3210o.........",
    ".k210o..........",
    "..ooo...........",
    "................",
    "................",
]
_ELECTRODE_PAL = _palette(
    o="191a1f", k="2c2e36",
    b="8f7136", B="d9b762",
    **{"0": "353842", "1": "4a4e5c", "2": "676c7d", "3": "8b91a3"}
)

# センサー (sensor): 金属プローブ本体＋青光学レンズ先端＋後端ケーブル
_SENSOR_GRID = [
    "................",
    ".........kkkk...",
    "........kBBbbk..",
    ".......kB55Bbbo.",
    "......k43bbBBbo.",
    ".....k43221bbo..",
    "....k432211oo...",
    "...k432111o.....",
    "...k32111o......",
    "....k211o.......",
    "....k00o........",
    "...k00o.........",
    "..k00o..........",
    "..k0o...........",
    "...o............",
    "................",
]
_SENSOR_PAL = _palette(
    o="20262e", k="38424f",
    b="366f9e", B="67b5e8",
    **{"0": "2f333a", "1": "55606e", "2": "758291", "3": "9aa7b5", "4": "c0ccd9", "5": "dff4ff"}
)

# ケーブル片 (cable_fragment): S字黒被覆ケーブル＋両端から覗く赤青銅芯線
_CABLE_FRAGMENT_GRID = [
    "................",
    "..........rr....",
    ".........kccbb..",
    ".......kk211o...",
    "......k32100o...",
    ".....k3210oo....",
    ".....k210o......",
    "......k210k.....",
    ".......k210o....",
    ".......k210o....",
    "......k3210o....",
    "....kk3210o.....",
    "..rr2210oo......",
    "..ccbb0o........",
    "................",
    "................",
]
_CABLE_FRAGMENT_PAL = _palette(
    o="17191d", k="282b32",
    r="cc4139", b="3c78bd", c="d4844e",
    **{"0": "333842", "1": "494f5c", "2": "656c7a", "3": "878f9e"}
)

# 電子部品 (electronic_component): DIP ICチップ（銀ピン4対・ノッチ・型番印字）
_ELECTRONIC_COMPONENT_GRID = [
    "................",
    ".....kkkkkk.....",
    "....k210012o....",
    "..kk11111111kk..",
    "..k53211111234..",
    "..kk11333111kk..",
    "..k53211111234..",
    "..kk11221111kk..",
    "..k53211111234..",
    "..kk11111111kk..",
    "..k53211111234..",
    "..kk11111111kk..",
    "....k100001o....",
    ".....oooooo.....",
    "................",
    "................",
]
_ELECTRONIC_COMPONENT_PAL = _palette(
    o="181a1f", k="2b2e36",
    **{"0": "262930", "1": "3a3e47", "2": "565b66", "3": "7d8491", "4": "a6aebc", "5": "cfd7e3"}
)

# 密封触媒 (catalyst): 金属キャップ付きガラスアンプル＋多孔質触媒ペレット
_CATALYST_GRID = [
    "................",
    "......kkkk......",
    ".....k4332o.....",
    ".....k3221o.....",
    "....kg5443go....",
    "....kg5pp3go....",
    "....kg4pPpgo....",
    "....kg3PpPgo....",
    "....kg3pPpgo....",
    "....kg3PpPgo....",
    "....kg2pp2go....",
    "....kg2222go....",
    ".....kggggo.....",
    "......oooo......",
    "................",
    "................",
]
_CATALYST_PAL = _palette(
    o="28333b", k="465866",
    g="7fa8bd", p="6d7d87", P="aebdc7",
    **{"1": "5f6770", "2": "838d96", "3": "a9b6bf", "4": "ccd8e0", "5": "ebf5fa"}
)

# 密封薬品粉末 (chemical_powder): 圧着シール付きアルミパウチ袋＋淡青ラベル＋粉末山マーク
_CHEMICAL_POWDER_GRID = [
    "................",
    "...k4k4k4k4kk...",
    "...k33333322o...",
    "..k4333333221o..",
    "..k43bbbbbb21o..",
    "..k43bb55bb21o..",
    "..k43b5555b21o..",
    "..k43bbbbbb21o..",
    "..k3322222221o..",
    "..k322b2b2211o..",
    "..k3222222111o..",
    "..k2222221111o..",
    "...k21111111o...",
    "...o1o1o1o1oo...",
    "................",
    "................",
]
_CHEMICAL_POWDER_PAL = _palette(
    o="353c45", k="545f6e",
    b="4d85a8",
    **{"1": "74808f", "2": "94a0b0", "3": "b5c0cf", "4": "d4dde8", "5": "eef4fa"}
)

# 複合材片 (composite_fragment): CFRP綾織り模様の積層破片
_COMPOSITE_FRAGMENT_GRID = [
    "................",
    "......kkkkk.....",
    ".....k32321k....",
    "....k3232121k...",
    "...k232123211o..",
    "..k3212321211o..",
    "..k2123212111o..",
    ".k3232121211o...",
    ".k232121211o....",
    ".k32121211o.....",
    "..k444441o......",
    "...k4331o.......",
    "....oooo........",
    "................",
    "................",
    "................",
]
_COMPOSITE_FRAGMENT_PAL = _palette(
    o="1a1c21", k="2c3038",
    **{"1": "3d424d", "2": "535a68", "3": "6d7687", "4": "968d76"}
)

# フィルターカートリッジ (filter_cartridge): 上下樹脂キャップ＋縦プリーツ白濾紙
_FILTER_CARTRIDGE_GRID = [
    "................",
    ".....kkkkkk.....",
    "....k222211o....",
    "...k22111110o...",
    "...k43434342o...",
    "...k54545453o...",
    "...k54545453o...",
    "...k54545453o...",
    "...k54545453o...",
    "...k54545453o...",
    "...k43434342o...",
    "...k22111110o...",
    "....k111100o....",
    ".....oooooo.....",
    "................",
    "................",
]
_FILTER_CARTRIDGE_PAL = _palette(
    o="22272e", k="39414c",
    **{"0": "424a57", "1": "5c6675", "2": "7a8596", "3": "b0b6bd", "4": "d2d7dc", "5": "edf0f2"}
)

# セラミック片 (ceramic_fragment): 鋭い割れ角を持つ白磁器片（釉薬面＋素焼き割れ断面）
_CERAMIC_FRAGMENT_GRID = [
    "................",
    ".........kkk....",
    ".......kk543o...",
    ".....kk55432o...",
    "...kk5443321o...",
    "..k554332211o...",
    "..k44332211co...",
    "...k332211cCo...",
    "...k32211cCco...",
    "....k221cCco....",
    "....k21cCco.....",
    ".....k1cco......",
    "......ooo.......",
    "................",
    "................",
    "................",
]
_CERAMIC_FRAGMENT_PAL = _palette(
    o="47443e", k="6b665d",
    c="9c9488", C="bfb6a8",
    **{"1": "8c877e", "2": "adaba2", "3": "cccac2", "4": "e3e1da", "5": "f5f3ed"}
)

# 光学レンズ (optical_lens): 正規の14px対称暗金属鏡筒リング＋円形シアン光学ガラス面
def _optical_lens_decorator(x, y, dist, ch):
    if ch in ("k", "o"):
        return ch
    if dist <= 4.85:
        dx, dy = x - 7.5, y - 7.5
        if dx < 0 and dy < 0 and 1.8 <= dist <= 3.6:
            return "5" if dist >= 2.6 else "4"
        if dx > 1.0 and dy > 1.0 and 2.2 <= dist <= 3.2:
            return "4"
        return "B" if dx + dy < 0.8 else "b"
    return ch


_OPTICAL_LENS_GRID = concentric_ring_grid(
    outer_r=6.9,
    inner_r=0.0,
    levels=("0", "1", "2"),
    inner_edge=None,
    decorator=_optical_lens_decorator,
)
_OPTICAL_LENS_PAL = _palette(
    o="1b1f26", k="303742",
    b="366987", B="5ba2c7",
    **{"0": "3b424f", "1": "566070", "2": "788496", "4": "a2dcf0", "5": "e3f8ff"}
)


# =============================================================================
# 5. 生活・医療・容器・資料 (13品)
# =============================================================================

# 回収した布 (salvaged_cloth): 折り畳まれたくすみ灰青の平たい布束＋重ね段差・ほつれ端
_SALVAGED_CLOTH_GRID = [
    "................",
    "................",
    "....kkkkkkkkk...",
    "...k554443332o..",
    "..k54433322211o.",
    "..k43322211111o.",
    ".kk32222222221o.",
    ".k443333322211o.",
    ".k332222221111o.",
    ".k22111111111o..",
    ".k3222222211o...",
    "..k21111111o....",
    "..oo11ooo1o.....",
    "....oo...o......",
    "................",
    "................",
]
_SALVAGED_CLOTH_PAL = _palette(
    o="2b323b", k="444f5c",
    **{"1": "5c6a7a", "2": "768696", "3": "93a3b3", "4": "b2c0cf", "5": "cfdbe6"}
)

# 密封潤滑剤缶 (lubricant_can): 細ノズル注ぎ口付き赤金属オイル缶
_LUBRICANT_CAN_GRID = [
    "................",
    "...........kk...",
    "..........k54o..",
    ".........k43o...",
    "........k43o....",
    "....kkkk32o.....",
    "...k3333322kk...",
    "...kRRrrRRr21o..",
    "...kR5RRrrro1o..",
    "...kRRr0rRro1o..",
    "...kRr000rro1o..",
    "...kRr000rr21o..",
    "...kRrr0rrro....",
    "...krrrrrrro....",
    "....ooooooo.....",
    "................",
]
_LUBRICANT_CAN_PAL = _palette(
    o="361816", k="592924",
    r="942e26", R="c94236",
    **{"0": "2a2826", "1": "596169", "2": "7a848e", "3": "a1abb5", "4": "c4cdd6", "5": "e89d8a"}
)

# 作業上着 (work_jacket): 襟・両袖・前ファスナー・黄反射帯付き紺作業ブルゾン
_WORK_JACKET_GRID = [
    "................",
    ".....kk..kk.....",
    "....k43kk32k....",
    "..kk43300321kk..",
    ".k433330022211o.",
    ".k433220022111o.",
    ".k332220021111o.",
    ".k32o320021o11o.",
    ".k21o320021o11o.",
    "..oo.kYYYYo.oo..",
    ".....k3002o.....",
    ".....k3002o.....",
    ".....k2001o.....",
    ".....oooooo.....",
    "................",
    "................",
]
_WORK_JACKET_PAL = _palette(
    o="1c2533", k="2d3c52", Y="d4b54a",
    **{"0": "26303d", "1": "394c66", "2": "4d6585", "3": "6581a6", "4": "84a0c4"}
)

# 作業靴 (work_boots): 厚底黒ゴムソール＋暗茶革ワークブーツ側面
_WORK_BOOTS_GRID = [
    "................",
    "....kkkkk.......",
    "....k4321o......",
    "....k4325o......",
    "....k4321o......",
    "....k3325o......",
    "....k3221o......",
    "....k32221kk....",
    "...k43222232k...",
    "...k322222221o..",
    "...k322222221o..",
    "...k211111111o..",
    "...k000000000o..",
    "...k000oo0000o..",
    "....ooooooooo...",
    "................",
]
_WORK_BOOTS_PAL = _palette(
    o="211712", k="38261c",
    **{"0": "2b2c30", "1": "543826", "2": "734e35", "3": "916647", "4": "ad7f5c", "5": "c2a882"}
)

# 保護手袋 (protective_gloves): 親指＋指先分かれ＋カフス帯付き防護グローブ
_PROTECTIVE_GLOVES_GRID = [
    "................",
    "......kk.kk.....",
    ".....k43k43k....",
    "....k432k321k...",
    "....k43223211o..",
    "..kk.k3222211o..",
    ".k43kk3222211o..",
    ".k43223222211o..",
    "..o3222222111o..",
    "...o222222111o..",
    "....k2222211o...",
    "....k0000000o...",
    "....k3222211o...",
    "....k2222111o...",
    ".....ooooooo....",
    "................",
]
_PROTECTIVE_GLOVES_PAL = _palette(
    o="302a1a", k="4f462c",
    **{"0": "423b2c", "1": "70633e", "2": "948352", "3": "b5a269", "4": "d4c285"}
)

# 医薬品 (medical_supplies): 持ち手付き白救急箱＋赤十字マーク
_MEDICAL_SUPPLIES_GRID = [
    "................",
    ".....kkkkkk.....",
    "....k322221o....",
    "..kkk1oooo1kkk..",
    ".k555444444332o.",
    ".k54444rr44332o.",
    ".k54444RR44332o.",
    ".k444rrRRrr322o.",
    ".k444RRRRRR322o.",
    ".k44444RR44221o.",
    ".k43344rr44221o.",
    ".k333333332211o.",
    ".k222222221111o.",
    "..oooooooooooo..",
    "................",
    "................",
]
_MEDICAL_SUPPLIES_PAL = _palette(
    o="383e45", k="5c6670",
    r="a82c2c", R="de3c3c",
    **{"1": "8a949e", "2": "aeb7c0", "3": "ccd4dc", "4": "e3e9ee", "5": "f5f8fa"}
)

# 包帯 (bandage): 巻かれた白ロール包帯＋右下へほどけた布端
_BANDAGE_GRID = [
    "................",
    "....kkkkkk......",
    "...k554432k.....",
    "..k54222232k....",
    "..k542002321o...",
    "..k542222221o...",
    "..k444433221o...",
    "..k433332211o...",
    "..k333222111o...",
    "..k322221112k...",
    "...o221111243k..",
    "....ooo1123432o.",
    ".......oo23221o.",
    ".........ooooo..",
    "................",
    "................",
]
_BANDAGE_PAL = _palette(
    o="3d424a", k="616873",
    **{"0": "4f5561", "1": "8c939e", "2": "adb4bf", "3": "ccd2db", "4": "e3e7ed", "5": "f5f7fa"}
)

# 缶詰 (canned_food): 銀リム金属円筒缶＋赤茶ラベル帯
_CANNED_FOOD_GRID = [
    "................",
    "....kkkkkkkk....",
    "...k54433322o...",
    "...k32222211o...",
    "...k43333221o...",
    "...kRRrrrrr1o...",
    "...kR5RRRrr1o...",
    "...kRRyyyyy1o...",
    "...kRRrrrrr1o...",
    "...kRrrrrrr1o...",
    "...k32222211o...",
    "...k43332211o...",
    "....oooooooo....",
    "................",
    "................",
    "................",
]
_CANNED_FOOD_PAL = _palette(
    o="2c2b2e", k="4a494f",
    r="993e2e", R="c95742", y="d9b968",
    **{"1": "6b727a", "2": "8c949e", "3": "aeb7c2", "4": "ced6e0", "5": "e38f7d"}
)

# 保存食 (preserved_rations): オリーブドラブの真空レトルトパック
_PRESERVED_RATIONS_GRID = [
    "................",
    "...kkkkkkkkkk...",
    "...k32323232o...",
    "..k4333333221o..",
    "..k4332222221o..",
    "..k432yyyyy21o..",
    "..k332y222y21o..",
    "..k322yyyyy11o..",
    "..k3222222211o..",
    "..k3222222111o..",
    "..k2222221111o..",
    "..k2111111111o..",
    "...k21212121o...",
    "...oooooooooo...",
    "................",
    "................",
]
_PRESERVED_RATIONS_PAL = _palette(
    o="23291c", k="3b4530", y="c7b887",
    **{"1": "4e593e", "2": "667350", "3": "818f67", "4": "9eab80"}
)

# 密封水容器 (sealed_water_container): 持ち手付き水色ポリタンク（ジェリカン型）
_SEALED_WATER_CONTAINER_GRID = [
    "................",
    "....kkkk........",
    "....k54o........",
    "...k433kkkkkk...",
    "..k4332222221o..",
    "..k43222oo221o..",
    "..k33222oo221o..",
    "..k32bbbbbbb1o..",
    "..k32bB5bbbb1o..",
    "..k32bBBbbbb1o..",
    "..k22bbbbbbb1o..",
    "..k21bbbbbb11o..",
    "..k2111111111o..",
    "...oooooooooo...",
    "................",
    "................",
]
_SEALED_WATER_CONTAINER_PAL = _palette(
    o="203547", k="365875",
    b="3878a8", B="67b0e0",
    **{"1": "598bb0", "2": "7aa9cc", "3": "a1c7e3", "4": "c7e0f2", "5": "e8f5fc"}
)

# 密封油容器 (sealed_oil_container): 濃炭灰の角型オイルボトル＋黄キャップ＋琥珀油窓
_SEALED_OIL_CONTAINER_GRID = [
    "................",
    ".....kkkk.......",
    ".....kYYo.......",
    "....k3221kkk....",
    "...k32222110o...",
    "..k322111o10o...",
    "..k321aa1o10o...",
    "..k221aA1o10o...",
    "..k221aa1110o...",
    "..k211aa1100o...",
    "..k211111100o...",
    "..k111111000o...",
    "..k100000000o...",
    "...ooooooooo....",
    "................",
    "................",
]
_SEALED_OIL_CONTAINER_PAL = _palette(
    o="191b1f", k="2c3038",
    Y="d9b33a", a="9e6b24", A="d69b3c",
    **{"0": "333842", "1": "484f5c", "2": "636c7d", "3": "848fa3"}
)

# 密封試薬容器 (sealed_reagent_container): 細首褐色試薬瓶＋黒密閉栓＋紫薬液＋白ラベル
_SEALED_REAGENT_CONTAINER_GRID = [
    "................",
    "......kkkk......",
    "......k00o......",
    "......k32o......",
    "......k32o......",
    ".....k4321o.....",
    "....k432211o....",
    "...k43wwww11o...",
    "...k33w11w11o...",
    "...k32wwww11o...",
    "...k3pPPPpp1o...",
    "...k2pPPppp1o...",
    "...k2pppppp1o...",
    "....oooooooo....",
    "................",
    "................",
]
_SEALED_REAGENT_CONTAINER_PAL = _palette(
    o="2b1d14", k="4a3121",
    w="e3dfd3", p="6e3380", P="a85cc2",
    **{"0": "2c2f36", "1": "6b482f", "2": "8c603e", "3": "ad7a50", "4": "cc996c"}
)

# 記録資料 (archive_document): 書類束＋折り目＋文字行＋赤スタンプ
_ARCHIVE_DOCUMENT_GRID = [
    "................",
    "...kkkkkkkk.....",
    "..k54444432k....",
    "..k544444321k...",
    "..k5411114321o..",
    "..k4444444432o..",
    "..k4411111432o..",
    "..k4444444432o..",
    "..k4411114r32o..",
    "..k344444rR22o..",
    "..k3411144r22o..",
    "..k3333333221o..",
    "..k2222222111o..",
    "...oooooooooo...",
    "................",
    "................",
]
_ARCHIVE_DOCUMENT_PAL = _palette(
    o="473e30", k="6b5e48",
    r="a83832", R="d9534a",
    **{"1": "7a7368", "2": "9e9076", "3": "bfb295", "4": "dbd0b6", "5": "f0e8d5"}
)


# =============================================================================
# 登録マップ
# =============================================================================

_ITEM_SPECS = {
    # 簡易工具＋土壌汚染測定器 (3)
    "stone_hammer": (_STONE_HAMMER_GRID, _STONE_HAMMER_PAL),
    "simple_wrench": (_SIMPLE_WRENCH_GRID, _SIMPLE_WRENCH_PAL),
    "contamination_meter": (_CONTAMINATION_METER_GRID, _CONTAMINATION_METER_PAL),
    # 金属・構造スクラップ (10)
    "steel_scrap": (_STEEL_SCRAP_GRID, _STEEL_SCRAP_PAL),
    "iron_scrap": (_IRON_SCRAP_GRID, _IRON_SCRAP_PAL),
    "copper_scrap": (_COPPER_SCRAP_GRID, _COPPER_SCRAP_PAL),
    "alloy_scrap": (_ALLOY_SCRAP_GRID, _ALLOY_SCRAP_PAL),
    "aluminium_scrap": (_ALUMINIUM_SCRAP_GRID, _ALUMINIUM_SCRAP_PAL),
    "stainless_steel_scrap": (_STAINLESS_STEEL_SCRAP_GRID, _STAINLESS_STEEL_SCRAP_PAL),
    "titanium_scrap": (_TITANIUM_SCRAP_GRID, _TITANIUM_SCRAP_PAL),
    "wood_scrap": (_WOOD_SCRAP_GRID, _WOOD_SCRAP_PAL),
    "glass_scrap": (_GLASS_SCRAP_GRID, _GLASS_SCRAP_PAL),
    "insulation_scrap": (_INSULATION_SCRAP_GRID, _INSULATION_SCRAP_PAL),
    # 機械部品 (12)
    "bearing": (_BEARING_GRID, _BEARING_PAL),
    "gear": (_GEAR_GRID, _GEAR_PAL),
    "valve": (_VALVE_GRID, _VALVE_PAL),
    "motor_part": (_MOTOR_PART_GRID, _MOTOR_PART_PAL),
    "precision_mechanism": (_PRECISION_MECHANISM_GRID, _PRECISION_MECHANISM_PAL),
    "pipe_fragment": (_PIPE_FRAGMENT_GRID, _PIPE_FRAGMENT_PAL),
    "fastener": (_FASTENER_GRID, _FASTENER_PAL),
    "spring": (_SPRING_GRID, _SPRING_PAL),
    "seal_ring": (_SEAL_RING_GRID, _SEAL_RING_PAL),
    "vacuum_seal": (_VACUUM_SEAL_GRID, _VACUUM_SEAL_PAL),
    "heat_resistant_plate": (_HEAT_RESISTANT_PLATE_GRID, _HEAT_RESISTANT_PLATE_PAL),
    "shielding_plate": (_SHIELDING_PLATE_GRID, _SHIELDING_PLATE_PAL),
    # 電気・化学・光学 (13)
    "salvaged_battery": (_SALVAGED_BATTERY_GRID, _SALVAGED_BATTERY_PAL),
    "circuit_board": (_CIRCUIT_BOARD_GRID, _CIRCUIT_BOARD_PAL),
    "coil_winding": (_COIL_WINDING_GRID, _COIL_WINDING_PAL),
    "electrode": (_ELECTRODE_GRID, _ELECTRODE_PAL),
    "sensor": (_SENSOR_GRID, _SENSOR_PAL),
    "cable_fragment": (_CABLE_FRAGMENT_GRID, _CABLE_FRAGMENT_PAL),
    "electronic_component": (_ELECTRONIC_COMPONENT_GRID, _ELECTRONIC_COMPONENT_PAL),
    "catalyst": (_CATALYST_GRID, _CATALYST_PAL),
    "chemical_powder": (_CHEMICAL_POWDER_GRID, _CHEMICAL_POWDER_PAL),
    "composite_fragment": (_COMPOSITE_FRAGMENT_GRID, _COMPOSITE_FRAGMENT_PAL),
    "filter_cartridge": (_FILTER_CARTRIDGE_GRID, _FILTER_CARTRIDGE_PAL),
    "ceramic_fragment": (_CERAMIC_FRAGMENT_GRID, _CERAMIC_FRAGMENT_PAL),
    "optical_lens": (_OPTICAL_LENS_GRID, _OPTICAL_LENS_PAL),
    # 生活・医療・容器・資料 (13)
    "salvaged_cloth": (_SALVAGED_CLOTH_GRID, _SALVAGED_CLOTH_PAL),
    "lubricant_can": (_LUBRICANT_CAN_GRID, _LUBRICANT_CAN_PAL),
    "work_jacket": (_WORK_JACKET_GRID, _WORK_JACKET_PAL),
    "work_boots": (_WORK_BOOTS_GRID, _WORK_BOOTS_PAL),
    "protective_gloves": (_PROTECTIVE_GLOVES_GRID, _PROTECTIVE_GLOVES_PAL),
    "medical_supplies": (_MEDICAL_SUPPLIES_GRID, _MEDICAL_SUPPLIES_PAL),
    "bandage": (_BANDAGE_GRID, _BANDAGE_PAL),
    "canned_food": (_CANNED_FOOD_GRID, _CANNED_FOOD_PAL),
    "preserved_rations": (_PRESERVED_RATIONS_GRID, _PRESERVED_RATIONS_PAL),
    "sealed_water_container": (_SEALED_WATER_CONTAINER_GRID, _SEALED_WATER_CONTAINER_PAL),
    "sealed_oil_container": (_SEALED_OIL_CONTAINER_GRID, _SEALED_OIL_CONTAINER_PAL),
    "sealed_reagent_container": (_SEALED_REAGENT_CONTAINER_GRID, _SEALED_REAGENT_CONTAINER_PAL),
    "archive_document": (_ARCHIVE_DOCUMENT_GRID, _ARCHIVE_DOCUMENT_PAL),
}

RELIC_ITEM_IDS = tuple(_ITEM_SPECS.keys())


def generate_relic_item(item_id):
    if item_id not in _ITEM_SPECS:
        raise KeyError(f"未定義の遺物アイテムID: {item_id}")
    grid, pal = _ITEM_SPECS[item_id]
    return render_grid(grid, pal)
