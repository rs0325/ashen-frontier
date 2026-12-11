# 劣化建材の登録・画像・回収対応表

確定（ユーザー承認 2026-11-27 #156、2026-12-09 #202・#203改訂、2026-12-10 #212・#216・#218・#224・#232・#233改訂）。relics.jsonからgenerate.pyで再生成する。#156の64件から#202でコンクリート・RCの健全重複6件を代表材へ統合し、#170で鉄筋かご4件、#171で接続窓4件、#193で剥離・剥落の軽度/重度7件、#202で露出鉄筋かご2件、#216でフルブロック劣化ガラス4件と木材・アスファルトの階段/ハーフ10件、#218で剥離・剥落・腐朽段階の立体欠損階段/ハーフ20件、#224で6方向接続の中・小鉄骨8件を追加し、#232で中・小鉄骨をH形断面へ統一・鋼材4画像の継ぎ目色を修正、#233でコンクリート系全体の明度を引き上げ鉄筋コンクリート柵へPコンを追加する（計117件）。外観分類と既存品の再利用は[設計16](design/16-m2-ruins.md)を参照。

| ID（ashen_frontier:） | 日本語名 | shape | 原稿セル | 回収先（同名前空間） | 工具 | 画像 |
|---|---|---|---:|---|---|---|
| weathered_reinforced_concrete | 風化した鉄筋コンクリート | cube | 1 | weathered_reinforced_concrete | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_reinforced_concrete.png) |
| weathered_reinforced_concrete_stairs | 風化した鉄筋コンクリートの階段 | stairs | 1 | weathered_reinforced_concrete_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_reinforced_concrete.png) |
| weathered_reinforced_concrete_slab | 風化した鉄筋コンクリートのハーフ | slab | 1 | weathered_reinforced_concrete_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_reinforced_concrete.png) |
| cracked_reinforced_concrete | ひび割れた鉄筋コンクリート | cube | 2 | cracked_reinforced_concrete | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_reinforced_concrete.png) |
| cracked_reinforced_concrete_stairs | ひび割れた鉄筋コンクリートの階段 | stairs | 2 | cracked_reinforced_concrete_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_reinforced_concrete.png) |
| cracked_reinforced_concrete_slab | ひび割れた鉄筋コンクリートのハーフ | slab | 2 | cracked_reinforced_concrete_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_reinforced_concrete.png) |
| weathered_concrete | 風化したコンクリート | cube | 6 | weathered_concrete | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_concrete.png) |
| weathered_concrete_stairs | 風化したコンクリートの階段 | stairs | 6 | weathered_concrete_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_concrete.png) |
| weathered_concrete_slab | 風化したコンクリートのハーフ | slab | 6 | weathered_concrete_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_concrete.png) |
| cracked_concrete | ひび割れたコンクリート | cube | 7 | cracked_concrete | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_concrete.png) |
| cracked_concrete_stairs | ひび割れたコンクリートの階段 | stairs | 7 | cracked_concrete_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_concrete.png) |
| cracked_concrete_slab | ひび割れたコンクリートのハーフ | slab | 7 | cracked_concrete_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_concrete.png) |
| intact_brickwork | レンガ積み | cube | 10 | intact_brickwork | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_brickwork.png) |
| intact_brickwork_stairs | レンガ積みの階段 | stairs | 10 | intact_brickwork_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_brickwork.png) |
| intact_brickwork_slab | レンガ積みのハーフ | slab | 10 | intact_brickwork_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_brickwork.png) |
| weathered_brickwork | 風化したレンガ積み | cube | 11 | weathered_brickwork | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_brickwork.png) |
| weathered_brickwork_stairs | 風化したレンガ積みの階段 | stairs | 11 | weathered_brickwork_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_brickwork.png) |
| weathered_brickwork_slab | 風化したレンガ積みのハーフ | slab | 11 | weathered_brickwork_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_brickwork.png) |
| cracked_brickwork | ひび割れたレンガ積み | cube | 12 | cracked_brickwork | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_brickwork.png) |
| cracked_brickwork_stairs | ひび割れたレンガ積みの階段 | stairs | 12 | cracked_brickwork_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_brickwork.png) |
| cracked_brickwork_slab | ひび割れたレンガ積みのハーフ | slab | 12 | cracked_brickwork_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_brickwork.png) |
| spalled_reinforced_concrete | 剥落した鉄筋コンクリート | spalled_rc | 3 | spalled_reinforced_concrete | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/spalled_reinforced_concrete.png) |
| severely_spalled_reinforced_concrete | 断面が欠損した鉄筋コンクリート | severe_rc | 4 | severely_spalled_reinforced_concrete | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/severely_spalled_reinforced_concrete.png) |
| exposed_rebar | むき出しの鉄筋 | rebar | 14 | exposed_rebar | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/exposed_rebar.png) |
| corroded_exposed_rebar | 重腐食したむき出しの鉄筋 | corroded_rebar | 15 | corroded_exposed_rebar | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/corroded_exposed_rebar.png) |
| reinforced_concrete_rubble | 鉄筋コンクリートがれき | rc_rubble | 32 | reinforced_concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/reinforced_concrete_rubble.png) |
| lightly_broken_concrete | 表面が欠けたコンクリート | lightly_broken_concrete | 8 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/lightly_broken_concrete.png) |
| broken_concrete | 欠けたコンクリート | broken_concrete | 8 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/broken_concrete.png) |
| severely_broken_concrete | 大きく欠損したコンクリート | severely_broken_concrete | 8 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/severely_broken_concrete.png) |
| lightly_broken_hollow_concrete | 表面が欠けた中空コンクリートブロック | lightly_hollow_concrete | 9 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/lightly_broken_hollow_concrete.png) |
| broken_hollow_concrete | 割れた中空コンクリートブロック | hollow_concrete | 9 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/broken_hollow_concrete.png) |
| severely_broken_hollow_concrete | 大きく割れた中空コンクリートブロック | severely_hollow_concrete | 9 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/severely_broken_hollow_concrete.png) |
| concrete_rubble | コンクリートがれき | rubble | 31 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/concrete_rubble.png) |
| lightly_spalled_brickwork | 表面がわずかに欠けたレンガ積み | lightly_broken_brick | 13 | brick_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/lightly_spalled_brickwork.png) |
| spalled_brickwork | 表面が剥落したレンガ積み | broken_brick | 13 | brick_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/spalled_brickwork.png) |
| severely_spalled_brickwork | 大きく剥落したレンガ積み | severely_broken_brick | 13 | brick_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/severely_spalled_brickwork.png) |
| brick_rubble | レンガがれき | rubble | 33 | brick_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/brick_rubble.png) |
| intact_asphalt | アスファルト | cube | 16 | intact_asphalt | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_asphalt.png) |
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
| intact_steel_beam | 被覆を保つ大鉄骨 | beam | 20 | intact_steel_beam | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_steel_beam.png) |
| weathered_steel_beam | 表面が錆びた大鉄骨 | beam | 21 | weathered_steel_beam | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_steel_beam.png) |
| pitted_steel_beam | 孔食した大鉄骨 | beam | 22 | pitted_steel_beam | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/pitted_steel_beam.png) |
| section_loss_steel_beam | 断面が欠損した大鉄骨 | damaged_beam | 23 | section_loss_steel_beam | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/section_loss_steel_beam.png) |
| intact_medium_steel_beam | 被覆を保つ中鉄骨 | medium_beam | 20 | intact_medium_steel_beam | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_steel_beam.png) |
| weathered_medium_steel_beam | 表面が錆びた中鉄骨 | medium_beam | 21 | weathered_medium_steel_beam | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_steel_beam.png) |
| pitted_medium_steel_beam | 孔食した中鉄骨 | medium_beam | 22 | pitted_medium_steel_beam | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/pitted_steel_beam.png) |
| section_loss_medium_steel_beam | 断面が欠損した中鉄骨 | damaged_medium_beam | 23 | section_loss_medium_steel_beam | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/section_loss_steel_beam.png) |
| intact_small_steel_beam | 被覆を保つ小鉄骨 | small_beam | 20 | intact_small_steel_beam | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_steel_beam.png) |
| weathered_small_steel_beam | 表面が錆びた小鉄骨 | small_beam | 21 | weathered_small_steel_beam | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_steel_beam.png) |
| pitted_small_steel_beam | 孔食した小鉄骨 | small_beam | 22 | pitted_small_steel_beam | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/pitted_steel_beam.png) |
| section_loss_small_steel_beam | 断面が欠損した小鉄骨 | damaged_small_beam | 23 | section_loss_small_steel_beam | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/section_loss_steel_beam.png) |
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
| exposed_rebar_mesh | 露出鉄筋かご | rebar_mesh | 14 | steel_scrap | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/exposed_rebar_mesh.png) |
| corroded_rebar_mesh | 腐食した露出鉄筋かご | corroded_rebar_mesh | 15 | steel_scrap | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/corroded_rebar_mesh.png) |
| thinned_rebar_mesh | 断面が痩せた露出鉄筋かご | thinned_rebar_mesh | 15 | steel_scrap | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/thinned_rebar_mesh.png) |
| broken_rebar_mesh | 破断した露出鉄筋かご | broken_rebar_mesh | 15 | steel_scrap | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/broken_rebar_mesh.png) |
| lightly_spalled_reinforced_concrete_mesh | 表面が欠けた鉄筋コンクリート | lightly_spalled_rc_mesh | 3 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/lightly_spalled_reinforced_concrete_mesh.png) |
| spalled_reinforced_concrete_mesh | 鉄筋が一部露出した剥離RC | spalled_rc_mesh | 3 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/spalled_reinforced_concrete_mesh.png) |
| severely_spalled_reinforced_concrete_mesh | 鉄筋かごが露出した重度剥離RC | severe_rc_mesh | 4 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/severely_spalled_reinforced_concrete_mesh.png) |
| clear_glass_pane | 原形を保つ板ガラス | pane | 24 | clear_glass_pane | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/clear_glass_pane.png) |
| clouded_glass_pane | 汚れて曇った板ガラス | pane | 25 | clouded_glass_pane | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/clouded_glass_pane.png) |
| cracked_glass_pane | ひび割れた板ガラス | pane | 26 | cracked_glass_pane | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_glass_pane.png) |
| broken_glass_pane | 割れて欠けた板ガラス | pane | 27 | broken_glass_pane | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/broken_glass_pane.png) |
| clear_glass | 原形を保つガラス | cube | 24 | clear_glass | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/clear_glass_pane.png) |
| clouded_glass | 汚れて曇ったガラス | cube | 25 | clouded_glass | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/clouded_glass_pane.png) |
| cracked_glass | ひび割れたガラス | cube | 26 | cracked_glass | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/cracked_glass_pane.png) |
| broken_glass | 割れて欠けたガラス | cube | 27 | broken_glass | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/broken_glass_pane.png) |
| weathered_timber_stairs | 風化した木材の階段 | stairs | 28 | weathered_timber_stairs | axe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_timber.png) |
| weathered_timber_slab | 風化した木材のハーフ | slab | 28 | weathered_timber_slab | axe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_timber.png) |
| split_timber_stairs | 干割れした木材の階段 | stairs | 29 | split_timber_stairs | axe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/split_timber.png) |
| split_timber_slab | 干割れした木材のハーフ | slab | 29 | split_timber_slab | axe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/split_timber.png) |
| intact_asphalt_stairs | アスファルトの階段 | stairs | 16 | intact_asphalt_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_asphalt.png) |
| intact_asphalt_slab | アスファルトのハーフ | slab | 16 | intact_asphalt_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/intact_asphalt.png) |
| weathered_asphalt_stairs | 退色してひび割れたアスファルトの階段 | stairs | 17 | weathered_asphalt_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_asphalt.png) |
| weathered_asphalt_slab | 退色してひび割れたアスファルトのハーフ | slab | 17 | weathered_asphalt_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/weathered_asphalt.png) |
| raveled_asphalt_stairs | 骨材が脱落したアスファルトの階段 | stairs | 18 | raveled_asphalt_stairs | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/raveled_asphalt.png) |
| raveled_asphalt_slab | 骨材が脱落したアスファルトのハーフ | slab | 18 | raveled_asphalt_slab | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/raveled_asphalt.png) |
| lightly_spalled_reinforced_concrete_stairs | 表面が欠けた鉄筋コンクリートの階段 | stairs | 3 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/lightly_spalled_reinforced_concrete_mesh.png) |
| lightly_spalled_reinforced_concrete_slab | 表面が欠けた鉄筋コンクリートのハーフ | slab | 3 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/lightly_spalled_reinforced_concrete_mesh.png) |
| spalled_reinforced_concrete_stairs | 鉄筋が一部露出した剥離RCの階段 | stairs | 3 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/spalled_reinforced_concrete_mesh.png) |
| spalled_reinforced_concrete_slab | 鉄筋が一部露出した剥離RCのハーフ | slab | 3 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/spalled_reinforced_concrete_mesh.png) |
| severely_spalled_reinforced_concrete_stairs | 鉄筋かごが露出した重度剥離RCの階段 | stairs | 4 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/severely_spalled_reinforced_concrete_mesh.png) |
| severely_spalled_reinforced_concrete_slab | 鉄筋かごが露出した重度剥離RCのハーフ | slab | 4 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/severely_spalled_reinforced_concrete_mesh.png) |
| lightly_broken_concrete_stairs | 表面が欠けたコンクリートの階段 | stairs | 8 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/lightly_broken_concrete.png) |
| lightly_broken_concrete_slab | 表面が欠けたコンクリートのハーフ | slab | 8 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/lightly_broken_concrete.png) |
| broken_concrete_stairs | 欠けたコンクリートの階段 | stairs | 8 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/broken_concrete.png) |
| broken_concrete_slab | 欠けたコンクリートのハーフ | slab | 8 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/broken_concrete.png) |
| severely_broken_concrete_stairs | 大きく欠損したコンクリートの階段 | stairs | 8 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/severely_broken_concrete.png) |
| severely_broken_concrete_slab | 大きく欠損したコンクリートのハーフ | slab | 8 | concrete_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/severely_broken_concrete.png) |
| lightly_spalled_brickwork_stairs | 表面がわずかに欠けたレンガ積みの階段 | stairs | 13 | brick_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/lightly_spalled_brickwork.png) |
| lightly_spalled_brickwork_slab | 表面がわずかに欠けたレンガ積みのハーフ | slab | 13 | brick_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/lightly_spalled_brickwork.png) |
| spalled_brickwork_stairs | 表面が剥落したレンガ積みの階段 | stairs | 13 | brick_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/spalled_brickwork.png) |
| spalled_brickwork_slab | 表面が剥落したレンガ積みのハーフ | slab | 13 | brick_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/spalled_brickwork.png) |
| severely_spalled_brickwork_stairs | 大きく剥落したレンガ積みの階段 | stairs | 13 | brick_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/severely_spalled_brickwork.png) |
| severely_spalled_brickwork_slab | 大きく剥落したレンガ積みのハーフ | slab | 13 | brick_rubble | pickaxe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/severely_spalled_brickwork.png) |
| rotten_timber_stairs | 腐朽した木材の階段 | stairs | 30 | rotten_timber_stairs | axe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/rotten_timber.png) |
| rotten_timber_slab | 腐朽した木材のハーフ | slab | 30 | rotten_timber_slab | axe | [16px](../core/src/main/resources/assets/ashen_frontier/textures/block/rotten_timber.png) |

全件が硬さ2.0、Blockと同名BlockItem。全構成物（`kind == "structure"`）に採掘工具条件（木系 `#ashen_frontier:wood_tools`、その他 `#ashen_frontier:rock_tools`）を統一付与し、階段・ハーフ、フルブロックガラス、および中・小鉄骨は母材・対応板ガラス・大鉄骨のテクスチャを共有して重複PNGを持たない（#202・#216・#218・#224）。対象外の建材は暫定素材会計1 kg・自身1個回収（二重ハーフは2個）。#224・#232の鉄骨3サイズ×劣化4段階（計12種）はいずれもH形断面・ツルハシで自身1個回収とし、体積・劣化段階別の `mass_kg`（大 `1.00 / 0.90 / 0.75 / 0.50 kg`、中 `0.50 / 0.45 / 0.38 / 0.25 kg`、小 `0.25 / 0.22 / 0.18 / 0.12 kg`）を持つ。中鉄骨（`8×8 px` 包絡・H形断面）・小鉄骨（`4×4 px` 包絡・H形断面）は6方向3D接続＋`waterlogged`（各128状態、64形状キャッシュ、`uvlock=true`）で、中・小鉄骨同士、大鉄骨のフランジ面・同軸端面、および支持面ブロックへ自動接続する。鋼材4段階テクスチャ（`sprite` 20〜23）は隣接セル境界の赤茶・青灰にじみを除外した `inset=0.14` 切り出し＋低周波勾配除去・対辺周期シームレス化（`ΔRGB ≤ 2.5`）を適用する。#193の剥離・剥落4系統×3段階（計12種）は残存体積に応じた `mass_kg`（充実材 0.9 / 0.75 / 0.5 kg、中空 0.75 / 0.5 / 0.35 kg）を持ち、適正工具（ツルハシ）での採掘時に母材がれき（軽度3・中度2・重度1、中空は軽度2・中度1〜2・重度1）と鉄筋コンクリートの `steel_scrap`（中度50%・重度1個確定）を直接回収する。#218の剥離・剥落階段/ハーフ18種は体積比連動（階段 `0.68 / 0.56 / 0.38 kg`・ハーフ `0.45 / 0.38 / 0.25 kg`、母材がれき階段 `2 / 1〜2 / 1個`・単一ハーフ `1〜2 / 1 / 1個`・二重ハーフ `3 / 2 / 1個`、RC追加 `steel_scrap` 階段 `0 / 37.5% / 75%`・単一ハーフ `0 / 25% / 50%`・二重ハーフ `0 / 50% / 1個確定`）、腐朽木材階段/ハーフ2種は斧で自身回収（`1.0 kg`）とする。#202の露出鉄筋かご4段階（`exposed` / `corroded` / `thinned` / `broken`）は段階質量（`0.45 / 0.40 / 0.30 / 0.15 kg`）を持ち、ツルハシ採掘時に `steel_scrap`（`3 / 2〜3 / 2 / 1個`）を直接回収する。損傷は静的、専用修理なし。

## 床壁の代表材（#169・#202）

全面材は既存floor IDを代表とする。旧wallは登録・保存・設置を維持し、適正工具で代表材1個へ回収する。新規一覧から除外し、002の原稿・資産は再生成しない。未リリースかつ同梱NBTで未使用の `intact_{concrete,reinforced_concrete}{,_stairs,_slab}` 6 IDは#202で代表材（`{concrete,reinforced_concrete}_{floor,stairs,slab}`）へ統合削除し、`tools/structures` 取り込み時の自動正規化辞書で互換を維持する。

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

8組は硬さ2.0・pickaxe適性・暫定素材会計1 kg。階段/半段のIDは独立のまま、画像のみ共有する。二重半段の回収数は2個。旧wall用PNGも代表材と同じ原稿から再生成する。コンクリート・鉄筋コンクリートは#203で `_floor_top` / `_floor_side` 分離を廃止し、#233で全面共通の明るい打放しセメント灰（HSV `H=38°–50°, V=67.5–69.5%, S=4.0–6.0%`、`cube_all`）へ統一する（他6組は `_floor_top` / `_floor_side` を維持）。

## 境界連続化・複数variant・Pコン陰影・剥落残り面（#203・#212・#233）

CTM等の外部Modや隣接参照BlockStateは追加せず、全タイル建材へ低周波照明勾配除去＋トーラス周期コサインブレンド（同種隣接平均 `ΔRGB ≤ 3.0`）および異段階間の外縁1〜2px母材色フェードを適用する。
- 複数variant全面 `cube`（各4種・重み付き配列 `4:3:3:2`・追加24 PNG/モデル）：`cracked_{concrete,reinforced_concrete,brickwork}`、`weathered_{concrete,reinforced_concrete,brickwork,asphalt}`、`raveled_asphalt`。階段・ハーフは基準1枚を維持する。`cracked_reinforced_concrete` は全4 variantを `cracked_concrete` と同一画像に統一する。
- `cracked_*` は偶数16px回転ズレと2×2中央正方形を防ぐため、対辺共通アンカー座標（コンクリート/RC: `T=(6,0), B=(6,15), L=(0,10), R=(15,10)`、レンガ: 共通目地上 `T=(2,0), B=(2,15), L=(0,6), R=(15,6)`）を全variantで共有しつつ、アンカー直後 `dist=1..2` で必ず屈曲させ、2+2対角分離・3+1非対称構成（軸平行連続最大4px、角近傍割れは `dist=1` 止め）とする。`brickwork` 系は共通4段ランニングボンド目地グリッドを維持し面内回転を禁止する。
- RCは `#212` で鉄筋位置 `{3, 4, 11, 12}` の錆・湿潤着色を全段階から撤去し、全画素を低彩度セメント灰（`S ≤ 10.5%`）に収める。`#233` で健全母材を `V=67.5–69.5%` へ引き上げ、健全 `reinforced_concrete_floor` のPコン4点 `((3,3),(3,12),(12,3),(12,12))` を凹み核（`V=42.0–50.0%`、母材比 `ΔV ≥ 16.0%`）＋4近傍ベベル陰影（上・左影 `V=60.5–65.5%`、下・右縁 `V=67.0–72.0%`）へ連動調整する。剥離RC 3段階および無筋・中空欠損6種は低彩度コンクリート破断面（`V=57.5–66.5%`）を軽度→中度→重度で段階化し、がれき・旧互換RCも同系明度へ揃える。さらに `reinforced_concrete_fence`（鉄筋コンクリートの柵のみ、無筋 `concrete_fence` は母材明度統一のみ）は専用UVモデル（`post` / `side` / `inventory`）で横木（レール）のPコンを置かず、縦柱の4側面に上下レールと同じ高さ（`y=13..14` / `y=7..8`）で1つずつ、および縦柱の上面・下面（`4×4 px`）に中央Pコンを描画する（#259改訂）。
- 剥落系4系統×3段階＝12種の6方向モデル（72モデル）では、剥がれていない外殻残り面（`plane ∈ {0, 16}` 非鉄筋面）へ `#surface`（対応する `cracked_*`）、凹み内部の破断面（`0 < plane < 16` 非鉄筋面）へ `#all`、露出鉄筋面へ `#rebar` を割り当てる（要素数・`quad_bound` 不変）。

## 鉄筋かごの新旧対応と4段階化（#170・#186・#190・#202）

Issueの4仮IDをそのまま採用し、#202で露出鉄筋かごを4段階（`exposed` / `corroded` / `thinned` / `broken`）へ拡張する。mesh接尾辞は旧平面形状と区別でき、既存の材質・損傷接頭辞を維持するため。旧4IDの見た目モデル・空文脈形状・登録・水平facing・保存・自身回収は変更せず、新規一覧/003制作から除外する。選択枠線とエンティティ衝突は対象廃墟ブロック（旧4IDを含む計53種）でフルブロック（`Shapes.block()`）に統一する（#190・#202）。

| 旧ID | 新ID | 英名 / 日名 | box上限 | `mass_kg` | ツルハシ回収 |
|---|---|---|---:|---:|---|
| exposed_rebar | exposed_rebar_mesh | Exposed Rebar Cage / 露出鉄筋かご | 12 | 0.45 | `steel_scrap` 3個 |
| corroded_exposed_rebar | corroded_rebar_mesh | Corroded Rebar Cage / 腐食した露出鉄筋かご | 12 | 0.4 | `steel_scrap` 2〜3個 |
| — | thinned_rebar_mesh | Section-Loss Rebar Cage / 断面が痩せた露出鉄筋かご | 16 | 0.3 | `steel_scrap` 2個 |
| — | broken_rebar_mesh | Broken Rebar Cage / 破断した露出鉄筋かご | 14 | 0.15 | `steel_scrap` 1個 |
| spalled_reinforced_concrete | spalled_reinforced_concrete_mesh | Spalled Reinforced Concrete Cage / 鉄筋が一部露出した剥離RC | 28 | 0.75 | `concrete_rubble` 2個＋`steel_scrap` 50% |
| severely_spalled_reinforced_concrete | severely_spalled_reinforced_concrete_mesh | Severely Spalled Reinforced Concrete Cage / 鉄筋かごが露出した重度剥離RC | 28 | 0.5 | `concrete_rubble` 1個＋`steel_scrap` 1個 |

露出鉄筋かご4段階は硬さ2.0、pickaxe適性、6方向facing、`cutout`・`noOcclusion()`。`exposed`・`corroded` は各軸2×2本の完全井桁（太さ2px、横断座標3〜5/11〜13px、12box、quad上限168）、`thinned` は奥側 `z=11..16` の2px断面を保ちつつ露出側 `z=0..11` を1×2px/1×1pxへ細径化（16box、quad上限180）、`broken` は露出側 `z=0..6` で複数鉄筋が破断・欠落し奥側格子と不揃いな破断端筋が残る非対称形状（14box以内、quad上限168）。体積は `V_1 = V_2 > V_3 > V_4` を満たす。剥離RCは軽度（母材16box・露出鉄筋0、`lightly_spalled_reinforced_concrete_mesh`）・中度・重度（母材16box＋鉄筋12box、28box）の3段階とし、#193の段階質量（0.9 / 0.75 / 0.5 kg）と母材がれき＋`steel_scrap`の直接回収を適用する。格子セルは制作側で4段階合計1棟原則64個以内とし、既存earth_002の原稿・NBT・索引・署名は変更しない。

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
