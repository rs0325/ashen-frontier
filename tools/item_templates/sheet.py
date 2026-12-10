"""拡大・原寸プレビューおよびBefore/After比較シート生成ヘルパー（日本語表示名対応）。"""
from __future__ import annotations

from pathlib import Path
from typing import Mapping, Optional, Sequence, Tuple

from PIL import Image, ImageDraw, ImageFont

_FONT_CANDIDATES = (
    r"C:\Windows\Fonts\meiryo.ttc",
    r"C:\Windows\Fonts\YuGothM.ttc",
    r"C:\Windows\Fonts\msgothic.ttc",
    "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
    "/usr/share/fonts/truetype/noto/NotoSansCJK-Regular.ttc",
    "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
)


def _load_font(size: int) -> ImageFont.ImageFont | ImageFont.FreeTypeFont:
    for path in _FONT_CANDIDATES:
        if Path(path).exists():
            try:
                return ImageFont.truetype(path, size=size)
            except OSError:
                continue
    return ImageFont.load_default()


def draw_checkerboard(size: int, cell: int = 8) -> Image.Image:
    bg = Image.new("RGBA", (size, size))
    px = bg.load()
    c1 = (54, 57, 63, 255)
    c2 = (68, 72, 80, 255)
    for y in range(size):
        for x in range(size):
            px[x, y] = c1 if ((x // cell) + (y // cell)) % 2 == 0 else c2
    return bg


def build_preview_sheet(
    items: Mapping[str, Image.Image],
    stats: Mapping[str, Tuple[int, int, str]],
    out_path: Path,
    *,
    title: str = "16x16 Item Textures",
    cols: int = 4,
    ja_names: Optional[Mapping[str, str]] = None,
) -> None:
    rows = (len(items) + cols - 1) // cols
    cell_w, cell_h = 228, 156
    pad = 16
    header_h = 38
    w = cols * cell_w + pad * 2
    h = rows * cell_h + pad * 2 + header_h
    sheet = Image.new("RGBA", (w, h), (30, 32, 36, 255))
    draw = ImageDraw.Draw(sheet)
    title_font = _load_font(15)
    label_font = _load_font(12)
    sub_font = _load_font(11)

    draw.text((pad, 10), title, fill=(235, 238, 242, 255), font=title_font)

    zoom_px = 80
    for idx, (name, img) in enumerate(items.items()):
        r_idx, c_idx = divmod(idx, cols)
        x0 = pad + c_idx * cell_w
        y0 = header_h + pad + r_idx * cell_h
        n_colors, n_px, _ = stats[name]
        ja = ja_names.get(name, "") if ja_names else ""
        header_line = f"{name} ({ja})" if ja else name
        draw.text((x0, y0), header_line, fill=(245, 220, 140, 255), font=label_font)
        draw.text((x0, y0 + 16), f"{n_colors} colors / {n_px} px", fill=(170, 210, 175, 255), font=sub_font)

        chk = draw_checkerboard(zoom_px, cell=10)
        chk.alpha_composite(img.resize((zoom_px, zoom_px), Image.Resampling.NEAREST))
        sheet.alpha_composite(chk, (x0, y0 + 34))

        slot = Image.new("RGBA", (24, 24), (139, 139, 139, 255))
        slot.alpha_composite(img, (4, 4))
        sheet.alpha_composite(slot, (x0 + zoom_px + 12, y0 + 58))

        pal_cols = sorted({c[:3] for c in img.get_flattened_data() if c[3] > 0})
        for p_i, rgb in enumerate(pal_cols[:16]):
            sx = x0 + (p_i % 8) * 11
            sy = y0 + 34 + zoom_px + 6 + (p_i // 8) * 11
            draw.rectangle([sx, sy, sx + 9, sy + 9], fill=(*rgb, 255), outline=(20, 20, 22, 255))

    out_path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(out_path)


def build_comparison_sheet(
    entries: Sequence[Tuple[str, str, Image.Image, Image.Image]],
    out_path: Path,
    *,
    title: str = "Before (Left) vs After (Right)",
    cols: int = 4,
) -> None:
    """(id, 日本語表示名, before_img, after_img) の列から比較シートPNGを出力する。"""
    rows = (len(entries) + cols - 1) // cols
    cell_w, cell_h = 276, 152
    pad = 16
    header_h = 40
    w = cols * cell_w + pad * 2
    h = rows * cell_h + pad * 2 + header_h
    sheet = Image.new("RGBA", (w, h), (26, 28, 32, 255))
    draw = ImageDraw.Draw(sheet)
    title_font = _load_font(16)
    id_font = _load_font(12)
    ja_font = _load_font(12)
    sub_font = _load_font(10)

    draw.text((pad, 10), title, fill=(235, 238, 242, 255), font=title_font)

    zoom_px = 80
    for idx, (item_id, ja_name, before_img, after_img) in enumerate(entries):
        r_idx, c_idx = divmod(idx, cols)
        x0 = pad + c_idx * cell_w
        y0 = header_h + pad + r_idx * cell_h

        b_rgba = before_img.convert("RGBA")
        a_rgba = after_img.convert("RGBA")
        b_colors = len({c[:3] for c in b_rgba.get_flattened_data() if c[3] > 0})
        a_colors = len({c[:3] for c in a_rgba.get_flattened_data() if c[3] > 0})

        draw.text((x0, y0), item_id, fill=(245, 220, 140, 255), font=id_font)
        draw.text((x0, y0 + 16), f"{ja_name}  ({b_colors}c -> {a_colors}c)", fill=(185, 220, 195, 255), font=ja_font)

        chk_b = draw_checkerboard(zoom_px, cell=10)
        chk_b.alpha_composite(b_rgba.resize((zoom_px, zoom_px), Image.Resampling.NEAREST))
        sheet.alpha_composite(chk_b, (x0, y0 + 36))

        chk_a = draw_checkerboard(zoom_px, cell=10)
        chk_a.alpha_composite(a_rgba.resize((zoom_px, zoom_px), Image.Resampling.NEAREST))
        sheet.alpha_composite(chk_a, (x0 + zoom_px + 10, y0 + 36))

        # Native 16x16 before (top) / after (bottom)
        slot_b = Image.new("RGBA", (24, 24), (139, 139, 139, 255))
        slot_b.alpha_composite(b_rgba, (4, 4))
        sheet.alpha_composite(slot_b, (x0 + zoom_px * 2 + 22, y0 + 44))
        draw.text((x0 + zoom_px * 2 + 50, y0 + 50), "前", fill=(180, 185, 195, 255), font=sub_font)

        slot_a = Image.new("RGBA", (24, 24), (139, 139, 139, 255))
        slot_a.alpha_composite(a_rgba, (4, 4))
        sheet.alpha_composite(slot_a, (x0 + zoom_px * 2 + 22, y0 + 78))
        draw.text((x0 + zoom_px * 2 + 50, y0 + 84), "後", fill=(180, 225, 195, 255), font=sub_font)

    out_path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(out_path)
