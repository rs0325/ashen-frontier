# 遺物アセット

入力は`core/src/main/resources/catalog/relics.json`と、組込みGPT imageで生成した原本4枚。外部配布素材やバニラ画像を使用していない。

| 原本 | 対応プロンプト | 用途 |
|---|---|---|
| `source-atlas.png` | `prompt.txt` | 構成物の材質（8×8セルの最初の8枚） |
| `item-atlas.png` | `item-prompt.txt` | 旧個別Item原本（#227以降は未使用、履歴保持） |
| `equipment-atlas.png` | `equipment-prompt.txt` | 設備の全面を筐体で埋めた前面32種（8×4セル） |

Pillow 13.0.0（自然物と同じ制作依存）で`generate.py`を実行する。カタログのsprite列は種類ごとの原本セルの0始まり番号。個別Item50品および土壌汚染測定器（`contamination_meter`）の計51品は、`tools/item_templates/` の共有テンプレート・正規円ラスタライザ・検証基盤を参照する `items.py` により `docs/design/11-assets.md` の16×16ドット絵作風ガイド（二値アルファ・外周1px余白・段階パレット5〜16色・素材色輪郭・対称形ツールの対称軸陰影）に従って決定的に生成し、全51品のSHA-256ハッシュ重複を検査する（#227・#234）。

金属くず7種（`steel_scrap`, `iron_scrap`, `copper_scrap`, `alloy_scrap`, `aluminium_scrap`, `stainless_steel_scrap`, `titanium_scrap`）は共有テンプレート `metal_scrap_pile` で形状・陰影パターンを統一し、色パレットで明確に区別する（#234）。`gear` は8枚歯平歯車テンプレート `spur_gear_8`、`bearing`・`seal_ring`・`vacuum_seal`・`optical_lens` は中心 `(7.5, 7.5)` 基準の正規円テンプレートで生成する。`simple_wrench` は左下握り柄→右上C字オープンジョーの45°片口スパナ（持ち手軸 `x + y = 15` 対称）、装備系3種（`work_jacket`, `work_boots`, `protective_gloves`）はバニラ対応部位輪郭および5本指グローブ基準の共有テンプレート（`equipment_chestplate`, `equipment_boots`, `equipment_gloves`）で独自に生成する（#235）。その他のItemはそれぞれ別の図柄とし、構成物のみ同じ材質の形状間で図柄を共有する。窓・扉の規則的な枠抜きはコードで行う。設備は32×32の前面・側面・上面をモデルから参照し、底面は側面材質を使う。側面・上面は原本の筐体色を引き継ぎ、規則的なパネル継ぎ目・ボルト・通気孔を固定乱数で生成する。白い背景やアイコンの貼り付けは使わない。

`preview.png`はカタログ全件と`contamination_meter`を市松背景上に最近傍拡大した目視確認用。`equipment-preview.png`は設備32種の前面・側面・上面を並べた確認用。全51 Itemは16×16・二値アルファ・外周1px透明余白・5〜16色・ハッシュ一意、設備96面はすべて32×32・完全不透明であることをPNGから確認した。再実行に画像生成APIは不要。

```powershell
python tools/relic-assets/generate.py
```

## 劣化建材64件（#156）

確定（ユーザー承認 2026-11-27）。新しいshape付き行はruins-source-atlas.png（8列×5行、40面）とruins-prompt.txtを使用する。spriteはこの原稿の0始まりセルで、旧カタログは旧原稿を参照したまま。原稿は組込みGPT imageの自作画像で外部素材の転載なし。素材の利用はリポジトリのMITに従う。

ruins.pyの指定画素による手調整を既存generate.pyから呼ぶ。セル各辺の内側3%で罫線を除去→BOXで16×16→彩度0.72。健全/風化RCは混入鉄筋を対応する無筋面へ置き直して冷灰色化、ひび/白華/木の割れは固定座標で補正する。窓は二値アルファの枠・反射・ひびに描き直し、実際の欠落はモデル/衝突boxで表す。詳細座標はruins.pyを参照。金属板の穿孔も黒い絵だけにせず固定モデルで穴を空ける。平板と波板は重損傷でも異なる段差を持つ。

再生成は既存と同じpython tools/relic-assets/generate.py。画像生成APIは不要。16px原寸・最近傍拡大・市松・隣接面を確認し、原稿/最終プロンプト/手調整コードを同時保存する。登録/形状/回収は:core:1.21.1:runDataで生成する。モデルの向き/衝突はRuinGeometryとGameTestにより照合する。承認図の原稿プロンプトはruins-proposal-prompts.md、位置/段階の説明正本はdocs/design/16-m2-ruins.md。

ruins-preview.pngは新材64件の原寸16px・4倍拡大・2×2隣接比較を同時に示す。窓は拡大側の市松背景で二値アルファを確認する。実ゲームの描画/選択の見え方とは区別する。

鉄骨・平鋼板・波板は段階ごとに原稿セル20〜23を共有し、モデルはintact/weathered/pitted/section_loss_steel_beamの4画像へ直接参照する。板IDごとのPNGは制作対応表用の同一画像で、描画元の別材質にはしない。原稿の36〜39は保存するが製品画像には使用しない。

窓の正面・裏面は通常UV、厚み方向の端面は同じ画像の不透明な枠画素UV [0,0,1,1]を参照する。4種類×水平4方向をRuinModelTestで検査する。外部に露出する同方向の面を1px角で照合し、共面の重複を検出する検査も行う。形状の和集合一致とは別の検査である。


## #169：床壁8組の面調整

原稿は既存のsource-atlas.pngとprompt.txtを再利用し、追加の画像生成は行わない。generate.pyのmaterial_facesが全8組の切出し領域・色補正・対辺補正・上面摩耗・側面雨だれを定義する。RCは鉄筋が露出していないコンクリート原稿を冷灰色にし、断熱材・遮蔽材・複合材は枠/ボルト以外の面を採る。四辺へ一律の暗い輪郭を描かない。レンガ/タイル内部の目地と、柱・梁・パネルによる構成上の目地は残す。破断骨材は既存ruins.pyとruins-source-atlas.pngを継続使用する。

再生成：既存tools/nature-assets/requirements.txtのPillowで python tools/relic-assets/generate.py を実行後、ubuntu-0で :core:1.21.1:runData を実行する。手調整はすべてコードに含み、PNGへの直接加工はない。materials-preview.pngは原寸16px・4倍・上下/側面の4×4隣接確認用。各floorの_top/_sideを全面材・旧wall・標準階段/半段が参照する。登録IDや002のNBT・索引・署名は変更しない。共通の画像変更は旧worldの見え方にも及ぶ。


## #170：立体鉄筋かご

新4IDは既存ruins-source-atlas.png、ruins-prompt.txtの原稿を再利用する。ruins.pyの_mesh分岐に切出し位置、BOX縮小16px、彩度0.72を保存する。鉄筋は旧14/15セルの金属部分、RCは3セルの鋼材を含まない骨材部分を使い、鉄筋をRC画像へ描き足さない。旧4画像は同じ生成分岐のまま保持する。追加生成APIと外部素材は不要。

再生成はPython 3.12と既存Pillow 13.0.0で python tools/relic-assets/generate.py、その後ubuntu-0で :core:1.21.1:runData。ruins-preview.pngに68形状の16px原寸/4倍/2×2面を保存する。モデルは同じRuinGeometryのboxから生成し、接合部の完全埋没面を省略する。部分接面は隣の体積が遮蔽し、boxを分割して面数を増やさない。原寸の実描画、近接拡大、隣接セル、時間差撮影は作業のmanual-checks.mdへ記録する。

## #171：四方接続窓

新4IDの原稿は既存ruins-source-atlas.pngの24〜27セルとruins-prompt.txtを継続使用する。ruins.pyの旧窓と同じ二値アルファ処理で、外周の枠、反射、曇り、ひびを16pxへ描き直す。破損の開口は透明画像だけで表さず、上下枠と中央桟のboxをモデル・選択・衝突で共用する。端面と枠は不透明な隅のUV [0,0,1,1]を使う。新しい生成APIや外部素材は不要。

再生成はPython 3.12、既存Pillow 13.0.0で python tools/relic-assets/generate.py、その後ubuntu-0の :core:1.21.1:runData。ruins-preview.pngとpreview.pngに原寸・拡大を保存する。新paneのアイコン入力は同じ16px窓画像で、2D generatedを使う。旧windowのPNGとモデルは変更しない。

## #172：窓の2Dアイコン

旧window8種と新pane4種は、既存原稿とgenerate.py/ruins.pyの窓処理をそのまま入力に使う。生成済み16px窓画像をNEARESTで12×12へ縮小し、透明な16×16画像の(2,2)へ置く。枠・透過・ひびを引き継ぎ、四辺に2pxの余白を設ける。block用PNGは変更せず、textures/itemへ別のPNGを保存する。追加の画像生成APIや外部素材は使わない。

再生成はPython 3.12、既存requirements.txtのPillow 13.0.0で python tools/relic-assets/generate.py、その後ubuntu-0で :core:1.21.1:runData。原稿と画素調整は既存ファイルとこのスクリプトに保存され、PNGへの手作業の修正はない。小石の地上モデルは既存limestone画像を再利用するため新しい画像原稿はない。
