# M5（Tier 1）：回転動力と初期搬送の設計（確定）

状態：**確定**。承認日：2026-12-11（M5 Tier 1 回転動力と初期搬送提案パッケージ Q1〜Q5すべて推奨案で承認）、追補承認日：2026-12-20（木製水車を流れのある河川表流水でのみ稼働させ、静かな海・湖では `NO_FLOW` 停止とする仕様を確定、#297）。

## 1. 目的と対象範囲

[設計08](08-phase1.md)の M5（Tier 1：「回転動力と搬送で加工できる」）の正本として、新設モジュール `modules/kinetics`（回転動力）と `modules/logistics`（初期搬送）、および `core`・`climate`・`primitive`・`agriculture` との接続契約を定める。

1. **手作業から自然動力・無人連続加工への発展**: M4（Tier 0）の手挽き（`grain_meal`）・手斧木工・手動揚水（`hand_pump`）・自然通風炉（`hearth`）を、人力クランク・木製水車・帆布風車と搬送ラインによる無人連続加工へ発展させ、M6（製錬・鍛造・蒸気機関・工作機械）の前提となる強制送風・粉砕・自動給水・建材量産基盤を整える。
2. **SI単位の閉形式ネットワーク計算**: トルク $\tau\,[\mathrm{N\cdot m}]$・角速度 $\omega\,[\mathrm{rad/s}]$・仕事率 $P = \tau\omega\,[\mathrm{W}]$ を内部保持し、歯車比・プーリー比による変速、軸受・噛み合い摩擦損失、過負荷時の非破壊停止（$\omega = 0$）と定格超過時の摩耗を、反復ソルバー不要の $O(1)$ 定常一次方程式とイベント駆動再解析で実現する。
3. **100%完全自給と旧文明遺物の近道両立**: 金属製錬（M6）や動物革が未入手でも、木材（`oak_log` および萌芽ヤナギ `fuelwood`）・亜麻繊維（`fiber_cloth` / `cordage`）・礫（`pebble`）・大豆圧搾の植物潤滑油（`plant_oil`）だけで全機構を自製・維持できるようにしつつ、`core:gear`・`bearing`・`lubricant_can`・`spring` や `damaged_sawmill` / `damaged_storage_crate` の同ID修復が効率・定格・容量を大きく引き上げる。

### 既存基盤の再利用と最小拡張

- **外部動力・搬送Mod / NeoForge標準Capabilityの不採用**: [設計02](02-architecture.md)に従い、共通タグ（`c:`）登録および外部公開用ケイパビリティ（`Capabilities.ItemHandler.BLOCK` / `EnergyStorage` / `FluidHandler`）は提供・参照しない。
- **リポジトリ内基盤の最小拡張（登録ID・既存保存形式の不変維持）**:
  1. **`ProcessingStation`（`core.recipe`）**: 設置/レシピ選択時に保存した `Optional<UUID> operatorTeamId` と `ServerLevel` で研究解放を照合する無人バッチ運転・搬入出オーバーロードを後方互換で追加する。
  2. **`EnvironmentSample`（`core.environment`）と `EnvironmentProvider`（`modules/climate`）**: `EnvironmentSample` に水平風ベクトル `windXMps`, `windZMps`（単位 $\mathrm{m/s}$、既存コンストラクタは `0.0, 0.0` 委譲）を追加し、`EnvironmentProvider` が露天時は屋外風ベクトル、屋内（`RoomAir.Status.INDOOR`）時は `0.0` を渡す。これにより `kinetics` は `climate`・`world` へ直接依存しない。
  3. **`WaterTransfers`（`core.water`）**: `WaterSourceAccessProvider.Access` と `WaterTransfers.Snapshot` に実行時の水流有無フラグ `flowing`（既存コンストラクタ互換、`WaterSources` の台帳保存形式・`definition_hash` は不変）を追加し、`DynamicWaterSources` が固定マップの河道ビット（`(waterMask & 2) != 0`）を返す。水車は `WaterTransfers.inspect(level, pos, SURFACE)` で非枯渇の河川表流水（`status == SUCCESS && flowing`）を確認するのみで台帳水量を消費しない。無人動力ポンプ向けに既存の原子性と台帳減算を共有する `WaterTransfers.sourceToMachineTank(ServerLevel, BlockPos, Kind, BlockEntity, double)` を追加する。
  4. **`RelicEquipmentBlock` / `RelicEquipmentEntity`（`core.catalog`）**: `#110` の `damaged_hand_pump` 修復と同じ `registerTickHandler`・`domainData()`（`"repaired": true` 状態保持回収）で `core:damaged_sawmill` と `core:damaged_storage_crate` を同ID修復する。
  5. **岩石採掘と建築板材の保護**: 硬岩採掘ツルハシが未登場のTier 1で詰まないよう、石臼の臼石は素手採取可能な `pebble`（礫）の打製成形で作る。バニラ建築板材（`minecraft:oak_planks`）レシピは削除せず、機械部材には整材板 `timber_board` を使用する。

### モジュール依存（[設計02](02-architecture.md)）

- `kinetics → core, primitive`
- `logistics → core, primitive, kinetics`

---

## 2. 回転動力（`kinetics`）の物理モデルとネットワーク設計

### 2.1 ネットワークグラフ・有理数変速比・幾何拘束矛盾（`JAMMED`）

軸・軸受・歯車・プーリー・原動機・消費機械の連結成分 $G = (V, E)$ を1つの `KineticNetwork`（上限 `256` ノード）として管理する。

- **接続辺 $(i, j) \in E$ の角速度拘束 $\omega_j = \rho_{ij}\,\omega_i$**:
  - 同軸直結（軸・軸受・接続中クラッチ）: $\rho_{ij} = +1$
  - 歯車箱（90°方向転換・分岐）: 面設定に応じ $\rho_{ij} = \pm 1$
  - 平歯車外接噛み合い（回転反転）: 同一モジュール条件（中心間距離 $a = m(Z_1 + Z_2)/2 = 1.0\,\mathrm{B}$）を満たす小歯車 $Z_1 = 8$・大歯車 $Z_2 = 16$ の上下左右1ブロック隣接噛み合いとし、小→大で $\rho = -1/2$（角速度 $1/2$・トルク $2$ 倍）、大→小で $\rho = -2$（角速度 $2$ 倍・トルク $1/2$ 倍）、同径噛み合いで $\rho = -1$。
  - プーリー＆織布ベルト（距離 $2\sim 6\,\mathrm{B}$ の平行軸、同方向伝動）: 同径設定 $\rho = +1$、異径設定 $\rho = +1/2$ または $+2$。
- **基準軸換算比 $r_i$ と `JAMMED` 停止**:
  - 最小座標ノードを基準ノード $0$（$r_0 = +1$）とし、構成変更時の BFS 1パス $O(V + E)$ で既約有理数比 $r_i = \omega_i / \omega_0$（許容範囲 $|r_i| \in [1/64, 64]$）を決定する。
  - 閉路で $r_j \neq \rho_{ij}\,r_i$（奇数枚歯車の環状噛み合いや異変速比の並列短絡）が検出された場合は、破損させず **幾何拘束矛盾（`JAMMED`）** として $\omega_0 = 0$ で停止し矛盾位置を案内する。
- **ノード接続契約（`KineticNode` / `KineticNode.Registry`）**:
  - 伝動ブロックおよび後続の水車・風車（#252）・動力消費機械（#253）・ベルトコンベア（#254）は共通の `KineticNode`（`coaxialPortSign(level, face)` による面別同軸ポート照会と `coaxialNeighborEdges` による相互辺生成）で動力網へ接続する。
  - `core` 所有の `RelicEquipmentEntity`（#253 の `damaged_sawmill` 修復等）のように `KineticNode` を直接実装できない BE は、`KineticNode.Registry.registerAdapter` を通じて動力網へ組み込む（外部 Mod 向け NeoForge Capability は公開しない）。

### 2.2 定常トルク・角速度・摩擦損失の閉形式方程式（SI単位）

各動力源 $k$ は拘束トルク $\tau_{\mathrm{stall},k}\,[\mathrm{N\cdot m}]$ と無負荷最高角速度 $\omega_{\max,k}\,[\mathrm{rad/s}]$ を持ち、線形トルク–回転数特性に従う：
$$\tau_{\mathrm{src},k}(\omega_k) = \tau_{\mathrm{stall},k}\left(1 - \frac{|\omega_k|}{\omega_{\max,k}}\right) \qquad (0 \le |\omega_k| \le \omega_{\max,k})$$
最大仕事率は最適回転数 $|\omega_{\mathrm{opt},k}| = \frac{1}{2}\omega_{\max,k}$ において $P_{\max,k} = \frac{1}{4}\tau_{\mathrm{stall},k}\omega_{\max,k}\,[\mathrm{W}]$ となる。

仮想仕事の原理により全項を基準ノード $0$ へ換算する：
- 基準換算クーロン摩擦損失トルク：$T_{\mathrm{fric}} = \sum_{i \in V} |r_i|\,\tau_{\mathrm{fric},i} + \sum_{e \in E_{\mathrm{mesh}}} |r_e|\,\tau_{\mathrm{mesh},e}$
- 基準換算粘性損失係数：$B_{\mathrm{visc}} = \sum_{i \in V} r_i^2\,b_{\mathrm{visc},i}$
- 稼働中機械の基準換算負荷：$T_{\mathrm{load}} = \sum_{m \in M_{\mathrm{active}}} |r_m|\,\tau_{\mathrm{req},m}$, $\quad B_{\mathrm{load}} = \sum_{m \in M_{\mathrm{active}}} r_m^2\,b_{\mathrm{load},m}$（待機・空転機械は軸受摩擦 $\tau_{\mathrm{fric},m}$ のみ）
- 有効動力源の基準換算駆動項：$T_{\mathrm{stall}} = \sum_{k \in S} |r_k|\,\tau_{\mathrm{stall},k}$, $\quad B_{\mathrm{src}} = \sum_{k \in S} r_k^2\,\frac{\tau_{\mathrm{stall},k}}{\omega_{\max,k}}$（複数源の逆転競合時は優勢方向を正とし逆向き源を制動負荷扱い、$|r_k|\omega_0 \ge \omega_{\max,k}$ の低速原動機は空転除外して有限ステップで確定）

定常基準角速度 $\omega_0\,[\mathrm{rad/s}]$ は反復なしで一意に定まる：
1. **過負荷停止（`OVERLOADED`）**: $T_{\mathrm{stall}} \le T_{\mathrm{fric}} + T_{\mathrm{load}}$ のとき **$\omega_0 = 0\,\mathrm{rad/s}$**（トルク不足で軸や歯車が破壊・アイテム化する代替案は不採用）。
2. **定常回転**: $T_{\mathrm{stall}} > T_{\mathrm{fric}} + T_{\mathrm{load}}$ のとき
   $$\omega_0 = \frac{T_{\mathrm{stall}} - T_{\mathrm{fric}} - T_{\mathrm{load}}}{B_{\mathrm{src}} + B_{\mathrm{visc}} + B_{\mathrm{load}}}$$
   各ノード実角速度は $\omega_i = r_i\,\omega_0$、稼働機械 $m$（$|\omega_m| \ge \omega_{\min,m}$）への有効供給仕事率は $P_m = (\tau_{\mathrm{req},m} + b_{\mathrm{load},m}|\omega_m|)|\omega_m|\,[\mathrm{W}]$ であり、エネルギー保存則 $\sum P_{\mathrm{src}} = P_{\mathrm{loss}} + \sum P_m$ が厳密に成り立つ。

### 2.3 原動機3種の物理パラメータと環境接続

1. **人力クランク（`hand_crank`）**:
   - $\tau_{\mathrm{stall}} = 32.0\,\mathrm{N\cdot m}$、$\omega_{\max} = 10.0\,\mathrm{rad/s}$（最適点 $5.0\,\mathrm{rad/s}$, $16.0\,\mathrm{N\cdot m}$ で **$P_{\max} = 80.0\,\mathrm{W}$**）。
   - プレイヤーが距離 $4\,\mathrm{m}$ 以内で操作継続中のみ駆動。無風・渇水・凍結・地下での確実な代替動力源。
2. **木製水車（`waterwheel`：軸直交 3×3 B包絡）**:
   - **稼働条件**: 3×3下半分の少なくとも1ブロックが自Modの非枯渇な流れのある河川表流水（`WaterTransfers.inspect(level, pos, SURFACE)` が `status == SUCCESS && flowing`）に接し、上半分が非水没（完全水没時は `OBSTRUCTED`, $\tau = 0$）、かつ局所気温 `temperatureK > 273.15 K`（非凍結）。静かな海（`ocean`）・湖（`L10` 等、流域枯渇時を含む）・静水プールおよびそれらの脇に掘削した段差では出力 `0 W`・状態 `NO_FLOW` で停止し、枯渇した河川表流水（`status == DEPLETED && flowing`）に接する場合は `DEPLETED` で停止する。バニラ水では稼働せず（`IDLE`）、通過水のため水源台帳残量は消費しない。同軸3ブロック以内および同一平面3×3重複の2台目以降は乱流干渉として `OBSTRUCTED`（出力 `0`）にする。
   - **下掛けモード（平坦河川、$\eta \approx 0.30$）**: $\tau_{\mathrm{stall}} = 480\,\mathrm{N\cdot m}$、$\omega_{\max} = 2.0\,\mathrm{rad/s}$（最適 $1.0\,\mathrm{rad/s}$, $240\,\mathrm{N\cdot m}$ で **$P_{\max} = 240\,\mathrm{W}$**）。
   - **段差・胸掛けモード（落差 $\Delta H \ge 1\,\mathrm{m}$ の早瀬地点、$\eta \approx 0.65$）**: 下部3マスに非枯渇の河川流水源があり、かつ片側の横（`dy = 0`）または斜め上（`dy = +1`）が高水位の河川流水（非枯渇の流水源、または直下が同流体系統の非枯渇流水源である生成落水 `FlowingFluid` / `LiquidBlock.LEVEL=8`）で反対側が非水没の場合のみ稼働する。$\tau_{\mathrm{stall}} = 800\,\mathrm{N\cdot m}$、$\omega_{\max} = 2.4\,\mathrm{rad/s}$（最適 $1.2\,\mathrm{rad/s}$, $400\,\mathrm{N\cdot m}$ で **$P_{\max} = 480\,\mathrm{W}$**）。
3. **帆布風車（`windmill`：軸直交 5×5 B包絡、半径 $R = 2.5\,\mathrm{m}$, $A = 19.635\,\mathrm{m^2}$）**:
   - **稼働条件**: 露天（`!sample.covered()`）、5×5回転面および前方4ブロックに固体障害物なし、他風車ローターと前後6ブロック以上の離隔。
   - **Betz風力式**: 軸方向単位ベクトル $\hat{n}$ と屋外風ベクトル $\vec{v} = (v_x, v_z)$ から有効風速 $v_{\mathrm{eff}} = |\vec{v}\cdot\hat{n}|$（カットイン $v_{\mathrm{eff}} < 2.0\,\mathrm{m/s}$ で停止）、空気密度 $\rho_{\mathrm{air}} = \frac{p}{287.05\,T}$、実用出力係数 $C_{p,\max} = 0.20$、無負荷周速比 $\lambda_{\max} = 2.5$ により：
     $$P_{\max} = \frac{1}{2}\rho_{\mathrm{air}} A C_{p,\max} v_{\mathrm{eff}}^3, \qquad \omega_{\max} = \frac{\lambda_{\max} v_{\mathrm{eff}}}{R} = 1.0\,v_{\mathrm{eff}}, \qquad \tau_{\mathrm{stall}} = \frac{4 P_{\max}}{\omega_{\max}}$$
     （標準大気 $\rho_{\mathrm{air}} = 1.225\,\mathrm{kg/m^3}$ で $v_{\mathrm{eff}} = 4.0\,\mathrm{m/s} \Rightarrow 154\,\mathrm{W}$、$6.0\,\mathrm{m/s} \Rightarrow 519\,\mathrm{W}$、定格上限クランプ $10.0\,\mathrm{m/s} \Rightarrow 1,200\,\mathrm{W}$）。
   - **暴風保護（$v_{\mathrm{eff}} > 14.0\,\mathrm{m/s}$）**: 手動ブレーキ停止中、または遺物 `core:spring` 組込の自動フェザリング調速付き風車は暴風時に自動退避して摩耗ゼロ。無保護暴風運転を続けた場合のみ帆布摩耗が60実秒ごとに進行し、上限到達で停止（`fiber_cloth` で修理復帰可）。

### 2.4 定格超過摩耗と安全装置（[設計06](06-items-and-physics.md)準拠）

- 過負荷（トルク不足）や `JAMMED` では $\omega_0 = 0$ で止まるのみで摩耗・破損は一切起きない。
- 平常定格内運転では、木製すべり軸受・自製触媒鋸刃・織布ベルトのみが実稼働時間や加工バッチ数に応じて緩やかに摩耗し、木製軸・木製歯車は定格内なら摩耗しない。
- 実トルクが定格 $\tau_{\mathrm{rated}}$ 超、または角速度が $\omega_{\mathrm{rated}}$ 超の過酷運転を60実秒以上継続した場合のみ軸・歯車の摩耗が進行し、100%到達で空転/停止（ブロック非消滅、`timber_board` 等で現地修理可能）となる。
- **対策技術**: ① `wooden_clutch`（定格超過10実秒でシャーピン木栓が先に切れて下流保護）、② `wooden_pulley` + `woven_belt`（$180\,\mathrm{N\cdot m}$ 超で保護スリップ）、③ `plant_oil` / `lubricant_can` 軸受潤滑、④ 遺物 `salvaged_bearing_block` / `salvaged_gearbox` への更新。

### 2.5 現実の出典と簡略化

- [Smeaton, J. (1759), Phil. Trans. R. Soc. Lond. 51:100–174](https://doi.org/10.1098/rstl.1759.0019) / [Müller, G. & Kauppert, K. (2004), J. Hydraul. Res. 42(5):451–460](https://doi.org/10.1080/00221686.2004.9641215)：下掛け水車（$\eta \approx 0.30$）と落差水車（$\eta \approx 0.65$）の効率・低回転高トルク特性の根拠。3次元流体計算や区間別瞬時流量計算は行わず、固定マップの既存河道区分（`FixedMapData.waterMask` の河道ビット）の非枯渇・非凍結表流水でのみ稼働し、流れのない静かな海・湖では動力を得ない（`NO_FLOW`）簡略化として、平坦河川と段差有無の2モードへ集約した。
- [Manwell, J. F. et al. (2009), Wind Energy Explained, 2nd ed., Wiley](https://doi.org/10.1002/9781119994367)：風力出力式、伝統的4枚帆布風車の実用 $C_p \approx 0.20$・周速比の根拠。
- [NASA-STD-3000 Man-Systems Integration Standards](https://msis.jsc.nasa.gov/)：成人手回しクランク持続出力約 $80\,\mathrm{W}$・最適約 $50\,\mathrm{rpm}$ の根拠。
- [Budynas, R. G. & Nisbett, J. K., Shigley's Mechanical Engineering Design](https://www.mheducation.com/)：乾燥木製すべり軸受・油潤滑すべり軸受・鋼球転がり軸受の摩擦損失比、平歯車同一モジュール噛み合い条件の根拠。過渡慣性 $J\dot{\omega}$ は省き準定常釣り合い解とした。
- [FAO Paper 43: Water Lifting Devices](https://www.fao.org/4/t0800e/t0800e00.htm) / [FAO Soybean Ch.2](https://www.fao.org/4/t0532e/t0532e02.htm) / [USDA Wood Handbook GTR-190](https://www.fpl.fs.fed.us/documnts/fplgtr/fpl_gtr190.pdf)：往復動ポンプの揚程トルク・吸上げ限界、大豆含油率約18%圧搾収支、手斧斫り40%対枠鋸80%製材歩留まりの根拠。

---

## 3. 初期搬送（`logistics`）の設計

### 3.1 閉じた内部アイテム受け渡し契約（`core.logistics.LogisticsEndpoint`）

- NeoForge `Capabilities.ItemHandler.BLOCK` は公開・参照せず、`core` に自Mod内部専用の `LogisticsEndpoint`（面ごとの `insert` / `extract`）を置く。
- **未加工品抜取り防止**: 加工設備からの `extract` は確定済みの完成出力スロットのみを対象とし、未加工原料・触媒工具・燃焼待ち燃料を決して抜き取らない。`hearth`・`fuel_still` は側面搬入＝乾燥燃料スロット、上面搬入＝加工原料スロットとする。
- **対応先**: 自Mod連続・保管設備（`millstone`, `sawmill`, `damaged_sawmill`, `hearth`, `drying_rack`, `fuel_still`, `compost_bin`, `wooden_crate`, `damaged_storage_crate`, `wooden_chute`, `belt_conveyor`, `mechanical_sorter`）およびバニラ `ChestBlockEntity`・`BarrelBlockEntity`（内部アダプタ経由。ドロッパー/ディスペンサーの自動移送接続は行わない）。
- **食品腐敗・放射線整合**: 搬出入イベント境界でのみ既存の `StationFoodAging` 確定処理を通す。またプレイヤーが `wooden_crate` を所持して運搬する際、`#126` の携帯放射線源監視（`ExposureSources`）は箱内部スロットも透過走査する。

### 3.2 初期搬送4設備（＋旧保管容器修復）

1. **木製運搬箱 `wooden_crate`（＋ `core:damaged_storage_crate` 同ID修復）**:
   - 9枠・収納内容物合計質量上限 **`32.0 kg`**（`MaterialData.massKg` 合算）。設置時は搬送バッファとして機能し、中身保持のまま回収・手持ち運搬・再設置可能（`stacksTo(1)`、箱の入れ子格納は拒否）。
   - `damaged_storage_crate` は同ID修復により 18枠・上限 **`64.0 kg`** の据置大容量バッファ箱（中身入り持ち運び不可、搬送入出力対応）となる。
2. **木製シュート `wooden_chute`（重力搬送・動力不要）**:
   - 木面滑り摩擦角に基づき、**真下（垂直 $90^\circ$）**または**斜め下（水平1マス＋下1マスの $45^\circ$）**へのみ重力滑落させる（水平・上り不可）。
   - 内部1スタック保持。荷物ありかつ下流に空きがある間のみ `20 tick`（`1.0 REAL秒`）ごとに最大8個（または `4.0 kg`）を移送し、空または下流満杯時はスリープ（`0` tick負荷）。レッドストーン信号でシャッター閉鎖可。
3. **織布ベルトコンベア `belt_conveyor`（回転動力駆動・水平＆登坂搬送）**:
   - 同一向き直線連結の最大 `16` Bを1スパン（1負荷ノード）に集約し、スパン内の任意1ブロック側面への軸接続で一体駆動する。水平および1Bあたり1段の上り/下り傾斜に対応。
   - スパン長 $L\,[\mathrm{m}]$・上り高低差 $\Delta Y \ge 0\,[\mathrm{m}]$ に対する必要トルク：
     $$\tau_{\mathrm{req}} = 1.5 + 0.4\,L + 2.0\,\Delta Y \quad [\mathrm{N\cdot m}]$$
     最小角速度 $\omega_{\min} = 0.5\,\mathrm{rad/s}$、定格 $\omega_{\mathrm{rated}} = 12.0\,\mathrm{rad/s}$、搬送速度 $v = 0.125\,|\omega|\,[\mathrm{m/s}]$。
   - **`ItemEntity` 非生成**: 荷物はスパン内部スロット列で保持し、終端満杯時はベルト上で整列停止してワールド内に吐き出さない（実 `ItemEntity` を流す代替案は不採用）。
4. **機械式仕分け器 `mechanical_sorter`（電子回路不要の2分岐選別）**:
   - 上面/背面入力を**分岐出口**と**本線（不一致/溢れ）出口**へ振り分ける重力フラップ＆篩機構（動力不要、`20 tick` ごとに最大4個、空時スリープ）。未測定の純度・Bq・詳細NBT選別は不可とし、以下のいずれか1モードを設定可能：
     - **型ゲージ見本モード（1枠）**: セットした見本1品目と `Item` 種別が一致する物を分岐出口へ送る。
     - **天秤・乾燥篩モード**: 単位質量閾値（`< 0.25 kg` vs `>= 0.25 kg`）または乾燥済み（`moisture_kg == 0`）のみを分岐させる。

---

## 4. 登録アイテム・ブロック一覧、物質収支レシピ、研究ツリー

### 4.1 登録アイテム・ブロックと定格・負荷一覧（新規25種 ＋ 既存 `core` 2設備修復）

名前空間はすべて `ashen_frontier:`。`core` の `nature.json` / `relics.json` は変更しない。2Dアイコンは `#234` 共有テンプレート（`spur_gear_8`・正規同心円等）で決定的に生成する。

| 登録ID（`ashen_frontier:`） | 日英名 | 所有 | タブ | 質量 (kg) | 機械的仕様（トルク $\mathrm{N\cdot m}$ / 角速度 $\mathrm{rad/s}$ / 損失・容量） |
|---|---|---|---|---:|---|
| `timber_board` | 整材板 / Timber Board | `kinetics` | `materials` | `0.40` | 機械・水車・風車・搬送設備の基本構造板材 |
| `woven_belt` | 織布伝動ベルト / Woven Drive Belt | `kinetics` | `materials` | `0.80` | プーリー間接続（2〜6 B）およびコンベア帯材 |
| `millstone_disc` | 石臼盤 / Millstone Disc | `kinetics` | `materials` | `3.50` | 礫から打製成形する上下臼石部材 |
| `plant_oil` | 植物潤滑油 / Pressed Plant Oil | `kinetics` | `materials` | `0.10` | 木製軸受台4回分の潤滑塗布（摩擦 `-67%`・摩耗 `1/3`） |
| `flint_saw_blade` | 火打石の鋸刃 / Flint-toothed Saw Blade | `kinetics` | `tools` | `1.20` | 自製 `sawmill` 用触媒鋸刃（`WEAR` 上限 `128`） |
| `wooden_mallet` | 木槌 / Wooden Mallet | `kinetics` | `tools` | `1.30` | レンチ代替の自製向き調整・クラッチピン整備具（`WEAR` 上限 `96`） |
| `hand_crank` | 人力クランク / Hand Crank | `kinetics` | `functional_blocks` | `1.70` | 原動機：$\tau_{\mathrm{stall}}=32$, $\omega_{\max}=10.0$, $P_{\max}=80\,\mathrm{W}$（手動操作中のみ） |
| `waterwheel` | 木製水車 / Wooden Waterwheel | `kinetics` | `functional_blocks` | `4.20` | 原動機（3×3・河川流水限定、静水は `NO_FLOW`）：下掛け $\tau_{\mathrm{stall}}=480, \omega_{\max}=2.0, P_{\max}=240\,\mathrm{W}$／段差 $\tau_{\mathrm{stall}}=800, \omega_{\max}=2.4, P_{\max}=480\,\mathrm{W}$ |
| `windmill` | 帆布風車 / Sail Windmill | `kinetics` | `functional_blocks` | `5.60` | 原動機（5×5）：$R=2.5\,\mathrm{m}, C_p=0.20$（`6 m/s` で $519\,\mathrm{W}$、定格上限 $1.2\,\mathrm{kW}$、`spring` で暴風自動保護） |
| `wooden_shaft` | 木製軸 / Wooden Shaft | `kinetics` | `functional_blocks` | `0.40` | 同軸伝動：定格 $300\,\mathrm{N\cdot m}$, $16\,\mathrm{rad/s}$、損失 $0.15\,\mathrm{N\cdot m}$/B |
| `wooden_bearing_block` | 木製軸受台 / Wooden Bearing Block | `kinetics` | `functional_blocks` | `1.90` | 壁貫通支持：定格 $400\,\mathrm{N\cdot m}$, $16\,\mathrm{rad/s}$、摩擦 乾燥 $1.80$ / 油潤滑 $0.60\,\mathrm{N\cdot m}$ |
| `salvaged_bearing_block` | 鋼球軸受台 / Salvaged Ball-Bearing Block | `kinetics` | `functional_blocks` | `1.90` | 遺物 `core:bearing` 組込：定格 $1,500\,\mathrm{N\cdot m}$, $60\,\mathrm{rad/s}$、摩擦 $0.10\,\mathrm{N\cdot m}$ |
| `small_wooden_gear` | 木製小歯車 / Small Wooden Gear | `kinetics` | `functional_blocks` | `0.90` | 8歯平歯車：大歯車と隣接 `1:2` 反転変速、定格 $300\,\mathrm{N\cdot m}$, $16\,\mathrm{rad/s}$、噛み合い損失 $1.0\,\mathrm{N\cdot m}$ |
| `large_wooden_gear` | 木製大歯車 / Large Wooden Gear | `kinetics` | `functional_blocks` | `1.80` | 16歯平歯車：小歯車と隣接 `2:1` 反転変速、定格 $500\,\mathrm{N\cdot m}$, $10\,\mathrm{rad/s}$ |
| `wooden_gearbox` | 木製歯車箱 / Wooden Gearbox | `kinetics` | `functional_blocks` | `3.80` | 直交90°変換・分岐：定格 $300\,\mathrm{N\cdot m}$, $16\,\mathrm{rad/s}$、損失 $1.50\,\mathrm{N\cdot m}$ |
| `salvaged_gearbox` | 補強歯車箱 / Salvaged Steel-Geared Box | `kinetics` | `functional_blocks` | `4.00` | 遺物 `core:gear` ×2 組込：定格 $1,200\,\mathrm{N\cdot m}$, $50\,\mathrm{rad/s}$、損失 $0.35\,\mathrm{N\cdot m}$ |
| `wooden_pulley` | 木製プーリー / Wooden Belt Pulley | `kinetics` | `functional_blocks` | `1.30` | `woven_belt` で平行軸（2〜6 B）同方向 `1:1` / `1:2` 伝動、$180\,\mathrm{N\cdot m}$ で保護スリップ |
| `wooden_clutch` | 木製クラッチ・安全継手 / Wooden Clutch | `kinetics` | `functional_blocks` | `2.10` | レバー/RS断続 ＋ 定格超過10実秒でシャーピン切断保護 |
| `millstone` | 石臼 / Millstone | `kinetics` | `functional_blocks` | `8.30` | 消費機械：$\tau_{\mathrm{req}}=14.0, b=1.5, \omega \in [1.0, 10.0]$（製粉・搾油・石材粉砕） |
| `sawmill` | 木枠製材機 / Timber Frame Sawmill | `kinetics` | `functional_blocks` | `5.00` | 消費機械：$\tau_{\mathrm{req}}=24.0, b=2.0, \omega \in [2.0, 12.0]$（歩留まり80%製材） |
| `damaged_sawmill`（既存修復） | 損傷した製材機（修復稼働） | `core`→`kinetics` | `functional_blocks` | `1.00` | 同ID修復後：触媒鋸刃不要・高定格 $\omega_{\mathrm{rated}}=20.0\,\mathrm{rad/s}$ で高速製材 |
| `mechanical_bellows` | 木製箱ふいご / Wooden Box Bellows | `kinetics` | `functional_blocks` | `3.50` | 消費機械：$\tau_{\mathrm{req}}=8.0, b=1.0, \omega \in [0.8, 8.0]$（最大送風 $0.020\,\mathrm{m^3/s}$） |
| `mechanical_pump` | 動力揚水ポンプ / Mechanical Piston Pump | `kinetics` | `functional_blocks` | `4.70` | 消費機械：$\tau_{\mathrm{req}}=0.71 H + 4.0$, $0.25\,\mathrm{kg/rev}$, 16 kg水槽（無人有限水源揚水） |
| `wooden_crate` | 木製運搬箱 / Wooden Crate | `logistics` | `functional_blocks` | `2.60` | 9枠・内容上限 `32.0 kg`、中身保持運搬可・入れ子禁止・搬送バッファ |
| `damaged_storage_crate`（既存修復） | 損傷した保管容器（修復稼働） | `core`→`logistics` | `functional_blocks` | `1.00` | 同ID修復後：18枠・内容上限 `64.0 kg` 据置大容量バッファ箱 |
| `wooden_chute` | 木製シュート / Wooden Gravity Chute | `logistics` | `functional_blocks` | `1.30` | 動力不要・真下および斜め45°下重力搬送（空/満杯時スリープ） |
| `belt_conveyor` | 織布ベルトコンベア / Woven Belt Conveyor | `logistics` | `functional_blocks` | `1.40` | 最大16 B一体スパン駆動：$\tau_{\mathrm{req}}=1.5 + 0.4L + 2.0\Delta Y$, `ItemEntity` 非生成 |
| `mechanical_sorter` | 機械式仕分け器 / Mechanical Sorter | `logistics` | `functional_blocks` | `4.00` | 1品目見本ゲージまたは質量（`0.25 kg`）/乾燥篩による2方向分岐 |

### 4.2 加工・組立レシピと物質収支表（全件 `入力 kg == 出力 kg + loss_kg`）

| 完成品 / 工程 | 設備・方式 | 前提研究 | 入力（質量合計） | 出力 ＋ 明示損失 `loss_kg` |
|---|---|---|---|---|
| `timber_board` ×1（初期手斫り） | 台石（`stone_adze`/`hafted_axe` 摩耗1、25 s） | **なし** | `oak_log` ×1 (`1.00 kg`) | `timber_board` `0.40` ×1 ＋ `tinder` `0.10` ×2 ＋ `loss_kg: 0.40` |
| `wooden_shaft` ×1（初期手削り） | 台石（`stone_adze`/`biface` 摩耗1、20 s） | **なし** | `oak_log` または乾燥 `fuelwood` ×1 (`1.00 kg`) | `wooden_shaft` `0.40` ×1 ＋ `tinder` `0.10` ×2 ＋ `loss_kg: 0.40` |
| `salvaged_cloth` 裁断規格化 | 台石（`stone_flake`/`biface` 摩耗1、10 s） | **なし** | `salvaged_cloth` ×1 (`1.00 kg`) | `fiber_cloth` `0.90` ×1 ＋ `tinder` `0.10` ×1 ＋ `loss_kg: 0.00` |
| `timber_board` ×2（動力製材） | 製材機（`8,000 J`, `10 s`、自製は鋸刃摩耗1） | `t1/rotary_processing` | `oak_log` または `wood_scrap` ×1 (`1.00 kg`) | `timber_board` `0.40` ×2 ＋ `tinder` `0.10` ×1 ＋ `loss_kg: 0.10`（歩留まり80%） |
| `timber_board` ×3（萌芽薪製材） | 製材機（`12,000 J`, `15 s`） | `t1/rotary_processing` | 乾燥 `fuelwood` ×2 (`2.00 kg`) | `timber_board` `0.40` ×3 ＋ `tinder` `0.10` ×4 ＋ `loss_kg: 0.40` |
| `wooden_shaft` ×2（動力製材） | 製材機（`6,000 J`, `8 s`） | `t1/rotary_processing` | `oak_log` または乾燥 `fuelwood` ×1 (`1.00 kg`) | `wooden_shaft` `0.40` ×2 ＋ `tinder` `0.10` ×1 ＋ `loss_kg: 0.10` |
| `woven_belt` ×1 | 台石 `fiberworking`（25 s） | `t1/power_transmission` | `fiber_cloth` (`0.90`) ＋ `cordage` (`0.10`) ＝ `1.00 kg` | `woven_belt` `0.80` ×1 ＋ `tinder` `0.10` ×1 ＋ `loss_kg: 0.10` |
| `millstone_disc` ×1 | 台石 `knapping`（`chopper`/打撃具 摩耗2、40 s） | `t1/rotary_processing` | `pebble` ×4 (`4.00 kg`) | `millstone_disc` `3.50` ×1 ＋ `stone_flake` `0.10` ×2 ＋ `loss_kg: 0.30` |
| `grain_meal` ×1（動力製粉） | 石臼 `milling`（`6,000 J`, `10 s`、工具不要） | `t1/rotary_processing` | `barley_grain` ×10 (`0.25 kg`) | `grain_meal` `0.25` ×1 ＋ `loss_kg: 0.00`（属性継承） |
| `plant_oil` ×1（大豆圧搾） | 石臼 `milling`（`15,000 J`, `15 s`） | `t1/rotary_processing` | `soybean` ×24 (`0.60 kg`) | `plant_oil` `0.10` ×1 ＋ `crop_residue` `0.50` ×1 ＋ `loss_kg: 0.00` |
| 砂利・砂の動力粉砕 | 石臼 `milling`（`12,000` / `15,000 J`） | `t1/rotary_processing` | `pebble` (`1.00`) → `gravel` (`1.00`) ／ `gravel` (`1.00`) → `sand` ×2 (`1.00`) | ろ材・混和砂・M6珪砂の自給（`loss_kg: 0.00`） |
| `flint_saw_blade` ×1 | 作業台組立 | `t1/rotary_processing` | `timber_board` ×2 (`0.80`) ＋ `stone_flake` ×3 (`0.30`) ＋ `cordage` ×1 (`0.10`) | `flint_saw_blade` (`1.20 kg`) |
| `wooden_mallet` ×1 | 2×2組立 | **なし** | `timber_board` (`0.40`) ＋ `tool_handle` (`0.80`) ＋ `cordage` (`0.10`) | `wooden_mallet` (`1.30 kg`) |
| `hand_crank` ×1 | 2×2組立 | `t1/rotary_fundamentals` | `wooden_shaft` (`0.40`) ＋ `tool_handle` (`0.80`) ＋ `timber_board` (`0.40`) ＋ `cordage` (`0.10`) | `hand_crank` (`1.70 kg`) |
| `wooden_bearing_block` / `salvaged_bearing_block` | 2×2組立 | `t1/rotary_fundamentals` | `timber_board` ×2 (`0.80`) ＋ `pebble` または `core:bearing` (`1.00`) ＋ `cordage` (`0.10`) | 各軸受台 (`1.90 kg`) |
| `small_wooden_gear` / `large_wooden_gear` | 作業台組立 | `t1/rotary_fundamentals` | 小: 軸(`0.40`)+板(`0.40`)+紐(`0.10`)=`0.90` ／ 大: 軸(`0.40`)+板×3(`1.20`)+紐×2(`0.20`)=`1.80` | 小歯車 (`0.90 kg`) ／ 大歯車 (`1.80 kg`) |
| `wooden_gearbox` / `salvaged_gearbox` | 作業台組立 | `t1/power_transmission` | 板×4(`1.60`)＋軸(`0.40`)＋［小歯車×2(`1.80`) または `core:gear`×2(`2.00`)］ | 木製 (`3.80 kg`) ／ 補強 (`4.00 kg`) |
| `wooden_pulley` / `wooden_clutch` | 作業台組立 | `t1/power_transmission` / `fundamentals` | プーリー: 軸+板×2+紐=`1.30` ／ クラッチ: 軸×2+板+柄+紐=`2.10` | プーリー (`1.30 kg`) ／ クラッチ (`2.10 kg`) |
| `waterwheel` / `windmill` | 作業台組立（3×3） | `t1/natural_prime_movers` | 水車: `oak_log`×2+板×4+軸+紐×2=`4.20` ／ 風車: 軸+板×4+`fiber_cloth`×4=`5.60` | 水車 (`4.20 kg`) ／ 風車 (`5.60 kg`) |
| `millstone` / `sawmill` | 作業台組立（3×3） | `t1/rotary_processing` | 石臼: `millstone_disc`×2+軸+板×2+紐=`8.30` ／ 製材機: 板×4+軸+小歯車+礫×2+紐=`5.00` | 石臼 (`8.30 kg`) ／ 製材機 (`5.00 kg`) |
| `mechanical_bellows` / `mechanical_pump` | 作業台組立（3×3） | `t1/rotary_processing` | ふいご: 板×4+軸+布+`ceramic_tube`+紐=`3.50` ／ ポンプ: `hand_pump`+軸+小歯車+板×2+`ceramic_tube`=`4.70` | ふいご (`3.50 kg`) ／ ポンプ (`4.70 kg`) |
| `wooden_crate` / `wooden_chute` | 作業台組立 | `t1/rotary_fundamentals` | 箱: 板×6+紐×2=`2.60` ／ シュート: 板×3+紐×1=`1.30` | 運搬箱 (`2.60 kg`) ／ シュート (`1.30 kg`) |
| `belt_conveyor` ×2 / `mechanical_sorter` ×1 | 作業台組立 | `t1/automated_logistics` | コンベア×2: 板×3+軸×2+`woven_belt`=`2.80` ／ 仕分け器: シュート+板×2+柄+礫+紐=`4.00` | コンベア (`1.40 kg` ×2) ／ 仕分け器 (`4.00 kg`) |
| `damaged_sawmill` / `damaged_storage_crate` 現地修復 | 設置遺物への工具＋部材操作 | `t1/rotary_processing` / `fundamentals` | 製材機: `core:gear`×1 + 板×4 + 紐×2 ／ 保管箱: 板×2 + 紐×2（または `fastener`×1） | 同IDのまま `repaired = true` へ移行 |

### 4.3 研究ツリー（`t1/*`：5ノード・循環ロックなし）

1. **`t1/rotary_fundamentals`（回転機構の基礎）** — 前提: `t0/stoneworking`, `t0/fiberworking` ／ 条件: `timber_board` と `wooden_shaft`（研究不要で台石製作可）の製造実績 → クランク・軸受・平歯車・クラッチ・木箱・シュート解放。
2. **`t1/power_transmission`（変速とベルト伝動）** — 前提: `t1/rotary_fundamentals` ／ 条件: `small_wooden_gear`（または `core:gear`）入手＋回転動力網の運転実績 → 歯車箱・織布ベルト・プーリー解放。
3. **`t1/rotary_processing`（動力加工と送風・揚水）** — 前提: `t1/rotary_fundamentals`, `t0/pottery` ／ 条件: 回転軸での負荷駆動実験（または `damaged_sawmill` 調査）→ 石臼・製材機・`damaged_sawmill` 修復・箱ふいご・動力ポンプ解放。
4. **`t1/natural_prime_movers`（水力と風力の利用）** — 前提: `t1/power_transmission` ／ 条件: 表流水域または屋外風の観測＋ `timber_board` 製造実績 → 木製水車・帆布風車解放。
5. **`t1/automated_logistics`（連続搬送と機械選別）** — 前提: `t1/power_transmission` ／ 条件: `wooden_chute` ＋ `woven_belt` 製造実績 → ベルトコンベア・機械式仕分け器・`damaged_storage_crate` 修復解放。

---

## 5. 他システムとの接続・詰み防止・性能・検証計画

### 5.1 他システムとの接続境界
- **M3 `climate` / `survival`**: `EnvironmentSample` から風ベクトル・気温・気圧・露天判定を受け取る。`mechanical_bellows` が `primitive:hearth` へ強制送風（最大 $0.020\,\mathrm{m^3/s}$）を与えると、炉の燃焼出力と最高到達温度（自然通風 $\sim 1,150\,\mathrm{K} \to$ 送風時最大 $1,420\,\mathrm{K}$）が上昇し、比例して燃料消費率と `CombustionEvent` 排煙（CO/CO₂・熱量）も増加するため、`#137` の室内換気・煙突設計と連動する。
- **有限水源（`#122`・`#123`・`#110`・`#136`）**: 水車は非消費、動力ポンプは `WaterSources` 同一台帳から原子的に減算し、`#136` 動的水位（`Access.headY()`）の変化に対して揚程トルク $\tau_{\mathrm{req}}(H)$ と吸上げ限界が自動追従する。
- **M6 `metallurgy` / `steam` への受け渡し**: `ForcedDraftQuery` を M6 の塊鉄炉・るつぼ炉・鍛冶炉が高温還元条件として利用し、`KineticNetwork` を蒸気機関および旋盤・フライス盤・圧延機が利用する。

### 5.2 詰み防止
- 遺物ゼロでも木・亜麻・礫・粘土・大豆だけで全設備・工具（`wooden_mallet`）・潤滑油（`plant_oil`）を100%自給できる。
- 倒木（`oak_log`）枯渇後も萌芽ヤナギ（`coppice_willow` → 乾燥 `fuelwood`）、亜麻（`flax_crop`）、大豆（`soybean`）により部材・ベルト・潤滑油を永久再生産できる。
- 水辺なしでは風車、無風・暴風・冬季凍結・地下では `hand_crank`（＋1:2減速歯車）で初期加工を継続できる。
- 停止理由（`OVERLOADED` / `UNDERSPEED` / `JAMMED` / `FROZEN` / `DEPLETED` / `NO_FLOW` / `OBSTRUCTED`）を日英両言語で明示する。

### 5.3 性能予算と削減設定
- **定常時の再解析ゼロ**: `KineticNetwork` の BFS 再構築は設置・破壊・クラッチ操作・チャンク境界変化時のみ実行し、定常回転中のグラフ走査は `0` 回（$\omega_0$ 一次式評価 `< 0.5 µs / 網`）。
- **低頻度評価とスリープ**: 風車・水車の環境・水源確認は `100 tick`（`5 REAL秒`）間隔、稼働機械は `20 tick`（`1 REAL秒`）間隔、搬送設備は荷物移動中のみ `10〜20 tick` 間隔とし、空または下流満杯時はスリープ（`0` 呼出し/tick）する。
- **負荷目標**: 8動力網（200ノード）・原動機8基・稼働機械16台・搬送32スパンの同時運転で平均 `< 10 µs/tick`、`p95 < 0.15 ms/tick`（M3/M5統合性能検査 `p95 < 1.0 ms/tick`, `p99 < 3.0 ms/tick` 内）。
- **描画同期**: 角速度 $\omega_0$ 変化時のみ同期して回転角 $\theta(t)$ をクライアント時刻補間し、アニメーション描画距離（既定 `32` B）と簡略化/無効化設定を設ける。

### 5.4 実装分割と検証要件
- **#249（共有契約・回転動力網基盤・伝動機構・人力クランク）**: 一次式エネルギー保存・歯車/ベルト比・奇数歯車閉路 `JAMMED`・過負荷非破壊・全レシピkg収支・テクスチャ規約の単体テスト、クランク＋変速・クラッチ断続とシャーピン保護・保存復元・共通タブ整列のGameTest、共有契約の重点反証。
- **#252（木製水車・帆布風車と気象風速・有限表流水接続、`#249` 後・`#253`/`#254` と並列）＋ #297（河川流水限定・静水 `NO_FLOW` 停止）**: Betz出力・空気密度・風向内積・カットイン/暴風摩耗式・水車2モード出力・静水 `NO_FLOW` 優先順の単体テスト、実 `EnvironmentProvider` 風速変化・屋内遮蔽停止・凍結停止・`DEPLETED` 停止・静水（海・湖・静水脇段差）での `NO_FLOW` 停止・河川段差の生成落水（`LEVEL=8`）対応・水源残量非減算および `DynamicWaterSources` の河道8区間 vs 湖 `L10`/海の `flowing` 判定GameTest。
- **#253（石臼・製材機・箱ふいご・動力ポンプと `damaged_sawmill` 修復、`#249` 後・`#252`/`#254` と並列）**: 加工レシピkg収支・大豆18%搾油・ポンプ揚程トルク/吸上げ限界・ふいご送風炉温収支の単体テスト、無人製粉/製材・`damaged_sawmill` 修復と状態保持回収・ポンプ原子的採水・`hearth` 送風昇温のGameTest。
- **#254（運搬箱・シュート・ベルトコンベア・仕分け器と `damaged_storage_crate` 修復、`#249` 後・`#252`/`#253` と並列）**: 32 kg積載検査・コンベアトルク式・仕分け判定・レシピkg収支の単体テスト、45°シュート滑落と水平非移動・16 Bコンベア一体駆動と満杯停止・2分岐選別・スリープ・箱運搬と放射線透過・保存復元のGameTest。
- **#255（Tier 0〜1設備の自動搬入出統合と一貫ライン・性能検証、`#252`/`#253`/`#254` 後）**: 原木→製材→仕分け→炉燃料供給、大麦/大豆→製粉/搾油の一貫無人ライン、アンロード/再起動での質量・水量保存、および `ThreadCpuClock` 較正付き 200ノード＋16機械＋32搬送の `p95 < 1 ms/tick`, `p99 < 3 ms/tick` 統合性能GameTestとマイルストーン反証。
