# 自然物アセット

カタログの正本は`core/src/main/resources/catalog/nature.json`。登録・datagen・素材生成はこのファイルを読む。

岩石の粒状模様、土、液体の周期模様は固定シードのコードで生成する。自然素材2Dアイテム34種（原鉱23種・石炭4種・地表採集/生物7種）および同一スプライトを共有する地上自然物8種（`dead_grass`, `fiber_bundle`, `loose_pebble`, `loose_flint`, `fallen_branch`, `seed_specimen`, `fungus_specimen`, `rubber_plant_propagule`）は、`tools/item_templates/` の共有テンプレート・レンダラ・スタイル検証を参照する `items.py` により段階パレット・素材色セルアウト輪郭・左上光源・完全二値アルファの16×16ドット絵として決定的に生成する（`cross` モデルの接地自然物ブロックは底辺 `y=15` 接地、アイテム34種は外周1px透明余白）。原鉱・炭系27種は `RAW_MINERAL_TEMPLATES` のデータ定義により `raw_ore_cluster`・`raw_coal_lump`・`raw_crystal_cluster` の共有テンプレートへ統一し、色パレットで区別する（#234）。その他の旧スプライト・鉱石オーバーレイ・自然劣化木は組込みGPT imageで生成した `source-atlas.png` を使う。プロンプトは `prompt.txt` に保存する。バニラ画像は読み込まない。

Pillow 13.0.0で `generate.py` を実行する。`source-atlas.png` を使う旧スプライトはアトラスをセル単位に切り、BOXで16×16へ面積平均してからアルファを二値化する。拡大した確認シートは最近傍。鉱石は母岩と、鉱物の色を付けた粒のオーバーレイを合成する。

```powershell
python tools/nature-assets/generate.py
```

流体のstillは16×16、flowは標準の流体描画が半幅をサンプリングするため32×32。アニメーションのない周期模様とする。原本は組込みGPT imageで生成した画像をそのまま保存し、元セルのアルファを維持して縮小する。再実行に画像生成APIは不要。

## #173 自然劣化木

原稿は既存source-atlas.pngの32（枯木）・33（倒木）セルと既存prompt.txtを再利用する。追加の画像生成APIや外部素材は使わない。generate.pyのnatural_woodが16px切出しの明暗を灰褐色/褐色の固定乱数地へ合成し、浸食木は縦の繊維、分解木は不規則な裂け目を描く。樹皮・製材の板目地を追加しない。浸食木の端面は同じ地色から同心状の年輪を描く。全画素を不透明にして選択/衝突形状と見える輪郭を合わせる。

Python 3.12と既存requirements.txtのPillowで python tools/nature-assets/generate.py --natural-wood を実行し、ubuntu-0の :core:1.21.1:runData でモデルを生成する。原稿・色・切出し・全調整と固定乱数の種はスクリプトに保存され、PNGへの直接手直しはない。natural-wood-preview.pngは追加した16px画像の拡大一覧。既存材のPNGとpreview.pngは変更しない。軸ごとの端面・接地・手持ち・GUIは自動撮影の記録へ残す。
