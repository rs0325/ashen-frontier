# 劣化建材の登録・画像・回収対応表

確定（ユーザー承認 2026-11-27、#156）。relics.jsonからgenerate.pyで再生成する。既存IDは変更せず、旧64件を保持し、#170で鉄筋かご4件、#171で接続窓4件、#193で剥離・剥落の軽度/重度7件を追加する（計79件）。外観分類と既存品の再利用は[設計16](design/16-m2-ruins.md)を参照。

| ID（ashen_frontier:） | 日本語名 | shape | 原稿セル | 回収先（同名前空間） | 工具 | 画像 |
|---|---|---|---:|---|---|---|
| intact_reinforced_concrete | 健全な鉄筋コンクリート | cube | 0 | intact_reinforced_concrete | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_reinforced_concrete.png) |
| intact_reinforced_concrete_stairs | 健全な鉄筋コンクリートの階段 | stairs | 0 | intact_reinforced_concrete_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_reinforced_concrete_stairs.png) |
| intact_reinforced_concrete_slab | 健全な鉄筋コンクリートのハーフ | slab | 0 | intact_reinforced_concrete_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_reinforced_concrete_slab.png) |
| weathered_reinforced_concrete | 風化した鉄筋コンクリート | cube | 1 | weathered_reinforced_concrete | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_reinforced_concrete.png) |
| weathered_reinforced_concrete_stairs | 風化した鉄筋コンクリートの階段 | stairs | 1 | weathered_reinforced_concrete_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_reinforced_concrete_stairs.png) |
| weathered_reinforced_concrete_slab | 風化した鉄筋コンクリートのハーフ | slab | 1 | weathered_reinforced_concrete_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_reinforced_concrete_slab.png) |
| cracked_reinforced_concrete | ひび割れた鉄筋コンクリート | cube | 2 | cracked_reinforced_concrete | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_reinforced_concrete.png) |
| cracked_reinforced_concrete_stairs | ひび割れた鉄筋コンクリートの階段 | stairs | 2 | cracked_reinforced_concrete_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_reinforced_concrete_stairs.png) |
| cracked_reinforced_concrete_slab | ひび割れた鉄筋コンクリートのハーフ | slab | 2 | cracked_reinforced_concrete_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_reinforced_concrete_slab.png) |
| intact_concrete | 健全な無筋コンクリート | cube | 5 | intact_concrete | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_concrete.png) |
| intact_concrete_stairs | 健全な無筋コンクリートの階段 | stairs | 5 | intact_concrete_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_concrete_stairs.png) |
| intact_concrete_slab | 健全な無筋コンクリートのハーフ | slab | 5 | intact_concrete_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_concrete_slab.png) |
| weathered_concrete | 風化した無筋コンクリート | cube | 6 | weathered_concrete | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_concrete.png) |
| weathered_concrete_stairs | 風化した無筋コンクリートの階段 | stairs | 6 | weathered_concrete_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_concrete_stairs.png) |
| weathered_concrete_slab | 風化した無筋コンクリートのハーフ | slab | 6 | weathered_concrete_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_concrete_slab.png) |
| cracked_concrete | ひび割れた無筋コンクリート | cube | 7 | cracked_concrete | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_concrete.png) |
| cracked_concrete_stairs | ひび割れた無筋コンクリートの階段 | stairs | 7 | cracked_concrete_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_concrete_stairs.png) |
| cracked_concrete_slab | ひび割れた無筋コンクリートのハーフ | slab | 7 | cracked_concrete_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_concrete_slab.png) |
| intact_brickwork | 健全なレンガ積み | cube | 10 | intact_brickwork | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_brickwork.png) |
| intact_brickwork_stairs | 健全なレンガ積みの階段 | stairs | 10 | intact_brickwork_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_brickwork_stairs.png) |
| intact_brickwork_slab | 健全なレンガ積みのハーフ | slab | 10 | intact_brickwork_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_brickwork_slab.png) |
| weathered_brickwork | 風化したレンガ積み | cube | 11 | weathered_brickwork | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_brickwork.png) |
| weathered_brickwork_stairs | 風化したレンガ積みの階段 | stairs | 11 | weathered_brickwork_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_brickwork_stairs.png) |
| weathered_brickwork_slab | 風化したレンガ積みのハーフ | slab | 11 | weathered_brickwork_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_brickwork_slab.png) |
| cracked_brickwork | ひび割れたレンガ積み | cube | 12 | cracked_brickwork | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_brickwork.png) |
| cracked_brickwork_stairs | ひび割れたレンガ積みの階段 | stairs | 12 | cracked_brickwork_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_brickwork_stairs.png) |
| cracked_brickwork_slab | ひび割れたレンガ積みのハーフ | slab | 12 | cracked_brickwork_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_brickwork_slab.png) |
| spalled_reinforced_concrete | 剥落した鉄筋コンクリート | spalled_rc | 3 | spalled_reinforced_concrete | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/spalled_reinforced_concrete.png) |
| severely_spalled_reinforced_concrete | 断面が欠損した鉄筋コンクリート | severe_rc | 4 | severely_spalled_reinforced_concrete | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/severely_spalled_reinforced_concrete.png) |
| exposed_rebar | むき出しの鉄筋 | rebar | 14 | exposed_rebar | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/exposed_rebar.png) |
| corroded_exposed_rebar | 重腐食したむき出しの鉄筋 | corroded_rebar | 15 | corroded_exposed_rebar | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/corroded_exposed_rebar.png) |
| reinforced_concrete_rubble | 鉄筋コンクリートがれき | rc_rubble | 32 | reinforced_concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/reinforced_concrete_rubble.png) |
| lightly_broken_concrete | 表面が欠けた無筋コンクリート | lightly_broken_concrete | 8 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/lightly_broken_concrete.png) |
| broken_concrete | 欠けた無筋コンクリート | broken_concrete | 8 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/broken_concrete.png) |
| severely_broken_concrete | 大きく欠損した無筋コンクリート | severely_broken_concrete | 8 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/severely_broken_concrete.png) |
| lightly_broken_hollow_concrete | 表面が欠けた中空コンクリートブロック | lightly_hollow_concrete | 9 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/lightly_broken_hollow_concrete.png) |
| broken_hollow_concrete | 割れた中空コンクリートブロック | hollow_concrete | 9 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/broken_hollow_concrete.png) |
| severely_broken_hollow_concrete | 大きく割れた中空コンクリートブロック | severely_hollow_concrete | 9 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/severely_broken_hollow_concrete.png) |
| concrete_rubble | コンクリートがれき | rubble | 31 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/concrete_rubble.png) |
| lightly_spalled_brickwork | 表面がわずかに欠けたレンガ積み | lightly_broken_brick | 13 | brick_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/lightly_spalled_brickwork.png) |
| spalled_brickwork | 表面が剥落したレンガ積み | broken_brick | 13 | brick_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/spalled_brickwork.png) |
| severely_spalled_brickwork | 大きく剥落したレンガ積み | severely_broken_brick | 13 | brick_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/severely_spalled_brickwork.png) |
| brick_rubble | レンガがれき | rubble | 33 | brick_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/brick_rubble.png) |
| intact_asphalt | 原形を保つアスファルト | cube | 16 | intact_asphalt | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_asphalt.png) |
| weathered_asphalt | 退色してひび割れたアスファルト | cube | 17 | weathered_asphalt | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_asphalt.png) |
| raveled_asphalt | 骨材が脱落したアスファルト | cube | 18 | raveled_asphalt | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/raveled_asphalt.png) |
| asphalt_fragment | アスファルトの舗装片 | asphalt_fragment | 19 | asphalt_fragment | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/asphalt_fragment.png) |
| steel_rubble | 鋼材がれき | steel_rubble | 34 | steel_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/steel_rubble.png) |
| weathered_timber | 風化した木材 | cube | 28 | weathered_timber | axe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_timber.png) |
| split_timber | 干割れした木材 | cube | 29 | split_timber | axe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/split_timber.png) |
| rotten_timber | 腐朽した木材 | broken_timber | 30 | rotten_timber | axe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/rotten_timber.png) |
| split_timber_board | 割れた木の板 | split_board | 29 | split_timber_board | axe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/split_timber_board.png) |
| rotten_timber_board | 腐朽して欠けた木の板 | rotten_board | 30 | rotten_timber_board | axe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/rotten_timber_board.png) |
| timber_rubble | 木片がれき | wood_rubble | 35 | timber_rubble | axe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/timber_rubble.png) |
| intact_steel_beam | 被覆を保つ鉄骨 | beam | 20 | intact_steel_beam | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_steel_beam.png) |
| weathered_steel_beam | 表面が錆びた鉄骨 | beam | 21 | weathered_steel_beam | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_steel_beam.png) |
| pitted_steel_beam | 孔食した鉄骨 | beam | 22 | pitted_steel_beam | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/pitted_steel_beam.png) |
| section_loss_steel_beam | 断面が欠損した鉄骨 | damaged_beam | 23 | section_loss_steel_beam | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/section_loss_steel_beam.png) |
| clear_glass_window | 原形を保つガラス窓 | window | 24 | clear_glass_window | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/clear_glass_window.png) |
| clouded_glass_window | 汚れて曇ったガラス窓 | window | 25 | clouded_glass_window | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/clouded_glass_window.png) |
| cracked_glass_window | ひび割れたガラス窓 | window | 26 | cracked_glass_window | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_glass_window.png) |
| broken_glass_window | 割れて欠けたガラス窓 | broken_window | 27 | broken_glass_window | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/broken_glass_window.png) |
| coated_steel_sheet | 塗膜を保つ鋼板 | sheet | 20 | coated_steel_sheet | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/coated_steel_sheet.png) |
| coated_corrugated_steel_sheet | 塗膜を保つ波板鋼板 | corrugated | 20 | coated_corrugated_steel_sheet | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/coated_corrugated_steel_sheet.png) |
| rusted_steel_sheet | 錆びた鋼板 | sheet | 21 | rusted_steel_sheet | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/rusted_steel_sheet.png) |
| rusted_corrugated_steel_sheet | 錆びた波板鋼板 | corrugated | 21 | rusted_corrugated_steel_sheet | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/rusted_corrugated_steel_sheet.png) |
| perforated_steel_sheet | 穴の開いた鋼板 | perforated_sheet | 22 | perforated_steel_sheet | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/perforated_steel_sheet.png) |
| perforated_corrugated_steel_sheet | 穴の開いた波板鋼板 | perforated_corrugated | 22 | perforated_corrugated_steel_sheet | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/perforated_corrugated_steel_sheet.png) |
| remnant_steel_sheet | 残片の鋼板 | remnant_sheet | 23 | remnant_steel_sheet | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/remnant_steel_sheet.png) |
| remnant_corrugated_steel_sheet | 残片の波板鋼板 | remnant_corrugated | 23 | remnant_corrugated_steel_sheet | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/remnant_corrugated_steel_sheet.png) |
| exposed_rebar_mesh | 露出鉄筋かご | rebar_mesh | 14 | exposed_rebar_mesh | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/exposed_rebar_mesh.png) |
| corroded_rebar_mesh | 腐食した露出鉄筋かご | corroded_rebar_mesh | 15 | corroded_rebar_mesh | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/corroded_rebar_mesh.png) |
| lightly_spalled_reinforced_concrete_mesh | 表面が欠けた鉄筋コンクリート | lightly_spalled_rc_mesh | 3 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/lightly_spalled_reinforced_concrete_mesh.png) |
| spalled_reinforced_concrete_mesh | 鉄筋が一部露出した剥離RC | spalled_rc_mesh | 3 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/spalled_reinforced_concrete_mesh.png) |
| severely_spalled_reinforced_concrete_mesh | 鉄筋かごが露出した重度剥離RC | severe_rc_mesh | 4 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/severely_spalled_reinforced_concrete_mesh.png) |
| clear_glass_pane | 原形を保つ板ガラス | pane | 24 | clear_glass_pane | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/clear_glass_pane.png) |
| clouded_glass_pane | 汚れて曇った板ガラス | pane | 25 | clouded_glass_pane | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/clouded_glass_pane.png) |
| cracked_glass_pane | ひび割れた板ガラス | pane | 26 | cracked_glass_pane | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_glass_pane.png) |
| broken_glass_pane | 割れて欠けた板ガラス | pane | 27 | broken_glass_pane | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/broken_glass_pane.png) |

全件が硬さ2.0、Blockと同名BlockItem。対象外の建材は暫定素材会計1 kg・自身1個回収（二重ハーフは2個）。#193の剥離・剥落4系統×3段階（計12種）は残存体積に応じた `mass_kg`（充実材 0.9 / 0.75 / 0.5 kg、中空 0.75 / 0.5 / 0.35 kg）を持ち、適正工具（ツルハシ）での採掘時に母材がれき（軽度3・中度2・重度1、中空は軽度2・中度1〜2・重度1）と鉄筋コンクリートの `steel_scrap`（中度50%・重度1個確定）を直接回収する。損傷は静的、専用修理なし。

## 床壁の代表材（#169）

全面材は既存floor IDを代表とする。旧wallは登録・保存・設置を維持し、適正工具で代表材1個へ回収する。新規一覧から除外し、002の原稿・資産は再生成しない。非GitHub配布は未確認。

| 代表ID | 旧ID | 日本語 / English | 回収数 |
|---|---|---|---:|
| concrete_floor | concrete_wall | コンクリート / Concrete | 1 |
| reinforced_concrete_floor | reinforced_concrete_wall | 鉄筋コンクリート / Reinforced Concrete | 1 |
| corroded_steel_floor | corroded_steel_wall | 腐食鋼板 / Corroded Steel | 1 |
| firebrick_floor | firebrick_wall | 耐火煉瓦 / Firebrick | 1 |
| insulation_floor | insulation_wall | 断熱材 / Insulation | 1 |
| chemical_tile_floor | chemical_tile_wall | 耐薬品タイル / Chemical-resistant Tile | 1 |
| shielding_floor | shielding_wall | 遮蔽材 / Shielding | 1 |
| composite_floor | composite_wall | 複合材 / Composite | 1 |

8組は硬さ2.0・pickaxe適性・暫定素材会計1 kg。階段/半段のIDは独立のまま、上下/側面画像のみ共有する。二重半段の回収数は2個。旧wall用PNGも代表材上面と同じ原稿から再生成する。

## 鉄筋かごの新旧対応（#170・#186・#190）

Issueの4仮IDをそのまま採用。mesh接尾辞は旧平面形状と区別でき、既存の材質・損傷接頭辞を維持するため。旧4IDの見た目モデル・空文脈形状・登録・水平facing・保存・自身回収は変更せず、新規一覧/003制作から除外する。選択枠線とエンティティ衝突は対象廃墟ブロック（旧4IDを含む）でフルブロック（`Shapes.block()`）に統一する（#190）。

| 旧ID | 新ID（仮IDから変更なし） | 英名 / 日名 | box上限 |
|---|---|---|---:|
| exposed_rebar | exposed_rebar_mesh | Exposed Rebar Cage / 露出鉄筋かご | 12 |
| corroded_exposed_rebar | corroded_rebar_mesh | Corroded Rebar Cage / 腐食した露出鉄筋かご | 12 |
| spalled_reinforced_concrete | spalled_reinforced_concrete_mesh | Spalled Reinforced Concrete Cage / 鉄筋が一部露出した剥離RC | 28 |
| severely_spalled_reinforced_concrete | severely_spalled_reinforced_concrete_mesh | Severely Spalled Reinforced Concrete Cage / 鉄筋かごが露出した重度剥離RC | 28 |

裸鉄筋2種は硬さ2.0、pickaxe適性、暫定会計1 kg、自身のBlockItemを1個回収。鉄筋は各軸2×2本の井桁（太さ2px、横断座標3〜5/11〜13px、12box）。剥離RCは軽度（母材16box・露出鉄筋0、`lightly_spalled_reinforced_concrete_mesh`）・中度・重度（母材16box＋鉄筋12box、28box）の3段階とし、#193の段階質量（0.9 / 0.75 / 0.5 kg）と母材がれき＋`steel_scrap`の直接回収を適用する。格子セルは制作側で1棟原則64個以内とし、既存earth_002の原稿・NBT・索引・署名は変更しない。

## 接続窓の新旧対応（#171）

仮IDをそのまま採用。glass_paneは既存のglass_windowと区別でき、材質・劣化の接頭辞を維持する。旧4IDの登録・facing・形状・保存・自身回収を保持し、isLegacyで新一覧からのみ除外する。

| 旧ID | 新ID（仮IDから変更なし） | English / 日本語 |
|---|---|---|
| clear_glass_window | clear_glass_pane | Clear Glass Pane / 原形を保つ板ガラス |
| clouded_glass_window | clouded_glass_pane | Clouded Glass Pane / 汚れて曇った板ガラス |
| cracked_glass_window | cracked_glass_pane | Cracked Glass Pane / ひび割れた板ガラス |
| broken_glass_window | broken_glass_pane | Broken Glass Pane / 割れて欠けた板ガラス |

各32状態（N/E/S/W＋waterlogged）、硬さ2.0、pickaxe、暫定1 kg、自身1個回収。新4種・旧glass_window4種・バニラ無色/着色paneを許可し、他は全面衝突と支持面がある材だけに接続する。鉄柵・鉄筋・低い壁へ一律接続しない。旧RC/鋼製windowは許可窓に含めない。
multipartは中央桟1boxと北腕1box（破損は上下枠2box＋コーナーガラス残片2boxの4box）を共有し、腕を4方向に回す。四方向時の破損モデルは17boxで、各部分モデルは最大4box。接続16形状を水と共用してキャッシュし、選択枠線とエンティティ衝突は四方接続板ガラス4種および旧窓4種（`IronBarsBlock` 系列）ともバニラ板ガラスと同じ接続状態に応じた細い形状とする（#195）。NBT変換は全棟で解決してから既存48B断片/チャンク索引へ分割し、waterlogged=false。earth_002は再生成しない。
