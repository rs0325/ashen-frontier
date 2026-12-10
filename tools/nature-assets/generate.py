"""自然物カタログから16px素材と確認シートを再生成する。"""
import argparse
import hashlib
import json
import math
import random
import sys
from pathlib import Path

from PIL import Image, ImageDraw

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
TOOLS_DIR = ROOT / "tools"
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))

from item_templates import validate_sprite
import items
CATALOG = json.loads((ROOT / "core/src/main/resources/catalog/nature.json").read_text(encoding="utf-8"))
ENTRIES = {entry["id"]: entry for entry in CATALOG["entries"]}
OUT = ROOT / "core/src/main/resources/assets/ashen_frontier/textures"
ATLAS = Image.open(HERE / "source-atlas.png").convert("RGBA")


def sprite(index):
    x, y = index % 8, index // 8
    width, height = ATLAS.size
    tile = ATLAS.crop((x * width // 8, y * height // 8, (x+1) * width // 8, (y+1) * height // 8))
    tile = tile.resize((16, 16), Image.Resampling.BOX)
    tile.putalpha(tile.getchannel("A").point(lambda a: 255 if a >= 160 else 0))
    return tile


def noise(id, color, layered=False, size=16):
    rng = random.Random(int.from_bytes(hashlib.sha256(id.encode()).digest()[:8], "big"))
    base = tuple(bytes.fromhex(color))
    image = Image.new("RGBA", (size, size))
    for y in range(size):
        band = (y % 5 - 2) * 5 if layered else 0
        for x in range(size):
            delta = rng.choice([-15, -8, -3, 0, 3, 8, 15]) + band
            image.putpixel((x, y), tuple(max(0, min(255, c + delta)) for c in base) + (255,))
    return image


def ore(entry):
    host = entry["host"]
    if host in ENTRIES:
        base = noise(host, ENTRIES[host]["color"], host in ("shale", "slate", "gneiss", "quartzite"))
    else:
        # バニラ画像は複製せず、同系色の地を独自に描く。
        base = noise(host, {"granite": "a78070", "andesite": "898780", "sandstone": "c6b383"}[host])
    grains = sprite(44)
    rgb = bytes.fromhex(entry["color"])
    for y in range(16):
        for x in range(16):
            r, g, b, alpha = grains.getpixel((x, y))
            if alpha:
                light = (r + g + b) / (3 * 160)
                grains.putpixel((x, y), tuple(min(255, round(c * light)) for c in rgb) + (alpha,))
    return Image.alpha_composite(base, grains)


def fluid(entry, flowing):
    size = 32 if flowing else 16
    image = noise(entry["id"] + str(flowing), entry["color"], size=size)
    for y in range(size):
        for x in range(size):
            r, g, b, _ = image.getpixel((x, y))
            wave = round(6 * math.sin(2 * math.pi * (y / size + x / size)))
            image.putpixel((x, y), tuple(max(0, min(255, c+wave)) for c in (r, g, b))
                           + (235 if entry["kind"] == "water" else 255,))
    return image



def natural_wood(entry):
    source = sprite(entry["sprite"])
    base = noise(entry["id"], "82796c" if entry["id"] == "eroded_wood" else "635547")
    for y in range(16):
        for x in range(16):
            r, g, b, _ = base.getpixel((x, y))
            sr, sg, sb, alpha = source.getpixel((x, y))
            grain = ((sr + sg + sb) // 3 - 128) // 12 if alpha else 0
            groove = -18 if (x + round(math.sin(y / 5))) % 5 == 0 else 0
            if entry["id"] == "decomposed_wood":
                groove = -24 if (x * 3 + y * 5) % 13 < 2 else 0
            base.putpixel((x, y), tuple(max(0, min(255, c + grain + groove)) for c in (r, g, b)) + (255,))
    return base


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--natural-wood", action="store_true", help="自然劣化木の3画像だけを再生成する")
    args = parser.parse_args()
    previews = []
    item_hashes = {}
    for entry in ENTRIES.values():
        id, kind = entry["id"], entry["kind"]
        if args.natural_wood and id not in ("eroded_wood", "decomposed_wood"):
            continue
        if kind == "oil":
            for suffix in ("still", "flow"):
                image = fluid(entry, suffix == "flow")
                target = OUT / "block" / f"{id}_{suffix}.png"
                target.parent.mkdir(parents=True, exist_ok=True)
                image.save(target)
                previews.append((id + "_" + suffix, image.resize((16, 16), Image.Resampling.BOX)))
            continue
        if id in ("eroded_wood", "decomposed_wood"):
            image = natural_wood(entry)
            if id == "eroded_wood":
                end = noise(id + "_top", "918879")
                for y in range(16):
                    for x in range(16):
                        ring = round(math.hypot(x - 7.5, (y - 7.5) * 1.1)) % 3
                        r, g, b, _ = end.getpixel((x, y))
                        end.putpixel((x, y), tuple(max(0, c - (20 if ring == 0 else 0)) for c in (r, g, b)) + (255,))
                end.save(OUT / "block/eroded_wood_top.png")
        elif kind == "ore":
            image = ore(entry)
        elif items.has_sprite(id):
            image = items.render_sprite(id)
            if kind == "item":
                validate_sprite(id, image, hashes=item_hashes)
            else:
                validate_sprite(id, image, grounded_bottom=(id in items.GROUNDED_BLOCK_IDS))
        elif id in ("dead_tree", "fallen_log") and "sprite" in entry:
            image = sprite(entry["sprite"])
        elif kind in ("rock", "soil"):
            image = noise(id, entry["color"], kind == "rock" and id in ("shale", "slate", "gneiss", "quartzite"))
        else:
            continue
        target = OUT / ("item" if kind == "item" else "block") / f"{id}.png"
        target.parent.mkdir(parents=True, exist_ok=True)
        image.save(target)
        previews.append((id, image))
    sheet = Image.new("RGB", (8 * 160, math.ceil(len(previews)/8) * 100), "#272727")
    draw = ImageDraw.Draw(sheet)
    for i, (id, image) in enumerate(previews):
        x, y = i % 8 * 160, i // 8 * 100
        expanded = image.resize((64, 64), Image.Resampling.NEAREST)
        sheet.paste(expanded, (x+48, y), expanded)
        draw.text((x+2, y+66), id[:25], fill="white")
        if len(id) > 25:
            draw.text((x+2, y+80), id[25:], fill="white")
    sheet.save(HERE / ("natural-wood-preview.png" if args.natural_wood else "preview.png"))
    print(f"{len(previews)}枚を生成")


if __name__ == "__main__":
    main()
