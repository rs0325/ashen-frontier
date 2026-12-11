"""Issue #130 fauna テクスチャおよび比較シートの決定的生成スクリプト。

docs/design/11-assets.md および tools/item_templates 規約に準拠し、
バニラ画像を一切コピーせず Pillow のみで以下を生成する:
  - assets/ashen_frontier/textures/item/contaminated_meat.png (16x16)
  - assets/ashen_frontier/textures/entity/infected_stray_dog.png (64x32)
  - assets/ashen_frontier/textures/entity/feral_boar.png (64x64)
  - 指定パスへの比較シートPNG（ID・日本語表示名併記）
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path
from typing import Dict, List, Sequence, Tuple

from PIL import Image, ImageDraw

REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO_ROOT / "tools"))

from item_templates.core import hex_rgba, make_palette, render_grid, validate_sprite  # noqa: E402
from item_templates.sheet import _load_font, draw_checkerboard  # noqa: E402

FAUNA_TEX_ROOT = REPO_ROOT / "modules" / "fauna" / "src" / "main" / "resources" / "assets" / "ashen_frontier" / "textures"

# 16x16 汚染肉（外周1px透明余白・左上光源・素材色輪郭・純黒なし・12色）
CONTAMINATED_MEAT_GRID: Sequence[str] = (
    "................",
    "......oooo......",
    "....ooHHHHoo....",
    "...oHHMMMMMMo...",
    "..oHMMMppMMMMo..",
    "..oMMMpPPpMMMo..",
    ".oHMMMpPPmMMmDo.",
    ".oMMbBBmmMMmDDo.",
    ".oMbBWWbmmDDDo..",
    "..oMbBBbDDDDoo..",
    "..ooMmmDDppDo...",
    "...oDDDDpPPDo...",
    "....ooDDDDoo....",
    "......oooo......",
    "................",
    "................",
)

CONTAMINATED_MEAT_PALETTE = make_palette(
    o="#362228",  # 最暗輪郭（深紫褐、純黒不使用）
    D="#522c34",  # 暗赤褐（影）
    m="#6e3a42",  # 中暗肉色
    M="#8c4b50",  # 主肉色（くすんだ暗赤）
    H="#ad6864",  # 左上ハイライト肉色
    p="#5a633b",  # 汚染斑・暗黄緑
    P="#7d874d",  # 汚染斑・濁黄緑
    b="#9b9182",  # 骨断面影
    B="#bfb4a0",  # 骨断面主色
    W="#dcd3c2",  # 骨断面ハイライト
)


def _fill_rect(img: Image.Image, x: int, y: int, w: int, h: int, color: Tuple[int, int, int, int]) -> None:
    px = img.load()
    iw, ih = img.size
    for yy in range(y, y + h):
        for xx in range(x, x + w):
            if 0 <= xx < iw and 0 <= yy < ih:
                px[xx, yy] = color


def _box_faces(u: int, v: int, w: int, h: int, d: int) -> Dict[str, Tuple[int, int, int, int]]:
    """Minecraft標準ボックスUV展開の各面矩形 (x, y, rw, rh)。"""
    return {
        "top": (u + d, v, w, d),
        "bottom": (u + d + w, v, w, d),
        "right": (u, v + d, d, h),
        "front": (u + d, v + d, w, h),
        "left": (u + d + w, v + d, d, h),
        "back": (u + d + w + d, v + d, w, h),
    }


def _paint_box(
    img: Image.Image,
    u: int,
    v: int,
    w: int,
    h: int,
    d: int,
    base: str,
    top: str,
    bottom: str,
    side: str,
    front: str,
    back: str,
) -> Dict[str, Tuple[int, int, int, int]]:
    faces = _box_faces(u, v, w, h, d)
    color_map = {
        "top": hex_rgba(top),
        "bottom": hex_rgba(bottom),
        "right": hex_rgba(side),
        "left": hex_rgba(side),
        "front": hex_rgba(front),
        "back": hex_rgba(back),
    }
    for name, rect in faces.items():
        _fill_rect(img, *rect, color_map.get(name, hex_rgba(base)))
    return faces


def build_contaminated_meat() -> Image.Image:
    img = render_grid(CONTAMINATED_MEAT_GRID, CONTAMINATED_MEAT_PALETTE)
    validate_sprite("contaminated_meat", img)
    return img


def build_infected_stray_dog_texture() -> Image.Image:
    """感染野犬（64x32 UV）。灰褐色の痩せた体躯・肋骨筋・局所変色斑・濁黄目。"""
    img = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
    px = img.load()

    # 頭部 (0,0) 6x6x5
    head = _paint_box(img, 0, 0, 6, 6, 5, "#6b6057", "#7c7065", "#4c433d", "#62574f", "#73665b", "#564c45")
    hx, hy, _, _ = head["front"]
    # 濁った黄色の目と目の下の隈
    px[hx + 1, hy + 2] = hex_rgba("#d8c25a")
    px[hx + 4, hy + 2] = hex_rgba("#d8c25a")
    px[hx + 1, hy + 3] = hex_rgba("#4a3634")
    px[hx + 4, hy + 3] = hex_rgba("#4a3634")
    # 額の汚染斑
    px[hx + 2, hy + 1] = hex_rgba("#5a3236")
    px[hx + 3, hy + 1] = hex_rgba("#6d3f42")

    # 鼻先 (0,11) 3x3x3
    snout = _paint_box(img, 0, 11, 3, 3, 3, "#544a43", "#5e534b", "#3d3530", "#4f4640", "#463d38", "#4d433d")
    sx, sy, _, _ = snout["front"]
    px[sx + 1, sy + 0] = hex_rgba("#2d2424")  # 鼻
    px[sx + 0, sy + 2] = hex_rgba("#7a3e42")  # 口元の汚れ
    px[sx + 2, sy + 2] = hex_rgba("#7a3e42")

    # 耳 (14,11) & (14,15) 2x2x1
    _paint_box(img, 14, 11, 2, 2, 1, "#4e453e", "#5a5048", "#3d3530", "#463e38", "#5c4a46", "#463e38")
    _paint_box(img, 14, 15, 2, 2, 1, "#4e453e", "#5a5048", "#3d3530", "#463e38", "#5c4a46", "#463e38")

    # 胴体 (26,0) 6x6x12
    body = _paint_box(img, 26, 0, 6, 6, 12, "#675c53", "#786c61", "#473f39", "#60554d", "#5c524a", "#544a43")
    # 側面の肋骨筋と感染かさぶた斑
    for side_key in ("left", "right"):
        bx, by, bw, bh = body[side_key]
        for rib in (3, 5, 7, 9):
            for ry in range(1, 5):
                px[bx + rib, by + ry] = hex_rgba("#524841")
        # 局所変色斑（暗赤紫・黄緑にじみ）
        px[bx + 4, by + 2] = hex_rgba("#6d383d")
        px[bx + 5, by + 2] = hex_rgba("#5a2d32")
        px[bx + 4, by + 3] = hex_rgba("#687042")
        px[bx + 8, by + 3] = hex_rgba("#6d383d")
    # 背中の背骨ライン
    tx, ty, tw, th = body["top"]
    for tz in range(1, th - 1):
        px[tx + 2, ty + tz] = hex_rgba("#574d45")
        px[tx + 3, ty + tz] = hex_rgba("#574d45")

    # 前脚 (0,19) 2x8x2・後脚 (10,19) 2x8x2
    for u_off in (0, 10):
        leg = _paint_box(img, u_off, 19, 2, 8, 2, "#594f47", "#665b52", "#3a322d", "#524841", "#5c524a", "#4e453e")
        for fkey in ("front", "back", "left", "right"):
            lx, ly, lw, lh = leg[fkey]
            for yy in range(lh - 2, lh):
                for xx in range(lw):
                    px[lx + xx, ly + yy] = hex_rgba("#3c3530")  # 泥のついた足先

    # 尾 (20,20) 2x2x6
    _paint_box(img, 20, 20, 2, 2, 6, "#574d45", "#665b52", "#403833", "#4f463f", "#4c433d", "#3c3530")
    return img


def build_feral_boar_texture() -> Image.Image:
    """凶暴化した野生化ブタ（64x64 UV）。暗茶褐色の剛毛・背中のタテガミ・黄牙・濁赤目。"""
    img = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    px = img.load()

    # 頭部 (0,0) 8x7x6
    head = _paint_box(img, 0, 0, 8, 7, 6, "#544137", "#634d41", "#3a2c25", "#4c3b32", "#5c473c", "#47372f")
    hx, hy, _, _ = head["front"]
    # 濁った赤目と濃い眉
    px[hx + 1, hy + 2] = hex_rgba("#c94c42")
    px[hx + 6, hy + 2] = hex_rgba("#c94c42")
    px[hx + 1, hy + 1] = hex_rgba("#352721")
    px[hx + 2, hy + 1] = hex_rgba("#352721")
    px[hx + 5, hy + 1] = hex_rgba("#352721")
    px[hx + 6, hy + 1] = hex_rgba("#352721")
    # 頭部の傷・変色斑
    px[hx + 3, hy + 2] = hex_rgba("#6e363b")
    px[hx + 4, hy + 2] = hex_rgba("#5c2e34")

    # 鼻 (0,14) 4x3x2
    snout = _paint_box(img, 0, 14, 4, 3, 2, "#735852", "#82645d", "#543e3a", "#69504a", "#7c5f58", "#5e4641")
    sx, sy, _, _ = snout["front"]
    px[sx + 1, sy + 1] = hex_rgba("#352424")
    px[sx + 2, sy + 1] = hex_rgba("#352424")

    # 牙 (14,14) 1x2x1
    _paint_box(img, 14, 14, 1, 2, 1, "#d9cfb4", "#e8dfc7", "#a89d82", "#cfc4a7", "#e2d8be", "#bdb296")

    # 耳 (20,14) 2x2x1
    _paint_box(img, 20, 14, 2, 2, 1, "#44342c", "#523f35", "#332620", "#3e2f28", "#5e4641", "#3c2e27")

    # 胴体 (0,22) 10x8x13
    body = _paint_box(img, 0, 22, 10, 8, 13, "#513f36", "#5f4a3f", "#362923", "#4a3931", "#4e3c34", "#44342c")
    for side_key in ("left", "right"):
        bx, by, bw, bh = body[side_key]
        # 剛毛の横縞と泥跳ね
        for row_y in (1, 3, 5):
            for col_x in range(1, bw - 1, 2):
                px[bx + col_x, by + row_y] = hex_rgba("#3d2f28")
        # 感染変色斑
        px[bx + 5, by + 2] = hex_rgba("#6c3439")
        px[bx + 6, by + 2] = hex_rgba("#5a292e")
        px[bx + 6, by + 3] = hex_rgba("#646d3f")
        px[bx + 9, by + 4] = hex_rgba("#6c3439")
        # 腹下泥汚れ
        for col_x in range(bw):
            px[bx + col_x, by + bh - 1] = hex_rgba("#38312b")

    # 背中の剛毛リッジ (30,0) 2x2x10
    _paint_box(img, 30, 0, 2, 2, 10, "#332620", "#3d2e27", "#291e19", "#2f231d", "#362822", "#2c211c")

    # 脚 (0,45) 3x6x3
    leg = _paint_box(img, 0, 45, 3, 6, 3, "#46362e", "#524036", "#2b221e", "#40312a", "#483830", "#3c2e27")
    for fkey in ("front", "back", "left", "right"):
        lx, ly, lw, lh = leg[fkey]
        for xx in range(lw):
            px[lx + xx, ly + lh - 1] = hex_rgba("#27211f")  # 蹄

    # 尾 (16,45) 2x2x4
    _paint_box(img, 16, 45, 2, 2, 4, "#42332c", "#4e3c34", "#30241f", "#3d2f28", "#3c2e27", "#2c211c")
    return img


def _crop_scaled(tex: Image.Image, rect: Tuple[int, int, int, int], scale: int) -> Image.Image:
    x, y, w, h = rect
    return tex.crop((x, y, x + w, y + h)).resize((w * scale, h * scale), Image.Resampling.NEAREST)


def render_dog_side_preview(tex: Image.Image, scale: int = 6) -> Image.Image:
    """感染野犬の側面モデル投影プレビュー。"""
    canvas = draw_checkerboard(180, cell=12)
    ox, oy = 32, 36
    # パーツ配置 (側面: 左が前)
    parts = [
        (_box_faces(0, 19, 2, 8, 2)["left"], 7, 10),     # 前脚
        (_box_faces(10, 19, 2, 8, 2)["left"], 15, 10),   # 後脚
        (_box_faces(26, 0, 6, 6, 12)["left"], 6, 5),     # 胴体
        (_box_faces(20, 20, 2, 2, 6)["left"], 17, 6),    # 尾
        (_box_faces(0, 0, 6, 6, 5)["left"], 2, 4),       # 頭
        (_box_faces(0, 11, 3, 3, 3)["left"], 0, 7),      # 鼻先
        (_box_faces(14, 11, 2, 2, 1)["left"], 4, 2),     # 耳
    ]
    for rect, px_x, px_y in parts:
        canvas.alpha_composite(_crop_scaled(tex, rect, scale), (ox + px_x * scale, oy + px_y * scale))
    return canvas


def render_dog_front_preview(tex: Image.Image, scale: int = 6) -> Image.Image:
    """感染野犬の正面モデル投影プレビュー。"""
    canvas = draw_checkerboard(120, cell=12)
    ox, oy = 24, 36
    parts = [
        (_box_faces(0, 19, 2, 8, 2)["front"], 2, 10),
        (_box_faces(0, 19, 2, 8, 2)["front"], 8, 10),
        (_box_faces(26, 0, 6, 6, 12)["front"], 3, 5),
        (_box_faces(0, 0, 6, 6, 5)["front"], 3, 4),
        (_box_faces(0, 11, 3, 3, 3)["front"], 4, 7),
        (_box_faces(14, 11, 2, 2, 1)["front"], 2, 2),
        (_box_faces(14, 15, 2, 2, 1)["front"], 8, 2),
    ]
    for rect, px_x, px_y in parts:
        canvas.alpha_composite(_crop_scaled(tex, rect, scale), (ox + px_x * scale, oy + px_y * scale))
    return canvas


def render_boar_side_preview(tex: Image.Image, scale: int = 6) -> Image.Image:
    """野生化ブタの側面モデル投影プレビュー。"""
    canvas = draw_checkerboard(180, cell=12)
    ox, oy = 26, 36
    parts = [
        (_box_faces(0, 45, 3, 6, 3)["left"], 8, 12),     # 前脚
        (_box_faces(0, 45, 3, 6, 3)["left"], 16, 12),    # 後脚
        (_box_faces(0, 22, 10, 8, 13)["left"], 7, 5),    # 胴体
        (_box_faces(30, 0, 2, 2, 10)["left"], 8, 3),     # 剛毛リッジ
        (_box_faces(16, 45, 2, 2, 4)["left"], 19, 7),    # 尾
        (_box_faces(0, 0, 8, 7, 6)["left"], 2, 5),       # 頭
        (_box_faces(0, 14, 4, 3, 2)["left"], 0, 8),      # 鼻
        (_box_faces(14, 14, 1, 2, 1)["left"], 1, 9),     # 牙
        (_box_faces(20, 14, 2, 2, 1)["left"], 5, 3),     # 耳
    ]
    for rect, px_x, px_y in parts:
        canvas.alpha_composite(_crop_scaled(tex, rect, scale), (ox + px_x * scale, oy + px_y * scale))
    return canvas


def render_boar_front_preview(tex: Image.Image, scale: int = 6) -> Image.Image:
    """野生化ブタの正面モデル投影プレビュー。"""
    canvas = draw_checkerboard(120, cell=12)
    ox, oy = 18, 36
    parts = [
        (_box_faces(0, 45, 3, 6, 3)["front"], 2, 12),
        (_box_faces(0, 45, 3, 6, 3)["front"], 9, 12),
        (_box_faces(0, 22, 10, 8, 13)["front"], 2, 5),
        (_box_faces(30, 0, 2, 2, 10)["front"], 6, 3),
        (_box_faces(0, 0, 8, 7, 6)["front"], 3, 5),
        (_box_faces(0, 14, 4, 3, 2)["front"], 5, 8),
        (_box_faces(14, 14, 1, 2, 1)["front"], 4, 9),
        (_box_faces(14, 14, 1, 2, 1)["front"], 9, 9),
        (_box_faces(20, 14, 2, 2, 1)["front"], 2, 3),
        (_box_faces(20, 14, 2, 2, 1)["front"], 10, 3),
    ]
    for rect, px_x, px_y in parts:
        canvas.alpha_composite(_crop_scaled(tex, rect, scale), (ox + px_x * scale, oy + px_y * scale))
    return canvas


def build_issue_130_sheet(
    meat: Image.Image,
    dog_tex: Image.Image,
    boar_tex: Image.Image,
    out_path: Path,
) -> None:
    """汚染肉アイコンと感染動物2原型のモデル・テクスチャ比較シートを出力する。"""
    w, h = 920, 660
    sheet = Image.new("RGBA", (w, h), (26, 28, 32, 255))
    draw = ImageDraw.Draw(sheet)
    title_font = _load_font(17)
    header_font = _load_font(14)
    sub_font = _load_font(11)

    draw.text((18, 12), "Issue #130 Fauna Assets: Model & Texture Sheet", fill=(238, 240, 244, 255), font=title_font)

    # Section 1: contaminated_meat (16x16 item)
    y_item = 46
    colors = sorted({c[:3] for c in meat.get_flattened_data() if c[3] > 0})
    px_count = sum(1 for c in meat.get_flattened_data() if c[3] > 0)
    draw.text((18, y_item), "ashen_frontier:contaminated_meat  /  汚染肉", fill=(245, 220, 140, 255), font=header_font)
    draw.text((18, y_item + 20), f"16x16 item icon | {len(colors)} colors / {px_count} px | 0.4 kg (materials tab, inedible)", fill=(175, 212, 182, 255), font=sub_font)
    chk = draw_checkerboard(96, cell=12)
    chk.alpha_composite(meat.resize((96, 96), Image.Resampling.NEAREST))
    sheet.alpha_composite(chk, (18, y_item + 40))
    slot = Image.new("RGBA", (24, 24), (139, 139, 139, 255))
    slot.alpha_composite(meat, (4, 4))
    sheet.alpha_composite(slot, (128, y_item + 76))
    draw.text((128, y_item + 104), "16px原寸", fill=(195, 200, 210, 255), font=sub_font)
    for i, rgb in enumerate(colors[:16]):
        sx = 200 + (i % 8) * 18
        sy = y_item + 56 + (i // 8) * 18
        draw.rectangle([sx, sy, sx + 14, sy + 14], fill=(*rgb, 255), outline=(18, 18, 20, 255))

    # Section 2: infected_stray_dog
    y_dog = 196
    draw.text((18, y_dog), "ashen_frontier:infected_stray_dog  /  感染野犬", fill=(245, 220, 140, 255), font=header_font)
    draw.text((18, y_dog + 20), "64x32 UV | HP 14 | Walk 2.8 / Chase 4.6 m/s | Region 1, 2, 5 (cap 4)", fill=(175, 212, 182, 255), font=sub_font)
    sheet.alpha_composite(render_dog_side_preview(dog_tex), (18, y_dog + 42))
    sheet.alpha_composite(render_dog_front_preview(dog_tex), (210, y_dog + 42))
    uv_dog_bg = draw_checkerboard(256, cell=8).crop((0, 0, 256, 128))
    uv_dog_bg.alpha_composite(dog_tex.resize((256, 128), Image.Resampling.NEAREST))
    sheet.alpha_composite(uv_dog_bg, (350, y_dog + 60))
    draw.text((350, y_dog + 42), "UV Texture (64x32 x4)", fill=(195, 200, 210, 255), font=sub_font)

    # Section 3: feral_boar
    y_boar = 428
    draw.text((18, y_boar), "ashen_frontier:feral_boar  /  凶暴化した野生化ブタ", fill=(245, 220, 140, 255), font=header_font)
    draw.text((18, y_boar + 20), "64x64 UV | HP 22 | Walk 2.2 / Chase 4.2 m/s | Region 2, 3 (cap 3)", fill=(175, 212, 182, 255), font=sub_font)
    sheet.alpha_composite(render_boar_side_preview(boar_tex), (18, y_boar + 42))
    sheet.alpha_composite(render_boar_front_preview(boar_tex), (210, y_boar + 42))
    uv_boar_bg = draw_checkerboard(160, cell=8)
    uv_boar_bg.alpha_composite(boar_tex.resize((160, 160), Image.Resampling.NEAREST))
    sheet.alpha_composite(uv_boar_bg, (350, y_boar + 60))
    draw.text((350, y_boar + 42), "UV Texture (64x64 x2.5)", fill=(195, 200, 210, 255), font=sub_font)

    out_path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(out_path)


def main() -> None:
    parser = argparse.ArgumentParser(description="Generate fauna textures and comparison sheet.")
    parser.add_argument("--sheet", type=Path, default=None, help="Optional comparison sheet output path.")
    args = parser.parse_args()

    meat = build_contaminated_meat()
    dog_tex = build_infected_stray_dog_texture()
    boar_tex = build_feral_boar_texture()

    item_dir = FAUNA_TEX_ROOT / "item"
    entity_dir = FAUNA_TEX_ROOT / "entity"
    item_dir.mkdir(parents=True, exist_ok=True)
    entity_dir.mkdir(parents=True, exist_ok=True)

    meat.save(item_dir / "contaminated_meat.png")
    dog_tex.save(entity_dir / "infected_stray_dog.png")
    boar_tex.save(entity_dir / "feral_boar.png")

    if args.sheet is not None:
        build_issue_130_sheet(meat, dog_tex, boar_tex, args.sheet)
        print(f"Wrote sheet: {args.sheet}")
    print("Generated fauna textures successfully.")


if __name__ == "__main__":
    main()
