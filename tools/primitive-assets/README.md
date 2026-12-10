# Primitive アセット生成

`modules/primitive` のアイテム・工具 16 種（`16×16 px`）を決定的 Python スクリプトで生成する。

## 生成規約

- 設計正本: [`docs/design/11-assets.md`](../../docs/design/11-assets.md)
- 外部画像・バニラ画像・画像生成 API は使用しない。
- `Pillow 13.0.0`（`../nature-assets/requirements.txt` と同一）のみで動作し、再実行で差分ゼロの PNG を出力する。
- 共通レンダラ・スタイル検証・比較シート生成および土器鍋3段階（`green_pot`, `dried_pot`, `ceramic_pot`）の共通テンプレート（`pottery_pot`）は `tools/item_templates/` を参照する（#234）。
- 全 16 品は二値アルファ（`α ∈ {0, 255}`）、外周 1px 透明余白（`bbox ⊆ [1..14, 1..14]`）、色数 5〜16 色、素材色セルアウト輪郭、SHA-256 一意性を満たす。
- 対称形の品（`tool_handle`, `digging_stick`, `biface`）は 45° 対角軸（`x + y = 15`）に対して輪郭・陰影とも対称とする。

## 実行方法

```powershell
python tools/primitive-assets/generate.py
```

出力先:
- `modules/primitive/src/main/resources/assets/ashen_frontier/textures/item/*.png`（16 品）
- `tools/primitive-assets/preview.png`（拡大・原寸・色数・パレット確認シート）
