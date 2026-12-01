"""製品索引と確定ラスターから、一般棟の最終一覧・配置図を出力する。"""
import hashlib
import json
import math
import argparse
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[3]
RES = ROOT / "modules/world/src/main/resources/data/ashen_frontier"
OUT = ROOT / "docs/design"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--views", type=Path, help="GameTestが実templateから書いたruin-views.json")
    args = parser.parse_args()
    report = json.loads((RES / "structures/earth_002/ruins-report.json").read_text(encoding="utf-8"))
    windows = json.loads((OUT / "ruins-distribution.json").read_text(encoding="utf-8"))["zones"]
    protection = json.loads((RES / "structures/earth_002/protection.json").read_text(encoding="utf-8"))
    rows = report["buildings"]
    colors = [(45, 60, 72), (139, 146, 113), (144, 163, 109), (145, 132, 123),
              (183, 159, 113), (144, 152, 156), (124, 155, 155), (183, 193, 197)]
    source = Image.open(RES / "fixed_map/earth_002/region.png").convert("RGB")
    image = Image.new("RGB", (1100, 1180), "#f2f0e8")
    draw = ImageDraw.Draw(image)
    x0, z0, x1, z1 = -12200, -14400, -3800, -4800
    scale = 0.105

    def point(x, z):
        return 65 + (x - x0) * scale, 60 + (z - z0) * scale

    for py in range(int((z1 - z0) * scale)):
        for px in range(int((x1 - x0) * scale)):
            rx = int((x0 + px / scale + 16384) / 16)
            rz = int((z0 + py / scale + 16384) / 16)
            region = source.getpixel((rx, rz))[0]
            image.putpixel((65 + px, 60 + py), colors[region] if region < 8 else colors[0])
    index = json.loads((RES / "fixed_map/earth_002/index.json").read_text(encoding="utf-8"))
    for route in index["walkways"]:
        points = [point(p[0], p[1]) for p in route["points_x_z_y"] if x0 <= p[0] <= x1 and z0 <= p[1] <= z1]
        if len(points) > 1:
            draw.line(points, fill="#eeeeee", width=1)
    for obj in protection["objects"]:
        if "reservation_xz" in obj:
            b = obj["reservation_xz"]
            draw.rectangle([point(b[0], b[1]), point(b[2], b[3])], outline="#b02b2b", width=2)
        if "outline_xz" in obj:
            draw.polygon([point(*p) for p in obj["outline_xz"]], outline="#b02b2b", width=2)
    for row in rows:
        b = row["bounds"]
        x, y = point((b[0] + b[3]) / 2, (b[2] + b[5]) / 2)
        draw.rectangle((x - 2, y - 2, x + 2, y + 2), fill="#171d24")
    for w in windows:
        b = w["bounds"]
        draw.rectangle([point(b[0], b[1]), point(b[2], b[3])], outline="#f7dc81", width=2)
        draw.text(point(b[0], b[1] - 100), w["id"], fill="#181818")
    draw.text((65, 20), "R2 / earth_002 / 81 fixed buildings / 14 candidate windows", fill="#181818")
    draw.text((65, 1090), "Black: buildings (symbols enlarged). Yellow: candidate windows, not construction pads.", fill="#181818")
    draw.text((65, 1110), "Red: reserved facilities/conservation. White: final D5 walking network. North = -Z.", fill="#181818")
    draw.text((65, 1130), "Background: final region.png (16 B raster). Exact coordinates: ruins-final.md / product report.", fill="#181818")
    image.save(OUT / "images/ruins-final.png")
    text = ["# 一般半壊建物の最終配置（#157）", "", "状態：確定（配置設計の承認2026-11-27、#60/#111上限Aの承認2026-12-01）。", "",
            "標準81棟、半分44棟、0設定0棟。主要施設7件は全設定で保持する。候補窓の承認上限176棟は変更しない。M1の不足5棟は起伏と保護条件による。", "",
            "![実データ配置図](images/ruins-final.png)", "", "この図は最終地域ラスター・D5実歩行列と製品配置報告から作る。黒記号は識別のため拡大しており実寸ではない。GPT概略図とは区別する。正確な寸法と高さは以下の両端包含XYZで確認する。", "",
            "![集合住宅・倉庫・北寒冷小棟の標準NBT実セル透視](images/ruins-final-cells.png)", "", "透視図はGameTestが標準NBTから読んだ実セルを示す。部分形状はセルの外接包絡で描いている。実ゲームのテクスチャ・cutout・衝突・FPSの確認ではない。", "",
            "## 14窓の採否", "", "|窓|承認上限|目標|採用|候補の除外件数（先に検出した理由）|", "|---|---:|---:|---:|---|"]
    for w in report["windows"]:
        text.append(f'|{w["id"]}|{w["approved_max"]}|{w["target"]}|{w["placed"]}|{w["excluded"]}|')
    text += ["", "relief=地表差2B超、spacing=間隔/都市群、window=窓外、region=地域違い、facility_or_reserved=確定保護、d4_d5=既存施工/徒歩列、glacier_or_snow_valley=G01/雪谷。除外件数は候補試行数で、独立した敷地数ではない。", "",
             "## 最終棟一覧", "", "外壁間隔は平面外接箱の隙間のユークリッド距離。都市群以外は同じ窓内で最も近い棟、都市群は同じ群の最小値を示す。孤立した1棟の窓は—。", "",
             "|ID末尾|地域|種類・損傷|回転|最小XYZ → 最大XYZ|幅×奥行×高さB|最近外壁間隔B|都市群|", "|---|---:|---|---|---|---|---:|---:|"]
    for a in rows:
        b = a["bounds"]
        distances = []
        for c in rows:
            if a is c or a["window"] != c["window"] or a["cluster"] != c["cluster"]:
                continue
            d = c["bounds"]
            distances.append(math.hypot(max(0, b[0]-d[3]-1, d[0]-b[3]-1), max(0, b[2]-d[5]-1, d[2]-b[5]-1)))
        distance = f"{min(distances):.2f}" if distances else "—"
        text.append(f'|{a["id"].split(":ruins/")[1]}|{a["region"]}|{a["type"]} / {a["damage"]}|{a["rotation"]}|{b[:3]} → {b[3:]}|{b[3]-b[0]+1}×{b[5]-b[2]+1}×{b[4]-b[1]+1}|{distance}|{a["cluster"]}|')
    text += ["", "## 版・保護・権利", "", f'地形manifest SHA-256: {report["terrain_manifest_sha256"]}。地形資産は変更しない。', ""]
    for name in ("index.json", "protection.json", "ruins-report.json"):
        sha = hashlib.sha256((RES / "structures/earth_002" / name).read_bytes()).hexdigest()
        text.append(f"- structures/earth_002/{name}: {sha}")
    text += ["", "保護正本のobjects（AIRを含む実列・予約・P1/P2・A1・露出・全高度予備地）を保持し、統合索引とtemplate参照hashだけを更新した。D4/D5実施工列・徒歩列は水平12Bを全高度で候補除外する保守的な検索制約。実保護体積を縮小しない。", "",
             "素材はLostCitiesのMIT許諾を確認した固定版。作者・出典・入力hash・改変手順はtools/structures/ruins/rights.jsonと同READMEに記録し、原文と権利記録を配布jarにも含める。", "",
             "必要な検証結果・実測値は公開時のPRへ記録する。描画未確認を実測済みとは扱わない。"]
    (OUT / "ruins-final.md").write_text("\n".join(text) + "\n", encoding="utf-8", newline="\n")
    if args.views:
        views = json.loads(args.views.read_text(encoding="utf-8"))
        image = Image.new("RGB", (1200, 600), "#f2f0e8")
        draw = ImageDraw.Draw(image)
        draw.text((25, 15), "Actual standard NBT cells / isometric projection / not a game screenshot", fill="#181818")
        for i, view in enumerate(views):
            cells = {(x, y, z): state for x, y, z, state in view["cells"]}

            def project(x, y, z):
                return 190 + i * 400 + (x-z)*8, 370 + (x+z)*4-y*12

            for (x, y, z), state in sorted(cells.items(), key=lambda v: (sum(v[0]), v[0][1])):
                color = (135, 128, 112)
                if "brick" in state:
                    color = (146, 99, 81)
                elif "glass" in state:
                    color = (124, 168, 170)
                elif "steel" in state or "sheet" in state:
                    color = (116, 100, 88)
                elif "timber" in state:
                    color = (143, 124, 91)
                faces = [((1, 0, 0), [(x+1,y,z),(x+1,y,z+1),(x+1,y+1,z+1),(x+1,y+1,z)], .72),
                         ((0, 0, 1), [(x,y,z+1),(x+1,y,z+1),(x+1,y+1,z+1),(x,y+1,z+1)], .86),
                         ((0, 1, 0), [(x,y+1,z),(x+1,y+1,z),(x+1,y+1,z+1),(x,y+1,z+1)], 1)]
                for (dx, dy, dz), corners, shade in faces:
                    if (x+dx, y+dy, z+dz) not in cells:
                        draw.polygon([project(*p) for p in corners], fill=tuple(int(v*shade) for v in color), outline="#4d4b44")
            draw.text((i*400+25, 545), view["id"].split(":ruins/")[1]+" / "+view["type"], fill="#181818")
        draw.text((25, 580), "Partial shapes shown by occupied cell bounds. Textures/cutout faces require in-game review.", fill="#181818")
        image.save(OUT / "images/ruins-final-cells.png")


if __name__ == "__main__":
    main()
