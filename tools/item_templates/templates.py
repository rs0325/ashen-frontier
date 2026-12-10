"""共有16x16テンプレートグリッドのローダ。"""
from __future__ import annotations

import json
from functools import lru_cache
from pathlib import Path
from typing import Dict, List, Tuple

_DATA_PATH = Path(__file__).resolve().parent / "templates.json"


@lru_cache(maxsize=1)
def load_templates() -> Dict[str, Tuple[str, ...]]:
    raw = json.loads(_DATA_PATH.read_text(encoding="utf-8"))
    result: Dict[str, Tuple[str, ...]] = {}
    for name, grid in raw.items():
        if len(grid) != 16 or any(len(row) != 16 for row in grid):
            raise ValueError(f"Template {name!r} must be 16x16")
        result[name] = tuple(grid)
    return result


TEMPLATE_NAMES: Tuple[str, ...] = tuple(load_templates().keys())


def load_template(name: str) -> List[str]:
    templates = load_templates()
    if name not in templates:
        raise KeyError(f"Unknown template: {name!r}")
    return list(templates[name])
