"""カタログとGPT image原本から遺物素材・市松確認シートを再生成する。"""
import json
import math
import random
import sys
from pathlib import Path
from PIL import Image, ImageDraw
from items import generate_relic_item
from ruins import (
    VARIANT_COUNT,
    VARIANT_CUBE_IDS,
    concrete_base_tile,
    flatten_and_seamless,
    reinforced_concrete_fence_tile,
    ruin_tile,
)

_TOOLS_DIR = Path(__file__).resolve().parents[1]
if str(_TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(_TOOLS_DIR))

from item_templates import validate_sprite

UNIFIED_FLOOR_MATERIALS = frozenset(("concrete", "reinforced_concrete"))

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
ENTRIES = json.loads((ROOT / "core/src/main/resources/catalog/relics.json").read_text(encoding="utf-8"))["entries"]
OUT = ROOT / "core/src/main/resources/assets/ashen_frontier/textures"


def cell(atlas, index, columns, rows):
    x, y = index % columns, index // columns
    w, h = atlas.size
    return atlas.crop((x*w//columns, y*h//rows, (x+1)*w//columns, (y+1)*h//rows))


def validate_item_sprite(item_id, image, hashes):
    validate_sprite(item_id, image, hashes=hashes)


def casing(entry, panel, top):
    # 原本の筐体の色を引き継ぎ、側面・上面は規則的な継ぎ目・通気孔・ボルトで埋める。
    base = panel.convert("RGB").resize((1, 1), Image.Resampling.BOX).getpixel((0, 0))
    rng = random.Random(entry["id"] + str(top))
    image = Image.new("RGBA", (32, 32))
    for y in range(32):
        for x in range(32):
            delta = rng.choice((-9, -4, 0, 4, 9))
            image.putpixel((x, y), tuple(max(20, min(190, c+delta)) for c in base) + (255,))
    draw = ImageDraw.Draw(image)
    draw.rectangle((1, 1, 30, 30), outline=(35, 36, 34, 255))
    draw.line((3, 28, 28, 28), fill=(110, 103, 88, 255))
    for x in (3, 28):
        for y in (3, 28):
            draw.point((x, y), fill=(163, 155, 132, 255))
    if top:
        draw.rectangle((8, 7, 23, 24), outline=(35, 36, 34, 255))
        draw.line((10, 9, 21, 9), fill=(140, 130, 110, 255))
    else:
        for y in range(10, 24, 3):
            draw.line((8, y, 23, y), fill=(28, 30, 29, 255))
    return image


def checker(size):
    image = Image.new("RGBA", size)
    draw = ImageDraw.Draw(image)
    for y in range(0, size[1], 8):
        for x in range(0, size[0], 8):
            color = (99, 104, 111, 255) if (x//8+y//8) % 2 else (55, 59, 65, 255)
            draw.rectangle((x, y, x+7, y+7), fill=color)
    return image


def material_faces(atlas, entry):
    # 額縁・ボルト・露出鉄筋を除いた原稿領域から、上下と鉛直面を作る。
    name = entry["id"].removesuffix("_floor")
    index = entry["sprite"]
    regions = [(0, .10, .10, .90, .90), (0, .10, .10, .90, .90),
               (2, .15, .15, .85, .85), (3, .10, .10, .90, .90),
               (4, .22, .15, .44, .40), (5, .08, .08, .92, .92),
               (6, .12, .40, .30, .60), (7, .25, .40, .75, .65)]
    source, x0, y0, x1, y1 = regions[index]
    tile = cell(atlas, source, 8, 8)
    tile = tile.crop((round(x0*tile.width), round(y0*tile.height),
                      round(x1*tile.width), round(y1*tile.height)))
    tile = tile.convert("RGB").resize((16, 16), Image.Resampling.BOX).convert("RGBA")
    if name in UNIFIED_FLOOR_MATERIALS:
        unified = concrete_base_tile(tile, pcon=(name == "reinforced_concrete"))
        return unified, unified.copy()
    tile = flatten_and_seamless(tile, margin=3, lowfreq_strength=0.65)
    top, side = tile.copy(), tile.copy()
    for x, y in [(3, 4), (4, 4), (10, 11), (11, 10), (12, 10)]:
        r, g, b, a = top.getpixel((x, y))
        top.putpixel((x, y), (min(255, r+9), min(255, g+9), min(255, b+9), a))
    for x, y, length in [(4, 3, 5), (11, 8, 4)]:
        for offset in range(length):
            r, g, b, a = side.getpixel((x, y+offset))
            shade = 12-offset*2
            side.putpixel((x, y+offset), (max(0, r-shade), max(0, g-shade), max(0, b-shade), a))
    return top, side


ENTRY_IDS = frozenset(e["id"] for e in ENTRIES)


def shared_texture_id(entry):
    id = entry["id"]
    if id.endswith("_glass"):
        return f"{id}_pane"
    if id.endswith(("_medium_steel_beam", "_small_steel_beam")):
        return id.replace("_medium_steel_beam", "_steel_beam").replace("_small_steel_beam", "_steel_beam")
    if entry.get("shape") in {"stairs", "slab"}:
        base = id.removesuffix("_stairs").removesuffix("_slab")
        if f"{base}_mesh" in ENTRY_IDS:
            return f"{base}_mesh"
        return base
    return id


def main():
    structures = Image.open(HERE / "source-atlas.png").convert("RGBA")
    equipment = Image.open(HERE / "equipment-atlas.png").convert("RGBA")
    sheet = Image.new("RGB", (8*184, math.ceil((len(ENTRIES) + 1)/8)*116), "#282828")
    draw = ImageDraw.Draw(sheet)
    equipment_sheet = Image.new("RGB", (8*184, 4*190), "#282828")
    equipment_draw = ImageDraw.Draw(equipment_sheet)
    ruins = Image.open(HERE / "ruins-source-atlas.png").convert("RGBA")
    ruins_sheet = Image.new("RGB", (8*184, math.ceil(sum(e.get("shape") is not None for e in ENTRIES)/8)*140), "#282828")
    ruins_draw = ImageDraw.Draw(ruins_sheet)
    ruin_index = 0
    hashes = {}
    equipment_index = 0
    materials = {e["id"].removesuffix("_floor"): e for e in ENTRIES if e["id"].endswith("_floor")}
    faces = {name: material_faces(structures, e) for name, e in materials.items()}
    material_sheet = Image.new("RGB", (8*180, 200), "#282828")
    material_draw = ImageDraw.Draw(material_sheet)
    for i, (name, (top, side)) in enumerate(faces.items()):
        if name in UNIFIED_FLOOR_MATERIALS:
            for suffix in ("top", "side"):
                old = OUT / "block" / f"{name}_floor_{suffix}.png"
                if old.exists():
                    old.unlink()
        else:
            for suffix, image in (("top", top), ("side", side)):
                image.save(OUT / "block" / f"{name}_floor_{suffix}.png")
        material_sheet.paste(top.convert("RGB"), (i*180, 0))
        material_sheet.paste(top.resize((64,64), Image.Resampling.NEAREST).convert("RGB"), (i*180+20, 0))
        for y in range(4):
            for x in range(4):
                material_sheet.paste(top.convert("RGB"), (i*180+x*16, 80+y*16))
                material_sheet.paste(side.convert("RGB"), (i*180+82+x*16, 80+y*16))
        material_draw.text((i*180, 152), name[:24], fill="white")
        label = "16px / 4x / 4x4 unified" if name in UNIFIED_FLOOR_MATERIALS else "16px / 4x / 4x4 top-side"
        material_draw.text((i*180, 170), label, fill="white")
    material_sheet.save(HERE / "materials-preview.png")
    concrete_base = faces["concrete"][0]
    variant_count = 0
    for i, entry in enumerate(ENTRIES):
        id, kind = entry["id"], entry["kind"]
        variants = None
        tex_id = shared_texture_id(entry)
        if entry.get("shape") is not None:
            tile_entry = entry if tex_id == id else {**entry, "id": tex_id}
            image = ruin_tile(tile_entry, ruins, variant=0, concrete_base=concrete_base)
            if id in VARIANT_CUBE_IDS:
                variants = [image] + [ruin_tile(entry, ruins, variant=v, concrete_base=concrete_base) for v in range(1, VARIANT_COUNT)]
                for v in range(1, VARIANT_COUNT):
                    variants[v].save(OUT / "block" / f"{id}_v{v+1}.png")
                    variant_count += 1
        elif kind == "item":
            image = generate_relic_item(id)
            validate_item_sprite(id, image, hashes)
        elif kind == "equipment":
            image = cell(equipment, entry["sprite"], 8, 4).convert("RGB").resize((32, 32), Image.Resampling.BOX).convert("RGBA")
            side, top = casing(entry, image, False), casing(entry, image, True)
            side.save(OUT / "block" / f"{id}_side.png")
            top.save(OUT / "block" / f"{id}_top.png")
            px, py = equipment_index % 8 * 184, equipment_index // 8 * 190
            for face, offset in ((image, (0, 0)), (side, (68, 0)), (top, (0, 68))):
                equipment_sheet.paste(face.resize((64, 64), Image.Resampling.NEAREST), (px+offset[0], py+offset[1]))
            equipment_draw.text((px, py+136), id[:28], fill="white")
            equipment_draw.text((px, py+150), id[28:], fill="white")
            equipment_draw.text((px, py+164), "front / side / top", fill="#bbbbbb")
            equipment_index += 1
        else:
            if id == "reinforced_concrete_window":
                image = concrete_base.copy()
                frame = ImageDraw.Draw(image)
                frame.rectangle((3, 3, 12, 12), fill=(0, 0, 0, 0))
                frame.line((7, 3, 7, 12), fill=(105, 103, 97, 255), width=1)
            else:
                tile = cell(structures, entry["sprite"], 8, 8).resize((16, 16), Image.Resampling.BOX)
                image = Image.new("RGBA", (16, 16), (75, 72, 65, 255))
                image.alpha_composite(tile)
                if id.endswith("_window") or id.endswith("_door"):
                    frame = ImageDraw.Draw(image)
                    frame.rectangle((3, 3, 12, 10 if id.endswith("_door") else 12), fill=(0, 0, 0, 0))
                    frame.line((7, 3, 7, 12), fill=(85, 83, 77, 255), width=1)
        material = id.rsplit("_", 1)[0]
        suffix = id.rsplit("_", 1)[-1]
        if id == "reinforced_concrete_fence":
            image = reinforced_concrete_fence_tile(concrete_base)
        elif material in faces and (suffix in {"floor", "wall", "stairs", "slab"}
                                    or (material in UNIFIED_FLOOR_MATERIALS and suffix == "fence")):
            image = faces[material][0]
        if entry.get("shape") is not None:
            rx, ry = ruin_index % 8 * 184, ruin_index // 8 * 140
            ruins_sheet.paste(image.convert("RGB"), (rx, ry))
            enlarged = checker((64,64))
            enlarged.alpha_composite(image.resize((64,64),Image.Resampling.NEAREST))
            ruins_sheet.paste(enlarged.convert("RGB"), (rx+22,ry))
            for ty in range(2):
                for tx in range(2):
                    tile_img = variants[(ty * 2 + tx) % len(variants)] if variants else image
                    ruins_sheet.paste(tile_img.convert("RGB"),(rx+94+tx*16,ry+ty*16))
            ruins_draw.text((rx,ry+72),id[:29],fill="white")
            ruins_draw.text((rx,ry+87),id[29:],fill="white")
            ruins_draw.text((rx,ry+105),"16px / 4x / 2x2 variants" if variants else "16px / 4x / tiling",fill="#bbbbbb")
            ruin_index += 1
        if tex_id == id:
            target = OUT / ("item" if kind == "item" else "block") / f"{id}.png"
            target.parent.mkdir(parents=True, exist_ok=True)
            image.save(target)
        if id.endswith("_window") or id.endswith("_glass_pane"):
            icon = Image.new("RGBA", (16, 16))
            icon.alpha_composite(image.resize((12, 12), Image.Resampling.NEAREST), (2, 2))
            icon.save(OUT / "item" / f"{id}.png")
        px, py = i % 8 * 184, i // 8 * 116
        preview = checker((64, 64))
        preview.alpha_composite(image.resize((64, 64), Image.Resampling.NEAREST))
        sheet.paste(preview.convert("RGB"), (px+60, py))
        draw.text((px+2, py+68), id[:29], fill="white")
        draw.text((px+2, py+82), id[29:], fill="white")
    meter = generate_relic_item("contamination_meter")
    validate_item_sprite("contamination_meter", meter, hashes)
    meter_target = OUT / "item" / "contamination_meter.png"
    meter_target.parent.mkdir(parents=True, exist_ok=True)
    meter.save(meter_target)
    mi = len(ENTRIES)
    mpx, mpy = mi % 8 * 184, mi // 8 * 116
    mpreview = checker((64, 64))
    mpreview.alpha_composite(meter.resize((64, 64), Image.Resampling.NEAREST))
    sheet.paste(mpreview.convert("RGB"), (mpx+60, mpy))
    draw.text((mpx+2, mpy+68), "contamination_meter", fill="white")
    rows = ["# 劣化建材の登録・画像・回収対応表", "",
            "確定（ユーザー承認 2026-11-27 #156、2026-12-09 #202・#203改訂、2026-12-10 #212・#216・#218・#224・#232・#233改訂）。relics.jsonからgenerate.pyで再生成する。#156の64件から#202でコンクリート・RCの健全重複6件を代表材へ統合し、#170で鉄筋かご4件、#171で接続窓4件、#193で剥離・剥落の軽度/重度7件、#202で露出鉄筋かご2件、#216でフルブロック劣化ガラス4件と木材・アスファルトの階段/ハーフ10件、#218で剥離・剥落・腐朽段階の立体欠損階段/ハーフ20件、#224で6方向接続の中・小鉄骨8件を追加し、#232で中・小鉄骨をH形断面へ統一・鋼材4画像の継ぎ目色を修正、#233でコンクリート系全体の明度を引き上げ鉄筋コンクリート柵へPコンを追加する（計117件）。外観分類と既存品の再利用は[設計16](design/16-m2-ruins.md)を参照。", "",
            "| ID（ashen_frontier:） | 日本語名 | shape | 原稿セル | 回収先（同名前空間） | 工具 | 画像 |",
            "|---|---|---|---:|---|---|---|"]
    for entry in ENTRIES:
        if entry.get("shape") is None:
            continue
        id = entry["id"]
        tool = "axe" if entry["material"] == "wood" else "pickaxe"
        tex_id = shared_texture_id(entry)
        rows.append(f'| {id} | {entry["ja"]} | {entry["shape"]} | {entry["sprite"]} | {entry["recovery"]} | {tool} | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/{tex_id}.png) |')
    rows += ["", "全件が硬さ2.0、Blockと同名BlockItem。全構成物（`kind == \"structure\"`）に採掘工具条件（木系 `#ashen_frontier:wood_tools`、その他 `#ashen_frontier:rock_tools`）を統一付与し、階段・ハーフ、フルブロックガラス、および中・小鉄骨は母材・対応板ガラス・大鉄骨のテクスチャを共有して重複PNGを持たない（#202・#216・#218・#224）。対象外の建材は暫定素材会計1 kg・自身1個回収（二重ハーフは2個）。#224・#232の鉄骨3サイズ×劣化4段階（計12種）はいずれもH形断面・ツルハシで自身1個回収とし、体積・劣化段階別の `mass_kg`（大 `1.00 / 0.90 / 0.75 / 0.50 kg`、中 `0.50 / 0.45 / 0.38 / 0.25 kg`、小 `0.25 / 0.22 / 0.18 / 0.12 kg`）を持つ。中鉄骨（`8×8 px` 包絡・H形断面）・小鉄骨（`4×4 px` 包絡・H形断面）は6方向3D接続＋`waterlogged`（各128状態、64形状キャッシュ、`uvlock=true`）で、中・小鉄骨同士、大鉄骨のフランジ面・同軸端面、および支持面ブロックへ自動接続する。鋼材4段階テクスチャ（`sprite` 20〜23）は隣接セル境界の赤茶・青灰にじみを除外した `inset=0.14` 切り出し＋低周波勾配除去・対辺周期シームレス化（`ΔRGB ≤ 2.5`）を適用する。#193の剥離・剥落4系統×3段階（計12種）は残存体積に応じた `mass_kg`（充実材 0.9 / 0.75 / 0.5 kg、中空 0.75 / 0.5 / 0.35 kg）を持ち、適正工具（ツルハシ）での採掘時に母材がれき（軽度3・中度2・重度1、中空は軽度2・中度1〜2・重度1）と鉄筋コンクリートの `steel_scrap`（中度50%・重度1個確定）を直接回収する。#218の剥離・剥落階段/ハーフ18種は体積比連動（階段 `0.68 / 0.56 / 0.38 kg`・ハーフ `0.45 / 0.38 / 0.25 kg`、母材がれき階段 `2 / 1〜2 / 1個`・単一ハーフ `1〜2 / 1 / 1個`・二重ハーフ `3 / 2 / 1個`、RC追加 `steel_scrap` 階段 `0 / 37.5% / 75%`・単一ハーフ `0 / 25% / 50%`・二重ハーフ `0 / 50% / 1個確定`）、腐朽木材階段/ハーフ2種は斧で自身回収（`1.0 kg`）とする。#202の露出鉄筋かご4段階（`exposed` / `corroded` / `thinned` / `broken`）は段階質量（`0.45 / 0.40 / 0.30 / 0.15 kg`）を持ち、ツルハシ採掘時に `steel_scrap`（`3 / 2〜3 / 2 / 1個`）を直接回収する。損傷は静的、専用修理なし。"]
    rows += ["", "## 床壁の代表材（#169・#202）", "",
             "全面材は既存floor IDを代表とする。旧wallは登録・保存・設置を維持し、適正工具で代表材1個へ回収する。新規一覧から除外し、002の原稿・資産は再生成しない。未リリースかつ同梱NBTで未使用の `intact_{concrete,reinforced_concrete}{,_stairs,_slab}` 6 IDは#202で代表材（`{concrete,reinforced_concrete}_{floor,stairs,slab}`）へ統合削除し、`tools/structures` 取り込み時の自動正規化辞書で互換を維持する。", "",
             "| 代表ID | 旧ID | 日本語 / English | 回収数 |", "|---|---|---|---:|"]
    for name, entry in materials.items():
        rows.append(f'| {entry["id"]} | {name}_wall | {entry["ja"]} / {entry["en"]} | 1 |')
    rows += ["", "8組は硬さ2.0・pickaxe適性・暫定素材会計1 kg。階段/半段のIDは独立のまま、画像のみ共有する。二重半段の回収数は2個。旧wall用PNGも代表材と同じ原稿から再生成する。コンクリート・鉄筋コンクリートは#203で `_floor_top` / `_floor_side` 分離を廃止し、#233で全面共通の明るい打放しセメント灰（HSV `H=38°–50°, V=67.5–69.5%, S=4.0–6.0%`、`cube_all`）へ統一する（他6組は `_floor_top` / `_floor_side` を維持）。"]
    rows += ["", "## 境界連続化・複数variant・Pコン陰影・剥落残り面（#203・#212・#233）", "",
             "CTM等の外部Modや隣接参照BlockStateは追加せず、全タイル建材へ低周波照明勾配除去＋トーラス周期コサインブレンド（同種隣接平均 `ΔRGB ≤ 3.0`）および異段階間の外縁1〜2px母材色フェードを適用する。",
             "- 複数variant全面 `cube`（各4種・重み付き配列 `4:3:3:2`・追加24 PNG/モデル）：`cracked_{concrete,reinforced_concrete,brickwork}`、`weathered_{concrete,reinforced_concrete,brickwork,asphalt}`、`raveled_asphalt`。階段・ハーフは基準1枚を維持する。`cracked_reinforced_concrete` は全4 variantを `cracked_concrete` と同一画像に統一する。",
             "- `cracked_*` は偶数16px回転ズレと2×2中央正方形を防ぐため、対辺共通アンカー座標（コンクリート/RC: `T=(6,0), B=(6,15), L=(0,10), R=(15,10)`、レンガ: 共通目地上 `T=(2,0), B=(2,15), L=(0,6), R=(15,6)`）を全variantで共有しつつ、アンカー直後 `dist=1..2` で必ず屈曲させ、2+2対角分離・3+1非対称構成（軸平行連続最大4px、角近傍割れは `dist=1` 止め）とする。`brickwork` 系は共通4段ランニングボンド目地グリッドを維持し面内回転を禁止する。",
             "- RCは `#212` で鉄筋位置 `{3, 4, 11, 12}` の錆・湿潤着色を全段階から撤去し、全画素を低彩度セメント灰（`S ≤ 10.5%`）に収める。`#233` で健全母材を `V=67.5–69.5%` へ引き上げ、健全 `reinforced_concrete_floor` のPコン4点 `((3,3),(3,12),(12,3),(12,12))` を凹み核（`V=42.0–50.0%`、母材比 `ΔV ≥ 16.0%`）＋4近傍ベベル陰影（上・左影 `V=60.5–65.5%`、下・右縁 `V=67.0–72.0%`）へ連動調整する。剥離RC 3段階および無筋・中空欠損6種は低彩度コンクリート破断面（`V=57.5–66.5%`）を軽度→中度→重度で段階化し、がれき・旧互換RCも同系明度へ揃える。さらに `reinforced_concrete_fence`（鉄筋コンクリートの柵のみ、無筋 `concrete_fence` は母材明度統一のみ）は専用UVモデル（`post` / `side` / `inventory`）で横木（レール）のPコンを置かず、縦柱の4側面に上下レールと同じ高さ（`y=13..14` / `y=7..8`）で1つずつ、および縦柱の上面・下面（`4×4 px`）に中央Pコンを描画する（#259改訂）。",
             "- 剥落系4系統×3段階＝12種の6方向モデル（72モデル）では、剥がれていない外殻残り面（`plane ∈ {0, 16}` 非鉄筋面）へ `#surface`（対応する `cracked_*`）、凹み内部の破断面（`0 < plane < 16` 非鉄筋面）へ `#all`、露出鉄筋面へ `#rebar` を割り当てる（要素数・`quad_bound` 不変）。"]
    rows += ["", "## 鉄筋かごの新旧対応と4段階化（#170・#186・#190・#202）", "",
             "Issueの4仮IDをそのまま採用し、#202で露出鉄筋かごを4段階（`exposed` / `corroded` / `thinned` / `broken`）へ拡張する。mesh接尾辞は旧平面形状と区別でき、既存の材質・損傷接頭辞を維持するため。旧4IDの見た目モデル・空文脈形状・登録・水平facing・保存・自身回収は変更せず、新規一覧/003制作から除外する。選択枠線とエンティティ衝突は対象廃墟ブロック（旧4IDを含む計53種）でフルブロック（`Shapes.block()`）に統一する（#190・#202）。", "",
             "| 旧ID | 新ID | 英名 / 日名 | box上限 | `mass_kg` | ツルハシ回収 |", "|---|---|---|---:|---:|---|"]
    for old, new, budget, loot_desc in [
            ("exposed_rebar", "exposed_rebar_mesh", 12, "`steel_scrap` 3個"),
            ("corroded_exposed_rebar", "corroded_rebar_mesh", 12, "`steel_scrap` 2〜3個"),
            ("—", "thinned_rebar_mesh", 16, "`steel_scrap` 2個"),
            ("—", "broken_rebar_mesh", 14, "`steel_scrap` 1個"),
            ("spalled_reinforced_concrete", "spalled_reinforced_concrete_mesh", 28, "`concrete_rubble` 2個＋`steel_scrap` 50%"),
            ("severely_spalled_reinforced_concrete", "severely_spalled_reinforced_concrete_mesh", 28, "`concrete_rubble` 1個＋`steel_scrap` 1個")]:
        entry = next(e for e in ENTRIES if e["id"] == new)
        rows.append(f'| {old} | {new} | {entry["en"]} / {entry["ja"]} | {budget} | {entry["mass_kg"]} | {loot_desc} |')
    rows += ["", "露出鉄筋かご4段階は硬さ2.0、pickaxe適性、6方向facing、`cutout`・`noOcclusion()`。`exposed`・`corroded` は各軸2×2本の完全井桁（太さ2px、横断座標3〜5/11〜13px、12box、quad上限168）、`thinned` は奥側 `z=11..16` の2px断面を保ちつつ露出側 `z=0..11` を1×2px/1×1pxへ細径化（16box、quad上限180）、`broken` は露出側 `z=0..6` で複数鉄筋が破断・欠落し奥側格子と不揃いな破断端筋が残る非対称形状（14box以内、quad上限168）。体積は `V_1 = V_2 > V_3 > V_4` を満たす。剥離RCは軽度（母材16box・露出鉄筋0、`lightly_spalled_reinforced_concrete_mesh`）・中度・重度（母材16box＋鉄筋12box、28box）の3段階とし、#193の段階質量（0.9 / 0.75 / 0.5 kg）と母材がれき＋`steel_scrap`の直接回収を適用する。格子セルは制作側で4段階合計1棟原則64個以内とし、既存earth_002の原稿・NBT・索引・署名は変更しない。"]
    rows += ["", "## 接続窓の新旧対応（#171）", "",
             "仮IDをそのまま採用。glass_paneは既存のglass_windowと区別でき、材質・劣化の接頭辞を維持する。旧4IDの登録・facing・形状・保存・自身回収を保持し、isLegacyで新一覧からのみ除外する。", "",
             "| 旧ID | 新ID（仮IDから変更なし） | English / 日本語 |", "|---|---|---|"]
    for kind in ["clear", "clouded", "cracked", "broken"]:
        entry = next(e for e in ENTRIES if e["id"] == kind + "_glass_pane")
        rows.append(f'| {kind}_glass_window | {entry["id"]} | {entry["en"]} / {entry["ja"]} |')
    rows += ["", "各32状態（N/E/S/W＋waterlogged）、硬さ2.0、pickaxe、暫定1 kg、自身1個回収。新4種・旧glass_window4種・バニラ無色/着色paneを許可し、他は全面衝突と支持面がある材だけに接続する。鉄柵・鉄筋・低い壁へ一律接続しない。旧RC/鋼製windowは許可窓に含めない。",
             "multipartは中央桟1boxと北腕1box（破損は上下枠2box＋コーナーガラス残片2boxの4box）を共有し、腕を4方向に回す。四方向時の破損モデルは17boxで、各部分モデルは最大4box。接続16形状を水と共用してキャッシュし、選択枠線とエンティティ衝突は四方接続板ガラス4種および旧窓4種（`IronBarsBlock` 系列）ともバニラ板ガラスと同じ接続状態に応じた細い形状とする（#195）。NBT変換は全棟で解決してから既存48B断片/チャンク索引へ分割し、waterlogged=false。earth_002は再生成しない。"]
    (ROOT / "docs/ruin-materials.md").write_text("\n".join(rows)+"\n", encoding="utf-8", newline="\n")
    sheet.save(HERE / "preview.png")
    equipment_sheet.save(HERE / "equipment-preview.png")
    ruins_sheet.save(HERE / "ruins-preview.png")
    print(f"素材{len(ENTRIES)}件、個別アイテム{len(hashes)}件、設備3面{equipment_index}件、追加variant{variant_count}件を生成")


if __name__ == "__main__":
    main()
