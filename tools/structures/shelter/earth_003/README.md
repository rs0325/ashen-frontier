# V8からV9へ渡すearth_003用シェルター入力（階段3B・全面内装）

`input.json`は`earth_003`制作用の差分入力。現行`earth_002`のNBT・索引・`protection.json`・`shelter.json`・衝突を上書きしない。`generate_input.py`により`earth_002`の`ashen_frontier:facilities/spawn`から決定的に再生成できる。

## 設計と保護範囲

- 元索引は`input.json`の`source_index`（`earth_002/index.json`）。原点`(-6696, 81, -8229)`、回転`NONE`、鏡映`NONE`、全`protectedPaths`・`loot`・`decay`・権利情報を引き継ぎ、`StructureConverter`（`format: "facility"`, `DataVersion=3955`, 48³分割）で`ashen_frontier:facilities/earth_003/spawn`として`build/shelter-003`へ出力する。`earth_002`資産名と衝突させない。
- 施工はすべて既存の`shelter_initial`（`[-6695, 81, -8229, -6668, 118, -8191]`）・`F1`予約・`D5`接続域（`x∈[-6690,-6677], y∈[81,87], z∈[-8229,-8213]`）・既存`spawn` NBT包絡（`y≤117`）の体積内に限定する。保護予約の拡張や外側の無断掘削は行わない。
- 常設階段（`surface_stairs`）・踊り場・接続通路（`shelter_to_stairs`）・栽培室通路（`cultivation_and_shared_water`）・予備出口（`d5_exit`）の全2×2踏面と端の半段で、支持面からの有効頭上**3.0B以上**を確保する（ただし、`d5_exit`の気密区画`d5_airlock_doors_xyz`における閉状態・素手開閉可能な`ashen_frontier:corroded_steel_door`2か所エアロックは必須経路上の例外とし、扉位置は開状態相当で通行可能・扉上部閉塞は入口頭上基準2.0B以上とする）。
  - 階段・踊り場の天井を`min(117, floor(h)+5)`へ統一し、居住室⇔階段入口（`x=-6684, z∈[-8206,-8205]`）の梁を`y=87`（頭上3.0B）へ上げる。
  - 階段の半段スラブを`ashen_frontier:concrete_slab[type=bottom]`へ統一し、床（`concrete_floor`）・壁（`reinforced_concrete_wall`）・天井（`reinforced_concrete_floor`）をコンクリート系で全面内装化する。自然岩は外周・内装裏に残す。
  - 照明（`minecraft:lantern[hanging=true]`、計27灯）はすべて天井支持・水平2面以上露出かつ通過空間外（支持面から下端まで3.0625B以上）へ配置する。
- 正規開口（地上入口`x=-6687, z∈[-8206,-8205], y∈[114,116]`幅2B/頭上3B、居住室⇔階段/P1/予備出口の各幅2B/頭上3B、D5接続開口`z=-8230`/`x=-6687`）を保持する。
- P1栽培床16面、共有水336kg・受渡し容器、個人配布（UUID別/救済/別JVM非再配布）、ベッド4台、看板7枚、初期採取60+7、材料露出56、D5`walkways`・D4鉱床/油/氷/水柱を維持する。

## 内装材の回収可能量（シェルター領域内）

`core/src/main/resources/catalog/relics.json`の回収定義に基づく集計（`input.json`の`recoverable_interior_materials`に同値を記録）：

| 回収アイテム | earth_002 | earth_003 | 増減 |
|---|---:|---:|---:|
| `ashen_frontier:concrete_floor` | 683 | 637 | -46 |
| `ashen_frontier:concrete_slab` | 0 | 256 | +256 |
| `ashen_frontier:weathered_concrete_slab` | 256 | 0 | -256 |
| `ashen_frontier:reinforced_concrete_floor` | 1,342 | 2,525 | +1,183 |
| **合計** | **2,281** | **3,418** | **+1,137** |

- 既存`concrete_floor`の減少（-46）は、半段スラブ直下の天井兼支持面62セルを`reinforced_concrete_floor`へ統一したことと、床下内装16セル追加の差による。
- 全面内装材は通常の採掘・チャンク保存に従い、再訪・再起動で復活しない。

## 再生成と検証

- 再生成: `generate_input.py`で`input.json`と`convert.json`を更新し、ubuntu-0で`:world:1.21.1:runStructureConvert -PstructureConfig=<checkout>/tools/structures/shelter/earth_003/convert.json`を実行できる。
- 単体テスト（`StructureConverterTest`）: `StructureConverter`による48³分割・権利/禁止物・002非衝突・全4回転（`NONE`, `CLOCKWISE_90`, `CLOCKWISE_180`, `COUNTERCLOCKWISE_90`）での頭上3B/支持/灯体/全面内装、および負例拒否を検証する。
- 実チャンクGameTest（`ShelterGameTests`）: `earth_003`入力を実レベルへ適用し、最終AIR込み合成列と実チャンクで全4経路の頭上3B・端の半段・灯体・全面内装（自然岩露出0）・24B見通し・保護/D4非干渉・P1/共有水/再訪非復活・内装材通常回収と非復活を検証する。
