"""16x16アイテムドット絵の共有テンプレート・幾何ラスタライザ・検証・比較シート基盤。

標準ライブラリと Pillow 13.0.0 のみで動作する。
"""
from .core import (
    RGB,
    RGBA,
    ground_bottom,
    hex_rgb,
    hex_rgba,
    make_palette,
    render_grid,
    silhouette_mask,
    symmetrize_diagonal,
    validate_sprite,
)
from .geometry import (
    circle_mask,
    concentric_ring_grid,
    ellipse_mask,
    outline_mask,
    ring_mask,
)
from .sheet import (
    build_comparison_sheet,
    build_preview_sheet,
    draw_checkerboard,
)
from .templates import (
    TEMPLATE_NAMES,
    load_template,
    load_templates,
)

__all__ = [
    "RGB",
    "RGBA",
    "TEMPLATE_NAMES",
    "build_comparison_sheet",
    "build_preview_sheet",
    "circle_mask",
    "concentric_ring_grid",
    "draw_checkerboard",
    "ellipse_mask",
    "ground_bottom",
    "hex_rgb",
    "hex_rgba",
    "load_template",
    "load_templates",
    "make_palette",
    "outline_mask",
    "render_grid",
    "ring_mask",
    "silhouette_mask",
    "symmetrize_diagonal",
    "validate_sprite",
]
