"""Issue #129 climate 自製観測器2種（wind_vane・rain_gauge）テクスチャ・比較シート生成スクリプト。

docs/design/11-assets.md および tools/item_templates 規約に準拠し、
バニラ画像を一切コピーせず Pillow のみで以下を決定的に生成する:
  - assets/ashen_frontier/textures/item/wind_vane.png (16x16)
  - assets/ashen_frontier/textures/item/rain_gauge.png (16x16)
  - assets/ashen_frontier/textures/block/wind_vane_wood.png (16x16)
  - assets/ashen_frontier/textures/block/wind_vane_cord.png (16x16)
  - assets/ashen_frontier/textures/block/rain_gauge_pot.png (16x16)
  - 指定パスへの比較シートPNG（ID・日本語表示名併記）
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path
from typing import Sequence

from PIL import Image

REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO_ROOT / "tools"))

from item_templates.core import hex_rgba, make_palette, render_grid, validate_sprite  # noqa: E402
from item_templates.sheet import build_preview_sheet  # noqa: E402

CLIMATE_TEX_ROOT = (
    REPO_ROOT
    / "modules"
    / "climate"
    / "src"
    / "main"
    / "resources"
    / "assets"
    / "ashen_frontier"
    / "textures"
)

# 16x16 風向計（外周1px透明余白・左上光源・素材色輪郭・純黒なし・木柱＋矢羽根＋繊維紐結束）
WIND_VANE_GRID: Sequence[str] = (
    "................",
    "...........oo...",
    "...o......oHHo..",
    "..oHo....oHMMo..",
    ".oHMWooooHMMDo..",
    "..oHMMHHHMDDDo..",
    "...oDDcCCoDDo...",
    "......oCCo......",
    "......oHMoo.....",
    "......oHMDo.....",
    "......oHMDo.....",
    "......oHMDo.....",
    "....ooHMMDoo....",
    "...oHMMMMDDo....",
    "...ooooooooo....",
    "................",
)

WIND_VANE_PALETTE = make_palette(
    o="#36271d",  # 暗木輪郭（純黒不使用）
    D="#5c422f",  # 暗木影
    M="#7d5c42",  # 主木色
    H="#a17b58",  # 明木ハイライト
    W="#bfa07c",  # 矢先ハイライト
    c="#7c6848",  # 繊維紐暗
    C="#b0996e",  # 繊維紐明
)

# 16x16 簡易雨量計（外周1px透明余白・左上光源・素材色輪郭・低温土器鍋＋漏斗管＋繊維紐結束）
RAIN_GAUGE_GRID: Sequence[str] = (
    "................",
    "....oooooooo....",
    "...oHMMMMMMDo...",
    "...oDkkkkkkDo...",
    "....ooHMMDoo....",
    ".....oHMMDo.....",
    ".....oHMMDo.....",
    "....ooHMMDoo....",
    "...oHMMMMMMDo...",
    "...oCCcCCcCCo...",
    "...oHMMMMMMDo...",
    "...oHMMMMMMDo...",
    "...oDMMMMMDDo...",
    "....oDDDDDDo....",
    ".....oooooo.....",
    "................",
)

RAIN_GAUGE_PALETTE = make_palette(
    o="#3b221a",  # 焼成土器最暗輪郭（純黒不使用）
    k="#2d1a14",  # 漏斗開口内部の暗部
    D="#6b3d2b",  # 土器暗影・底部煤け
    M="#96583e",  # 焼成低温土器主色
    H="#bd7858",  # 左上ハイライト
    c="#7c6848",  # 繊維紐暗
    C="#b0996e",  # 繊維紐明
)


def build_block_wood() -> Image.Image:
    """ブロック用16x16マット木目テクスチャ。"""
    img = Image.new("RGBA", (16, 16), hex_rgba("#7d5c42"))
    px = img.load()
    tones = [hex_rgba("#6a4d37"), hex_rgba("#7d5c42"), hex_rgba("#8c694b"), hex_rgba("#5c422f")]
    for y in range(16):
        for x in range(16):
            idx = (x * 3 + (y // 3)) % len(tones)
            if x in (0, 15):
                px[x, y] = hex_rgba("#523a29")
            else:
                px[x, y] = tones[idx]
    return img


def build_block_cord() -> Image.Image:
    """ブロック用16x16植物繊維紐テクスチャ。"""
    img = Image.new("RGBA", (16, 16), hex_rgba("#9c855c"))
    px = img.load()
    for y in range(16):
        for x in range(16):
            stripe = (x + y) % 4
            if stripe == 0:
                px[x, y] = hex_rgba("#b8a174")
            elif stripe == 2:
                px[x, y] = hex_rgba("#7c6848")
            else:
                px[x, y] = hex_rgba("#9c855c")
    return img


def build_block_pot() -> Image.Image:
    """ブロック用16x16焼成低温土器テクスチャ。"""
    img = Image.new("RGBA", (16, 16), hex_rgba("#96583e"))
    px = img.load()
    for y in range(16):
        for x in range(16):
            if y >= 13:
                px[x, y] = hex_rgba("#6b3d2b")
            elif y <= 1:
                px[x, y] = hex_rgba("#b36e4f")
            elif (x + y * 2) % 7 == 0:
                px[x, y] = hex_rgba("#854d35")
            elif (x * 3 + y) % 11 == 0:
                px[x, y] = hex_rgba("#ab684a")
            else:
                px[x, y] = hex_rgba("#96583e")
    return img


def main() -> None:
    parser = argparse.ArgumentParser(description="Issue #129 climate textures generator")
    parser.add_argument("--sheet", type=Path, default=None, help="比較・プレビューシートPNG出力先")
    args = parser.parse_args()

    item_dir = CLIMATE_TEX_ROOT / "item"
    block_dir = CLIMATE_TEX_ROOT / "block"
    item_dir.mkdir(parents=True, exist_ok=True)
    block_dir.mkdir(parents=True, exist_ok=True)

    wind_vane_img = render_grid(WIND_VANE_GRID, WIND_VANE_PALETTE)
    rain_gauge_img = render_grid(RAIN_GAUGE_GRID, RAIN_GAUGE_PALETTE)

    stats = {
        "wind_vane": validate_sprite("wind_vane", wind_vane_img),
        "rain_gauge": validate_sprite("rain_gauge", rain_gauge_img),
    }

    wind_vane_img.save(item_dir / "wind_vane.png")
    rain_gauge_img.save(item_dir / "rain_gauge.png")
    build_block_wood().save(block_dir / "wind_vane_wood.png")
    build_block_cord().save(block_dir / "wind_vane_cord.png")
    build_block_pot().save(block_dir / "rain_gauge_pot.png")

    if args.sheet is not None:
        build_preview_sheet(
            {"wind_vane": wind_vane_img, "rain_gauge": rain_gauge_img},
            stats,
            args.sheet,
            title="Issue #129 Climate Instruments (16x16)",
            cols=2,
            ja_names={
                "wind_vane": "風向計",
                "rain_gauge": "簡易雨量計",
            },
        )
        print(f"sheet: {args.sheet}")

    for name, (n_colors, n_px, bbox) in stats.items():
        print(f"generated {name}: {n_colors} colors, {n_px} px, bbox={bbox}")


if __name__ == "__main__":
    main()
