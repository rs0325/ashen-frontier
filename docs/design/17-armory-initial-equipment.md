# 作業衣類・初期防護装備の設計（確定）

状態：**確定**。承認日：2026-12-11（作業衣類・初期防護装備提案パッケージ Q1〜Q5すべて推奨案で承認）。

## 1. 目的と対象範囲

`core` に先行登録済みの作業衣類遺物（`work_jacket`・`work_boots`・`protective_gloves`）に機能を付与するとともに、Tier 0 の植物繊維から自製・修理できる初期作業衣類・防護具11種を新設モジュール `modules/armory` に実装し、[設計14](14-m3-climate-survival.md)の生理・曝露・感染・気絶モデルへ接続する。

1. **M3生理・曝露・感染モデルへの対策手段**: 寒冷・風・雨濡れ・直達日射（`#124`）、気象粉じん・採掘粉じんと鉛・Cs-137微粒子吸入（`#126`）、創傷汚染・感染動物の咬傷・汚染生肉の手接触感染（`#127`・`#130`）に対し、労働衛生・被服人間工学（ISO 9920、OSHA APF、EN防護具規格）に基づく対策装備を提供する。
2. **探索の近道とTier 0完全自給の両立**: 廃墟から回収する旧文明の作業衣類や `filter_cartridge`・`seal_ring`・`insulation_scrap` を強力な近道としつつ、有限遺物が一切手に入らなくても再生産可能な植物繊維（`plant_fiber` / `flax_crop`）だけで全5部位の防寒・防水・防じん・接触防護を100%自製・補修できるようにする。

### 既存基盤の再利用と外部Mod不採用

- **外部アクセサリMod（Curios API / Accessories 等）は不採用**: [設計02](02-architecture.md)の閉じた技術体系（許可リスト外Mod非導入・外部ケイパビリティ/共通タグ非公開）に従い導入しない。またバニラ4防具枠のみに縮退して手袋を脚やオフハンドと排他にする案も不採用とする。
- **採用する既存基盤**:
  1. バニラ標準4防具スロット（`EquipmentSlot.HEAD / CHEST / LEGS / FEET`）＋ `Equipable`（着脱操作、三人称 `HumanoidArmorLayer` 描画、`ExposureSources` 監視、`BelongingsEntity` 遺留品回収をそのまま利用）。
  2. NeoForge `AttachmentType`（`TerminalAttachments` と同方式）による手部位 `HANDS` 1枠の追加（`InventoryScreen` へのMixin改変を行わずJEI/EMIとの画面競合を防ぐ）。
  3. `ItemProperties.WEAR`（`value`, `maximum`、刻み `1.0`：[設計06](06-items-and-physics.md)の摩耗劣化・上限低下修理・非消滅を統一表現）。
  4. 台石 `KnappingSurfaceEntity`（4入力対応済み）＋ `CommonRecipe`（`ashen_frontier:fiberworking`：切削工具保持・摩耗、研究条件、JEI/EMI表示、`loss_kg` 物質収支を再利用）。

### モジュール責務と依存

- `core`: `EquipmentProfile` データマップ（`ashen_frontier:equipment`）、`HANDS` Attachment（`ashen_frontier_core:hand_equipment`）、手持ち右クリック着脱と着脱通知パケット、既存遺物ID所有と質量適正化。
- `primitive`（`→ core`）: 既存の `fiber_cloth`, `cordage`, `tinder`, `knapping_surface` を提供（`armory` への逆依存なし）。
- `armory`（`→ core, primitive`、M6で `metallurgy` を追加）: 自製衣類・防護具11種の登録、台石/2×2製法・補修・カートリッジ交換・廃衣類解体、研究 `t0/protective_clothing`、アイコン・着用テクスチャ。
- `survival`（`→ core, climate, world`）: `core` の `EquipmentProfile` と5部位スロット状態のみを参照し、体温・濡れ・粉じん・創傷・感染・気絶へ接続する（`armory` へ直接依存しない）。

---

## 2. 装備5部位とスロット・気絶・線源監視規約

| 部位ID | 対応スロット・保存先 | 主な装着対象 | 着脱操作 |
|---|---|---|---|
| `HEAD`（頭・顔面） | バニラ `EquipmentSlot.HEAD` | 防じんマスク、カートリッジマスク、編み笠、防寒頭巾 | インベントリ防具枠 / 手持ち右クリック |
| `CHEST`（胴・外衣） | バニラ `EquipmentSlot.CHEST` | `work_jacket`、繊維の上衣、雨蓑、中綿入り防寒衣 | インベントリ防具枠 / 手持ち右クリック |
| `LEGS`（脚） | バニラ `EquipmentSlot.LEGS` | 繊維の作業ズボン、中綿入り防寒ズボン | インベントリ防具枠 / 手持ち右クリック |
| `FEET`（足・靴） | バニラ `EquipmentSlot.FEET` | `work_boots`、繊維の編み靴 | インベントリ防具枠 / 手持ち右クリック |
| `HANDS`（手・手袋） | `core` Attachment `ashen_frontier_core:hand_equipment`（1スタック） | `protective_gloves`、繊維の手袋 | 手袋を手持ち右クリックで即装着・交換、または個人端末 `equipment` タブの着脱ボタン |

- **バニラ防具・他Mod品の非共有**: バニラ防具（革〜ネザライト・亀の甲羅・エリトラ・盾）は引き続きレシピ無効・ルート除外を維持し、コマンド等で装着されても `ashen_frontier:equipment` データマップを持たないアイテムは**断熱・防水・防じん・創傷/感染軽減をすべて `0`** として扱う。`c:armors` 等の共通タグは付与しない。
- **気絶（`#128`）と放射線源監視（`#126`）**: 第1期の作業衣類・初期防護具は「失わない装備（宇宙服等）」の対象外とし、気絶時はバニラ4防具枠と `HANDS` Attachment の計5部位すべてを `BelongingsEntity`（遺留品）へ一体格納して空にする。また `#126` の携帯放射線源監視（`ExposureSources` / `RadiationField`）に `HANDS` 枠を追加し、汚染・放射性物質が付着した手袋の線源評価漏れを防ぐ。

---

## 3. 生理・物理モデルとの接続仕様（SI単位）

### 3.1 体温・断熱（$\Delta R_{\mathrm{cl}}$ / `clo`）・水蒸気透過（$i_m$）・日射遮蔽（`#124` 接続）

- **常着ベースラインの維持**: 未装備状態のプレイヤーは `#124` 確定の常着（気絶でも失わない基本服）として **$R_{\mathrm{cl,base}} = 0.155\,\mathrm{m^2\cdot K/W}$（`1.00 clo`）**、透湿指数 $i_{m,\mathrm{base}} = 0.45$ を維持し、睡眠中のみ寝具加算 $+\Delta R_{\mathrm{bed}} = 0.155\,\mathrm{m^2\cdot K/W}$（`+1.00 clo`）を加える（未装備ベースを `0.50 clo` へ引き下げる代替案は不採用）。
- **外衣・防護具の直列熱抵抗加算（ISO 9920 近似）**:
  装着中の各部位 $i$ の摩耗性能係数 $k_{\mathrm{wear},i} \in \{1.0, 0.5, 0.0\}$（3.5節）を掛けた有効熱抵抗加算 $\Delta R_{\mathrm{cl},i} = k_{\mathrm{wear},i} \cdot \Delta R_{\mathrm{cl},i,0}\,[\mathrm{m^2\cdot K/W}]$ を合算する（睡眠中の寝具込み全身合計上限は $0.5425\,\mathrm{m^2\cdot K/W} = 3.50\,\mathrm{clo}$ でクランプ）：
  $$R_{\mathrm{cl,dry}} = R_{\mathrm{cl,base}} + \sum_i \Delta R_{\mathrm{cl},i} + (\text{睡眠中のみ } 0.155)$$
  $$\mathrm{clo}_{\mathrm{eff}} = \frac{R_{\mathrm{cl,dry}}}{0.155}, \qquad f_{\mathrm{cl}} = 1 + 0.15\,\mathrm{clo}_{\mathrm{eff}}$$
  濡れ補正・風補正は `#124` 確定式をそのまま適用する：
  $$R_{\mathrm{cl}} = R_{\mathrm{cl,dry}} \cdot \max(0.35,\, 1 - 0.65\,w) \cdot \max\!\left(0.5,\, \frac{1}{1 + 0.15\max(v - 0.1,\, 0)}\right)$$
- **水蒸気透過抵抗（蒸れ・暑熱トレードオフ）**:
  各層の水蒸気透過指数 $i_{m,i} \in (0, 0.45]$ に対し、熱抵抗重み付き直列和から実効透湿指数 $i_{m,\mathrm{eff}}$ を求める：
  $$\frac{R_{\mathrm{cl,dry}}}{i_{m,\mathrm{eff}}} = \frac{R_{\mathrm{cl,base}}}{0.45} + \sum_i \frac{\Delta R_{\mathrm{cl},i}}{i_{m,i}} + (\text{睡眠中のみ } \frac{0.155}{0.45})$$
  `#124` の最大蒸発放熱式 `Emax` の衣服水蒸気抵抗項 $R_{\mathrm{cl}} / (\mathrm{LR}\times 0.45)$ を $R_{\mathrm{cl}} / (\mathrm{LR}\times i_{m,\mathrm{eff}})$ に置き換える（全装備が $i_m = 0.45$ なら従来式と完全一致し、雨蓑など低透湿装備 $i_m = 0.25$ 着用時は高温多湿・重作業での発汗蒸発上限が低下する）。
- **日射遮蔽**: 頭部装備の日射透過係数 $s_{\mathrm{solar}} \in [0.70, 1.00]$ を `#124` の直達日射吸収 $Q_{\mathrm{solar}} = 0.7 \times 0.25 A I \cdot s_{\mathrm{solar}}$ に乗算する（`fiber_hat` 着用時は健全時 $s_{\mathrm{solar}} = 0.70$＝直達日射 `-30%`、損耗時 $0.85$）。
- **熱収支基準（`-10°C = 263.15 K`、風速 `5.0 m/s`）**: 未装備（`1.00 clo`）では乾性放熱が約 `565 W` となりふるえ上限（`4.0 MET = 419 W`）を超えるが、防寒フル装備（合計 `2.40 clo`、$R_{\mathrm{cl,dry}} = 0.372\,\mathrm{m^2\cdot K/W}$）では乾性放熱が約 `260 W` まで半減し、屋外歩行・作業で深部体温 `36.8°C` を維持できる。

### 3.2 防水・雨濡れ軽減（`#124` 接続）

- 各部位の有効雨濡れ軽減率 $\eta_{\mathrm{rain}} = \min(0.85,\, \sum_i k_{\mathrm{wear},i}\cdot \eta_{\mathrm{rain},i,0})$ を `#124` の降雨濡れ加算へ適用する：
  $$\Delta w_{\mathrm{rain}} = \Delta P_{\mathrm{rain}}\,[\mathrm{kg/m^2}] \times (1 - \eta_{\mathrm{rain}})$$
- 水中没水時（`submerged == true`）は軽減せず従来どおり即座に $w = 1.0$ とする。非降雨時の自然乾燥速度（`30 REAL分` で `-1.0`）は変更しない。

### 3.3 粉じん・微粒子吸入軽減とガス・放射線の物理境界（`#126` 接続）

- 頭部（`HEAD`）の有効粉じん遮断率 $\eta_{\mathrm{dust}} = k_{\mathrm{wear,HEAD}} \cdot \eta_{\mathrm{dust,0}} \in [0, 0.90]$ から**透過率 $P_{\mathrm{dust}} = 1 - \eta_{\mathrm{dust}}$** を定め、`#126` `Exposure.advance` の以下2経路に同じ $P_{\mathrm{dust}}$ を乗算する：
  1. **呼吸器粉じん負荷 $u_{\mathrm{dust}}$ の実効PM10濃度**:
     $$c_{\mathrm{PM10,eff}} = P_{\mathrm{dust}} \times 0.25 \times \left(c_{\mathrm{weather}}\cdot (\text{indoor} ? 0.2 : 1.0) + c_{\mathrm{pulse}}\right)$$
  2. **採掘粉じん由来の汚染物質・放射性微粒子の吸入体積（`inhaledLead`, `inhaledPcb`, `inhaledBq`）**:
     $$V_{\mathrm{inhaled,eff}} = P_{\mathrm{dust}} \times \dot{V}_{\mathrm{vent}}(\text{activity}) \times 0.25$$
     これにより汚染土採掘時の鉛吸入負荷および Cs-137 吸入預託実効線量（$E_{50}$）も 40%（布マスク）〜90%（カートリッジ式）低減される。
- **ガス・酸欠・外部ガンマ線に対する厳密な非防護（$\eta = 0$）**:
  - **一酸化炭素（`CO`）・二酸化炭素（`CO2`）・低酸素（`pO2 < 16 kPa`）**: 織布および粒子用フィルターでは気体分子を除去できず酸素も供給できないため、**軽減率は厳密に `0%`** とする（CO/CO₂緩和を付ける代替案は不採用）。
  - **外部ガンマ線（点線源・汚染床照射）**: Cs-137（662 keV）ガンマ線は布・ゴムでは減弱しないため、**外部線量率の軽減は厳密に `0%`** とする。

### 3.4 創傷・軽落下軽減と感染バリア（`#124`・`#127`・`#130` 接続）

- **物理接触・近接裂傷ダメージ軽減（$\eta_{\mathrm{cut}}$）**:
  動物攻撃（`#130`）・近接物理攻撃・棘等の接触物理ダメージ（環境・生理ダメージ・窒息・溺水・落下・毒・放射線等を除く）に対し、全身合計 $\eta_{\mathrm{cut}} = \min(0.45,\, \sum_i k_{\mathrm{wear},i}\cdot \eta_{\mathrm{cut},i,0})$ で被弾HPを軽減する：
  $$\Delta\mathrm{HP}_{\mathrm{after}} = \Delta\mathrm{HP}_{\mathrm{raw}} \times (1 - \eta_{\mathrm{cut}})$$
  `#124` の負傷加算（$\Delta I = 5\cdot \Delta\mathrm{HP}_{\mathrm{after}}$）と `#127` の創傷感染トリガー（$\Delta\mathrm{HP}_{\mathrm{after}} \ge 2.0$）は軽減後の実ダメージを参照する。
- **靴（`FEET`）による軽落下衝撃軽減**:
  落下ダメージ発生時のみ、有効な靴の軽減率 $\eta_{\mathrm{fall}}$（`fiber_boots`: `10%`・上限 `1.0 HP`、`work_boots`: `20%`・上限 `2.0 HP`）を差し引く。
- **感染抽選確率へのバリア補正**:
  1. **創傷由来感染（`wound_infection`）**: 全身被覆バリア $\eta_{\mathrm{barrier}} = \min(0.50,\, \sum_i k_{\mathrm{wear},i}\cdot \eta_{\mathrm{barrier},i,0})$ により $p = p_0 (1 - \eta_{\mathrm{barrier}})$。
  2. **感染動物の咬傷（`zoonotic_bite_infection` 近接命中）**: 貫通抑制 $\eta_{\mathrm{bite}} = \min(0.45,\, \sum_i k_{\mathrm{wear},i}\cdot \eta_{\mathrm{bite},i,0})$ により $p = p_0 (1 - \eta_{\mathrm{bite}})$。
  3. **汚染生肉等の手接触（`zoonotic_bite_infection` 回収・接触）**: `HANDS` 手袋の接触軽減率 $\eta_{\mathrm{hand}} = k_{\mathrm{wear,HANDS}} \cdot \eta_{\mathrm{hand},0}$（`fiber_gloves`: `0.60`、`protective_gloves`: `0.90`）により、素手接触確率 $p_0 = 0.15$ を `0.06` / `0.015` へ低減する。

### 3.5 摩耗（`ItemProperties.WEAR`）・劣化段階・修理規則

- **性能係数 $k_{\mathrm{wear}}$（3段階・破損時非消滅）**:
  - `wear.value() / wear.maximum() < 0.75`（健全）: **$k_{\mathrm{wear}} = 1.0$（性能100%）**
  - `0.75 <= ratio < 1.00`（損耗予告）: **$k_{\mathrm{wear}} = 0.5$（性能50%）**
  - `wear.value() >= wear.maximum()`（破断・寿命到達）: **$k_{\mathrm{wear}} = 0.0$（追加性能0%、アイテムは消滅せず保持）**
- **イベント駆動の摩耗進行トリガー（毎tick減算なし・平常屋内生活での摩耗ゼロ）**:
  1. **物理被弾（装着中の対象部位）**: 物理裂傷軽減発動1回につき `+1.0`（$\Delta\mathrm{HP}_{\mathrm{raw}} \ge 4.0$ の強打時は `+2.0`）。
  2. **手袋（`HANDS`）**: ブロック採掘成功1回につき `+1.0`、台石・手作業設備の加工完了1回につき `+1.0`、汚染物の手接触防護1回につき `+1.0`。
  3. **防じんマスク類（`HEAD` で $\eta_{\mathrm{dust}} > 0$）**: 発じん対象ブロック（`#126` `miningTarget`）の採掘成功1回につき `+1.0`、または実効前PM10濃度 $> 45\,\mu\mathrm{g/m^3}$ 環境での滞在累積 **`60 REAL秒` ごと** に `+1.0`。
  4. **靴（`FEET`）**: 軽落下軽減発動時に `+1.0`、および水平移動累積 **`250 m` ごと** に `+1.0`。
  5. **外衣（`CHEST` / `LEGS`）の荒天摩耗**: 風速 `>= 10 m/s` の暴風・砂嵐・吹雪での屋外露出累積 **`180 REAL秒` ごと** に `+1.0`。
- **上限低下修理（[設計06](06-items-and-physics.md)準拠）**:
  - 所持品2×2補修レシピ（乾燥素材のみ）で `wear.value` を `0` に回復し、`wear.maximum` を **初期最大値 $M_0$ の `10%`（整数丸め、最低 `1`）減算** する。下限は **$M_{\min} = \mathrm{round}(0.30\,M_0)$** で止める。
  - 下限到達後の自製衣類は台石で `tinder` へ解体可能。遺物衣類は下限到達後も消滅せず短い整備間隔で補修継続できる。
  - `cartridge_respirator` は布補修の対象外とし、新品 `filter_cartridge` 1個との2×2交換で上限低下なく `0 / 240` へ復帰する。

### 3.6 質量（kg）の扱い

[設計06](06-items-and-physics.md)に従い、所持・着用アイテムの質量（kg）による移動速度低下や採掘速度ペナルティは設けない。夏季・赤道域・稼働炉近傍での重防寒着や低透湿雨具の不利益は、3.1節の熱収支・蒸発制限による発汗・暑熱上昇として物理的に表現する。

### 3.7 現実の出典と簡略化

- [ISO 9920:2007 Ergonomics of the thermal environment](https://www.iso.org/standard/39257.html) / [ASHRAE Standard 55-2020 & Handbook—Fundamentals Ch.9](https://www.ashrae.org/technical-resources/bookstore/standard-55-thermal-environmental-conditions-for-human-occupancy)：$1\,\mathrm{clo} = 0.155\,\mathrm{m^2\cdot K/W}$、単体衣類断熱値の加算、透湿指数 $i_m$（織布 `0.38〜0.45`、撥水被覆衣 `0.15〜0.28`）の根拠。部位別の局所皮膚温は分けず全身2節点へ集約した。
- [OSHA 29 CFR 1910.134 Respiratory Protection (Table 1: Assigned Protection Factors)](https://www.osha.gov/laws-regs/regulations/standardnumber/1910/1910.134) / [NIOSH Pocket Guide: Carbon Monoxide](https://www.cdc.gov/niosh/npg/npgd0105.html)：半面形ろ過式防じんマスクの $\mathrm{APF} = 10$（$\eta_{\mathrm{dust}} = 0.90$）、および粒子用フィルターが一酸化炭素・酸欠に無効である根拠。
- [Rengasamy, S. et al. (2010), Ann. Occup. Hyg. 54(7):789–798](https://doi.org/10.1093/annhyg/meq044)：織布マスクの部分捕集（代表値 $\eta_{\mathrm{dust}} = 0.40$）の根拠。
- [EN ISO 13688 / EN 388 / EN ISO 20345](https://osha.europa.eu/en/themes/dangerous-substances/personal-protective-equipment)：作業衣・保護手袋・作業靴による切創・軽衝撃・接触汚染バリアの根拠。

---

## 4. 装備アイテム一覧・物質収支レシピ・研究

### 4.1 装備アイテム一覧と性能表（全14種：既存 `core` 3種 ＋ 新規 `armory` 11種）

全品 `stacksTo(1)`、名前空間 `ashen_frontier:`、クリエイティブタブ `tools`（既存工具群の直後に部位順で整列）。

| 登録ID（`ashen_frontier:`） | 日英名 | 所有 | 部位 | 質量 (kg) | 断熱加算 $\Delta R_{\mathrm{cl}}$ ($\mathrm{m^2\cdot K/W}$ / `clo`) | 透湿 $i_m$ | 雨濡れ軽減 $\eta_{\mathrm{rain}}$ | 粉じん軽減 $\eta_{\mathrm{dust}}$ | 裂傷軽減 $\eta_{\mathrm{cut}}$ | 特殊効果（日射・落下・感染バリア） | 初期摩耗上限 $M_0$（下限 $M_{\min}$） |
|---|---|---|---|---:|---:|---:|---:|---:|---:|---|---:|
| `work_jacket`（既存） | 作業上着 / Work Jacket | `core` | `CHEST` | `1.00` | `+0.06200` (`+0.40`) | `0.40` | `0.45` | `0` | `0.18` | 創傷バリア `0.25`、咬傷 `-20%` | `200` (`60`) |
| `work_boots`（既存） | 作業靴 / Work Boots | `core` | `FEET` | `1.00` | `+0.01550` (`+0.10`) | `0.35` | `0.15` | `0` | `0.08` | 落下 `-20%` (上限 `2.0 HP`)、創傷 `0.10`、咬傷 `-10%` | `360` (`108`) |
| `protective_gloves`（既存） | 保護手袋 / Protective Gloves | `core` | `HANDS` | `0.25` | `+0.00775` (`+0.05`) | `0.35` | `0` | `0` | `0.06` | 手接触感染 `-90%`、咬傷 `-10%` | `240` (`72`) |
| `cloth_dust_mask` | 布製防じんマスク / Cloth Dust Mask | `armory` | `HEAD` | `0.20` | `+0.00310` (`+0.02`) | `0.45` | `0` | `0.40` | `0.01` | ガス・酸欠・外部ガンマ線 `0%`（警告表示） | `64` (`19`) |
| `cartridge_respirator` | カートリッジ式防じんマスク / Cartridge Respirator | `armory` | `HEAD` | `0.55` | `+0.00465` (`+0.03`) | `0.40` | `0.05` | `0.90` | `0.03` | APF=10相当。ガス・酸欠・外部ガンマ線 `0%` | `240`（交換復帰） |
| `fiber_hat` | 編み笠 / Woven Fiber Hat | `armory` | `HEAD` | `0.40` | `+0.00775` (`+0.05`) | `0.45` | `0.15` | `0` | `0.02` | 直達日射吸収 `-30%`（$s_{\mathrm{solar}} = 0.70$） | `80` (`24`) |
| `padded_hood` | 中綿入り防寒頭巾 / Padded Hood | `armory` | `HEAD` | `0.60` | `+0.02325` (`+0.15`) | `0.40` | `0.15` | `0.15` | `0.04` | 口元覆いによる簡易防じん `15%` | `96` (`29`) |
| `fiber_tunic` | 繊維の上衣 / Fiber Tunic | `armory` | `CHEST` | `0.80` | `+0.03875` (`+0.25`) | `0.45` | `0.15` | `0` | `0.10` | 創傷バリア `0.15`、咬傷 `-10%` | `96` (`29`) |
| `fiber_rain_cape` | 繊維の雨蓑 / Woven Rain Cape | `armory` | `CHEST` | `1.60` | `+0.02325` (`+0.15`) | `0.25` | `0.65` | `0` | `0.05` | 高撥水・低透湿（高温重作業時は蒸れる） | `80` (`24`) |
| `padded_work_coat` | 中綿入り防寒衣 / Padded Work Coat | `armory` | `CHEST` | `1.90` | `+0.10075` (`+0.65`) | `0.38` | `0.25` | `0` | `0.14` | 創傷バリア `0.20`、咬傷 `-15%` | `120` (`36`) |
| `fiber_trousers` | 繊維の作業ズボン / Fiber Trousers | `armory` | `LEGS` | `0.80` | `+0.03875` (`+0.25`) | `0.45` | `0.10` | `0` | `0.08` | 創傷バリア `0.15`、咬傷 `-10%` | `96` (`29`) |
| `padded_trousers` | 中綿入り防寒ズボン / Padded Trousers | `armory` | `LEGS` | `1.90` | `+0.06975` (`+0.45`) | `0.38` | `0.20` | `0` | `0.11` | 創傷バリア `0.20`、咬傷 `-12%` | `120` (`36`) |
| `fiber_boots` | 繊維の編み靴 / Woven Fiber Boots | `armory` | `FEET` | `0.80` | `+0.00930` (`+0.06`) | `0.45` | `0.05` | `0` | `0.04` | 落下 `-10%` (上限 `1.0 HP`)、創傷 `0.05`、咬傷 `-5%` | `120` (`36`) |
| `fiber_gloves` | 繊維の手袋 / Woven Fiber Gloves | `armory` | `HANDS` | `0.30` | `+0.00465` (`+0.03`) | `0.45` | `0` | `0` | `0.03` | 手接触感染 `-60%`、咬傷 `-5%` | `96` (`29`) |

- **既存 `core` 遺物素材の質量適正化（登録ID不変）**: `relics.json` の暫定 `1.0 kg` のうち、`protective_gloves` を `0.25 kg`、`filter_cartridge` を `0.20 kg`、`seal_ring` を `0.05 kg` へ更新する（`work_jacket`, `work_boots`, `salvaged_cloth`, `insulation_scrap` の `1.0 kg` は維持）。

### 4.2 製法・修理・物質収支表（乾燥素材 `moisture_kg == 0` 必須）

台石加工はすべて `type: "ashen_frontier:fiberworking"`（設備 `knapping_surface`、触媒工具 `stone_flake` または `biface` `tool_wear: 1`）を使用する。`salvaged_cloth`（`1.00 kg`）代替レシピでは `0.10 kg` 差を `loss_kg` に計上して出力質量を一致させる。

| 完成品 / 操作 | 方式・時間 | 前提研究 | 入力（質量合計） | 出力 ＋ 明示損失 `loss_kg` |
|---|---|---|---|---|
| `cloth_dust_mask` ×4 | 台石（15実秒） | **なし**（初日可） | `fiber_cloth` ×1 (`0.90`) ＋ `cordage` ×1 (`0.10`) ＝ `1.00 kg` | マスク `0.20 kg` ×4 ＋ `tinder` `0.10 kg` ×1 ＋ `loss_kg: 0.10` |
| `fiber_gloves` ×1 | 台石（15実秒） | **なし**（初日可） | `cordage` ×4 ＝ `0.40 kg` | 手袋 `0.30 kg` ×1 ＋ `loss_kg: 0.10` |
| `fiber_hat` ×1 | 台石（20実秒） | `t0/fiberworking` | `cordage` ×5 ＝ `0.50 kg` | 編み笠 `0.40 kg` ×1 ＋ `loss_kg: 0.10` |
| `fiber_tunic` ×1 | 台石（25実秒） | `t0/fiberworking` | `fiber_cloth` ×1 (`0.90`) ＋ `cordage` ×1 (`0.10`) ＝ `1.00 kg` | 上衣 `0.80 kg` ×1 ＋ `tinder` `0.10 kg` ×1 ＋ `loss_kg: 0.10` |
| `fiber_trousers` ×1 | 台石（25実秒） | `t0/fiberworking` | `fiber_cloth` ×1 (`0.90`) ＋ `cordage` ×2 (`0.20`) ＝ `1.10 kg` | ズボン `0.80 kg` ×1 ＋ `tinder` `0.10 kg` ×2 ＋ `loss_kg: 0.10` |
| `fiber_boots` ×1 | 台石（25実秒） | `t0/fiberworking` | `cordage` ×9 ＝ `0.90 kg` | 編み靴 `0.80 kg` ×1 ＋ `loss_kg: 0.10` |
| `fiber_rain_cape` ×1 | 台石（30実秒） | `t0/fiberworking` | `plant_fiber` ×2 (`2.00`) ＝ `2.00 kg` | 雨蓑 `1.60 kg` ×1 ＋ `tinder` `0.10 kg` ×2 ＋ `loss_kg: 0.20` |
| `padded_hood` ×1 | 台石（30実秒） | `t0/protective_clothing` | `fiber_cloth` ×1 (`0.90`) ＋ `tinder` ×1 (`0.10`) ＋ `cordage` ×1 (`0.10`) ＝ `1.10 kg` | 防寒頭巾 `0.60 kg` ×1 ＋ `tinder` `0.10 kg` ×3 ＋ `loss_kg: 0.20` |
| `padded_work_coat` ×1 | 台石（40実秒） | `t0/protective_clothing` | `fiber_tunic` ×1 (`0.80`) ＋ `fiber_cloth` ×1 (`0.90`, `insulation_scrap` 代替可) ＋ `tinder` ×2 (`0.20`) ＋ `cordage` ×2 (`0.20`) ＝ `2.10 kg` | 防寒衣 `1.90 kg` ×1 ＋ `loss_kg: 0.20`（`insulation_scrap` 時は `loss_kg: 0.30`） |
| `padded_trousers` ×1 | 台石（40実秒） | `t0/protective_clothing` | `fiber_trousers` ×1 (`0.80`) ＋ `fiber_cloth` ×1 (`0.90`, `insulation_scrap` 代替可) ＋ `tinder` ×2 (`0.20`) ＋ `cordage` ×2 (`0.20`) ＝ `2.10 kg` | 防寒ズボン `1.90 kg` ×1 ＋ `loss_kg: 0.20`（`insulation_scrap` 時は `loss_kg: 0.30`） |
| `cartridge_respirator` ×1 | 2×2組立（即時） | `t0/fiberworking` | `cloth_dust_mask` (`0.20`) ＋ `filter_cartridge` (`0.20`) ＋ `seal_ring` (`0.05`) ＋ `cordage` (`0.10`) ＝ `0.55 kg` | カートリッジ式マスク `0.55 kg`（`wear = 0 / 240`） |
| カートリッジ交換 | 2×2組立（即時） | なし | 使用済み `cartridge_respirator` ＋ 新品 `filter_cartridge` ×1 | `cartridge_respirator`（`wear = 0 / 240`） |
| 衣類補修（軽量 `<0.7 kg`） | 2×2組立（即時） | なし | 摩耗した軽量装備（頭・手） ＋ `cordage` ×2 (`0.20 kg`) | `wear = 0`、`maximum` を `-10% M_0`（下限 `30% M_0`） |
| 衣類補修（標準 `>=0.7 kg`） | 2×2組立（即時） | なし | 摩耗した胴・脚・足装備（遺物含む） ＋ `fiber_cloth` または `salvaged_cloth` ×1 ＋ `cordage` ×1 | `wear = 0`、`maximum` を `-10% M_0`（下限 `30% M_0`） |
| 廃衣類解体（自製衣類のみ） | 台石（10実秒） | なし | 不要になった自製繊維衣類（質量 $m\,\mathrm{kg}$） | `tinder`（`0.10 kg`）× $\lfloor 5m \rfloor$ 個 ＋ 残り端材損失 |

### 4.3 新規研究 `t0/protective_clothing`（防寒・防護縫製 / Protective Clothing）

- **前提**: `t0/fiberworking`
- **達成条件**: `fiber_cloth` の製造実績 ＋ 基本衣類（`fiber_tunic` / `fiber_trousers` / `fiber_boots` / `fiber_rain_cape` のいずれか1点）の製造実績
- **解放対象**: 中綿入り防寒3種（`padded_hood`, `padded_work_coat`, `padded_trousers`）

---

## 5. 表示・個人端末・外観アセット仕様

1. **ツールチップ表示（`en_us` / `ja_jp` 同時用意）**:
   - 装着部位、単位質量 `kg`、現在摩耗 `wear / maximum` と劣化段階（75%以上で黄色「損耗（性能50%）」、100%で赤色「破断（性能0%・要修理）」）、公称防護値（保温加算 `+<clo> clo (+<R> m²·K/W)`、雨濡れ軽減 `%`、日射遮蔽 `%`、粉じん吸入軽減 `%`、裂傷・手接触軽減 `%`）。
   - `cloth_dust_mask` と `cartridge_respirator` には、**「一酸化炭素・二酸化炭素・酸素不足・外部放射線には無効」** を警告色で常時表示する。
2. **個人端末（`TerminalScreen`）の `equipment` タブ**:
   - `TerminalScreen` の共通タブバー（[設計05](05-player.md)のレスポンシブ大画面枠と拡張可能タブ登録構造、`status`・`research`・`guide`・`equipment`・`modules`）に **`equipment`** タブを追加する（#270の大画面化適用前は300 px枠4タブでも崩れない構成とし、#270合流時は共通タブ登録へ統合する）。
   - 5部位（頭・胴・脚・足・手）の装着品名・摩耗状態を一覧表示し、`HANDS` 枠にはサーバー権威パケット（`HandEquipmentAction`）による「装着／取り外し」ボタンを設ける。
   - 下部に全身合計サマリ（合計 `clo` / `m²·K/W`、雨濡れによる実効保温低下注意、雨濡れ・粉じん・裂傷・手接触感染軽減率、非防護項目）を表示する。未測定の体温 `K` や線量 `Sv` は表示しない。
3. **アイコン・着用外観**:
   - 既存の `work_jacket`・`work_boots`・`protective_gloves` は `#235` で確定済みの16pxアイコンを維持する。
   - `armory` 新規11種は `#234` の `tools/item_templates/` 共有テンプレートを用いて `tools/armory-assets/generate.py` で決定的に生成し、パレット・輪郭テストを課す。
   - 頭・胴・脚・足の4部位にバニラ標準2レイヤー防具テクスチャ（`textures/models/armor/`）を用意し、マルチプレイで他者のマスク・作業着・防寒着の着用を視認できるようにする。

---

## 6. 詰み防止・性能・検証計画

### 6.1 詰み防止
- 有限遺物がゼロでも植物繊維と亜麻（`#111` `flax_crop`）から全5部位と補修材を無制限に再生産できる。
- `cloth_dust_mask` と `fiber_gloves` は研究不要で初日から製作でき、研究 `t0/protective_clothing` も通常の布・基本衣類製作だけで解放される（循環ロックなし）。
- 摩耗100%で装備が消滅せず、気絶で装備が `BelongingsEntity` に残っても常着 `1.00 clo` とシェルター復帰により連続凍死ループを起こさない。

### 6.2 性能と無効化手段
- **毎tickインベントリ走査ゼロ**: 5部位の合計防護値スナップショット `EquipmentProtection` は `LivingEquipmentChangeEvent`、`HANDS` 着脱、摩耗段階境界（75% / 100%）通過、ログイン・リスポーン時のみ再計算して `SurvivalRuntime` にキャッシュする。装備変更tickでは生理 `SPAN` 区間を分割し、過去区間への遡及を防ぐ。
- **O(1) 区間評価**: 1実秒ごとの `Physiology.evaluate` / `Exposure.advance` はキャッシュ済みプリミティブ係数を参照するのみで、追加負荷は4人で `< 5 µs/秒`（M3統合性能目標 `p95 < 1 ms/tick`, `p99 < 3 ms/tick` 内）。
- `physiologyEffects = false` 設定時は生理デバフと連動して環境由来の荒天・粉じん摩耗も停止し、端末に「生理効果無効」と明示する。

### 6.3 実装分割と検証要件
- **#248（装備基盤・手スロット・初期作業衣類・摩耗修理）**: 全レシピkg収支・研究非循環・修理上限低下式・テクスチャ規約の単体テスト、および台石製作・2×2修理と下限30%停止・カートリッジ交換・`HANDS` 右クリック着脱と保存復元・共通クリエイティブタブ整列のGameTest。
- **#250（生理・曝露・創傷・感染・気絶接続、`#248`・`#127` merge後）**: `-10°C` 防寒熱収支・低透湿 $i_m$ 蒸発制限・雨濡れ減衰・粉じん/鉛/Cs-137吸入透過率・CO/外部ガンマ非軽減・摩耗段階劣化の独立判定器単体テスト、および着脱区間分割・採掘発じん摩耗・被弾/接触感染軽減・気絶時の5部位 `BelongingsEntity` 格納と回収・統合性能 `p95 < 1 ms/tick` のGameTest。
- **#251（個人端末 `equipment` タブ、`#248`・`#129` merge後）**: 合計サマリ表示計算の単体テスト、サーバー権威パケットによる `HANDS` 装着・インベントリ満杯時の取り外し拒否・気絶復帰後同期のGameTest、および最小UI確認項目提示。
