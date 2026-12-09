# 原稿の切り出し・パーツ取り込みとV3固定資料（#174・#198・#199）

廃墟は素材回収が目的で、用途・種類による分類はしない。V3追加281棟は、手作りパーツからのモジュラー合成棟（75〜80%）と1棟丸ごとの個別建築原稿（20〜25%）を混在させる。原稿の受領・切り出し・取り込み・製品統合は#188で行う。A原稿・A/B比較は使わない。

## ワールドからの切り出し・単一`.nbt`取り込み

ワールド名・対角2点・正面・自由な識別名・種類・破損位置・使用の了承、またはStructure Block等で保存した単一`.nbt`を受ける。ワールド入力は保存・終了したワールドをregionと外部MCCごと作業用コピーへ保全し、原本へ書き込まない。`runStructureConvert`の引数：

- `buildingWorld`：ワールドの作業用コピー（`buildingNbt`と排他）
- `buildingCorners`：対角2点の絶対XYZをカンマ区切り6値（両端包含、`buildingWorld`指定時に必須）
- `buildingNbt`：Structure Block等で保存した単一`.nbt`ファイル（`buildingWorld`と排他）
- `buildingFront`：`north`/`east`/`south`/`west`（`buildingNbt`指定時の省略既定は`north`）
- `buildingName`：自由な識別名。小文字英数字・`_`・`-`のみ（例：`ruin_01-tilted`、`wall_spalled_tl`）
- `buildingKind`：`full`/`wall`/`corner`/`ground_entry`/`roof_wall`/`roof_corner`（省略時は`full`で既存動作と完全互換）
- `buildingDamage`：`none`/`tl`/`tr`/`bl`/`br`/`t`/`b`/`l`/`r`/`all`（省略時は`none`、`+`連結可。外側から正面を見た4象限マスクへ変換。`full`では`none`以外不可）
- `buildingOutput`：出力先（既定`build/structure-cutouts`）

例（ワールドからの1棟切り出し）：
`./gradlew :world:1.21.1:runStructureConvert -PbuildingWorld=build/world-copy -PbuildingCorners=0,60,0,27,123,23 -PbuildingFront=east -PbuildingName=ruin_01-tilted`

例（単一`.nbt`からのモジュラーパーツ取り込み）：
`./gradlew :world:1.21.1:runStructureConvert -PbuildingNbt=build/parts-in/corner_01.nbt -PbuildingKind=corner -PbuildingDamage=tl -PbuildingName=corner_01_tl`

`ashen-remote-verify`で`ubuntu-0`へ作業用コピーを保全して実行する。出力先は`full`が`<buildingOutput>/<name>.{nbt,json}`、パーツ種別指定時が`<buildingOutput>/parts/<kind>/<name>.{nbt,json}`。同名出力は上書きしない。

取り込み時は北正面・北西最下点原点へ正規化し、次を検査・記録する：

- 制御ブロック除去：入力内の`minecraft:structure_block`・`minecraft:jigsaw`を`minecraft:air`へ置換し、除去座標をJSONへ記録する。
- 標準角トリミング：北正面回転後に`corner`が`18×5×18`（`roof_corner`が`18×2×18`）の場合、`X=0..7, Z=0..12`の標準角`8×5×13`（`roof_corner`は`8×2×13`）へ自動トリミングする。
- 規格寸法・開口検査：パーツ種別ごとの確定寸法（`wall`: `10×5×6`、`corner`: `8×5×13`、`ground_entry`: `10×5×6`、`roof_wall`: `10×2×6`、`roof_corner`: `8×2×13`）と一致しない場合はエラーとする。`ground_entry`は手前縁石（`Z=0, Y=1`）の切り欠きと正面から室内へ通じる幅2B×高さ2B以上の通行開口（#190・#195の実衝突形状基準）を検査し開口座標を記録する。
- メタデータJSON：`kind`・`size_xyz`・4象限`damage_mask`・主床材／主構造材ID・除去制御ブロック座標・入力SHA-256を記録する。`full`では従来の`north_opening_candidates_xyz`等を維持する。通常Entityは取り込み対象外。

## モジュラー廃墟合成・最大30°逆写像傾斜プール生成（#199）

`#198` で取り込んだ `<partsDir>/parts/<kind>/<name>.{nbt,json}` から、コーナーWangタイル破損縁一致・中央床充填・屋上2B補完・下部基礎スカート・最大30°の3D回転逆写像傾斜・向き丸め・板ガラス/柵接続解決・上空余剰AIR疎化を行い、既存 `StructureConverter` で48³断片と `FacilityManifest` を生成する。

- `modularRuinConfig`：プール生成設定JSON（`partsDir`・`outputDir`・`mapVersion`・`idPrefix`・`poolSize`・`damageProbability`・`maxExcavationAirAboveFloor`・`rights`・任意 `variants`）

例：
`./gradlew :world:1.21.1:runStructureConvert -PmodularRuinConfig=build/modular-config.json`

出力先は `<outputDir>/converted/<variant>/data/...`・`pool-manifests.json`・`pool-report.json`。既存出力先は上書きしない。

## V3固定資料

`composition-proposal.json`/`md`は362候補・半分174・上限362と、中心/半径/σ・固定ID・座標・回転・密度・残骸化の正本。`districts-v3.json`は地区設定で、候補探索ツールや種類別の割当は含めない。

#188で合成棟および個別B原稿の実寸法・入口・支持/基礎・施工AIRと敷地制約を照合し、収まる原稿から棟の固定IDハッシュで選ぶ。原稿IDと対応を固定し、seedや列挙/チャンク順に依存させない。不適合候補は理由付き再案。候補のboundsは参考敷地包絡であり、個別B原稿の寸法上限ではない。[ユーザー向け仕様](b-spec.md)に合成用パーツ規格と自由形状の個別原稿手順をまとめる。
