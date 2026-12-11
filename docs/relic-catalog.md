# 遺物の登録と後続契約

Issue #56の正本入力は`core/src/main/resources/catalog/relics.json`。`nature.json`のID・列は変更せず、同じ`NatureCatalog.Entry`形式で分けている。登録・datagen・素材生成が同じ入力を読む。構成物167ブロック（既存50＋#156の64−#202の健全重複6＋#170の4＋#171の4＋#193の7＋#202の鉄筋2＋#216の14＋#218の20＋#224の8）、旧設備32ブロック、単独Item50（容器3・資料1・簡易工具2を含む）、BlockItem199、計249 Item。

分類は`structure`・`equipment`・`item`。既存列の`behavior`で装飾、非稼働設備、保管・分解材、生活物資、食料、容器、資料、簡易工具を区別する。日用品の着用・医療・飲用効果はM3/M4、食料2品は通常の食事動作のみ。Tier 0〜10の代表群を登録し、Tier 11〜12の完成遺物は含めない。配置先の地域は決定しない。

## 既存機能の利用

登録はDeferredRegister、形状・接続・扉の上下処理とモデル生成はMinecraft/NeoForge標準、破壊適性は`MiningRules`、品質は`NatureProperties.QUALITY`、知識は`ResearchManager.reportKnowledge`を使う。新規依存なし。外装だけは中空モデルと空文脈形状用の専用Blockを使い、選択枠線とエンティティ衝突は他の対象廃墟ブロックと同じフルブロックに統一する（#190）。外部ケイパビリティ・ネットワーク・設備tickerは持たない。

原則として各Itemの`MaterialData`はBと同じ暫定会計単位1 kg。例外として#193の剥離・剥落4系統×3段階（計12種）は残存体積比に応じた段階質量（充実材 0.9 / 0.75 / 0.5 kg、中空 0.75 / 0.5 / 0.35 kg）を、#218の剥離・剥落階段/ハーフ18種は体積比連動の段階質量（階段 0.68 / 0.56 / 0.38 kg、ハーフ 0.45 / 0.38 / 0.25 kg）を、#202の露出鉄筋かご4段階（計4種）は段階質量（0.45 / 0.40 / 0.30 / 0.15 kg）を、#224の鉄骨3サイズ×劣化4段階（計12種）は体積・劣化段階別の段階質量（大 1.00 / 0.90 / 0.75 / 0.50 kg、中 0.50 / 0.45 / 0.38 / 0.25 kg、小 0.25 / 0.22 / 0.18 / 0.12 kg）を持つ。内容物のkg量と容器自身の会計質量は別であり、実体積から求めた質量ではない。未調査の硬度・密度・比熱等は設定しない。新しい現実の物性値の採用はなく、追加のドメイン知識・出典はない。

## 回収と配置

64追加ID・形状・原稿セル・画像・回収・工具の[全件対応表](ruin-materials.md)はカタログから再生成する。

**劣化建材追加は確定（ユーザー承認 2026-11-27、#156）。** 64追加行はshapeで標準/固定部分形状を選び、木はaxe・他はpickaxe、lootにも同じ工具条件を付けて自身を一回回収する。既存行の適性/回収は、後述の床壁代表化・#193の剥離剥落12種・#202の全構成物工具条件統一および露出鉄筋4段階の直接回収を除いて不変。全件表・38外観分類・保存契約は[設計16](design/16-m2-ruins.md)。既存行のshape未指定は従来形状を表す。

- `RelicCatalog.entries()` / `require(String)`で分類・回収先・担当ドメイン・用途を読む。未知IDは制作エラー。
- RelicCatalog.entries()は旧IDを含む全登録を返す。新規の一覧・003制作ではisLegacyWall(String)がtrueのIDを除く。クリエイティブタブ（`building_blocks` / `natural_blocks` / `functional_blocks` / `tools` / `food` / `materials` の6タブ構成）とJEI/EMIの一覧は `RelicCatalog.isLegacy(String)` がtrueの18IDを除外し、`CoreCreativeTab` で建築ブロックを「素材系統 → 劣化段階（健全→風化→ひび→軽度→中度→重度→がれき） → 形状」順で整列する。機能Mod（`primitive` 等）は `BuildCreativeModeTabContentsEvent` 経由で共通6タブへ順序付き追加する。
- #169の代表材は既存の{concrete,reinforced_concrete,corroded_steel,firebrick,insulation,chemical_tile,shielding,composite}_floor。表示名から用途を外す。対応する旧*_wallは登録・モデル・BlockItem・保存・設置を維持し、pickaxeで代表材1個へ回収する。硬さ2.0・素材会計1 kgをそろえ、階段/半段/柵/破断材は統合しない。全件対応表に8組の日英名も掲載する。
- 旧earth_002の施工列・同梱NBT・生成原稿と署名は保持する。旧IDの自動変換、追加レシピ、所持品走査は行わない。共通16px画像の変更は旧worldにも反映される。非GitHub配布は未確認。
- `RelicContent.block(String)` / `item(String)`は登録後に呼ぶ。共有名前空間は`ashen_frontier`。
- 全32設備は`damaged_*`のまま、core所有の`RelicEquipmentEntity`（type: `ashen_frontier:relic_equipment`）を保持する。状態は水平向きのみ。後続は別IDへ置換せず機能を足す。
- 設備は`needs_simple_tool`ブロックタグ、`stone_hammer`と`simple_wrench`は`simple_tools`Itemタグ。一般の回収は適正工具でブロックを破壊する1回だけ。追加の右クリック回収やBE削除時のドロップを作らない。lootにも工具条件を設け、爆発等の工具なし回収を防ぐ。
- 構成物（`kind == "structure"`）は全件へ採掘工具条件（木系 `#ashen_frontier:wood_tools`、その他 `#ashen_frontier:rock_tools`）を統一付与する（#202）。扉は下半分から1個、二重ハーフは2個を回収する。階段・ハーフ、フルブロック劣化ガラス4種（`{clear,clouded,cracked,broken}_glass`、`RuinGlassBlock`、相互面カリング・`cutout`・3D `display_block`）、および6方向3D接続・H形断面の中・小鉄骨8種（`{intact,weathered,pitted,section_loss}_{medium,small}_steel_beam`、`RuinSteelFrameBlock`、各128状態・64形状キャッシュ・`waterlogged`・`uvlock=true`・`DETAIL` 3D H形縦柱インベントリ）は `RelicCatalog.textureId(String)` で母材・対応板ガラス・大鉄骨のテクスチャ（鋼材4段階は `inset=0.14` 切り出し＋周期シームレス化済み）を共有して重複PNGを持たない（#202・#216・#224・#232）。未リリースかつ同梱NBTで未使用の `intact_{concrete,reinforced_concrete}{,_stairs,_slab}` 6 IDは#202で代表材（`{concrete,reinforced_concrete}_{floor,stairs,slab}`）へ統合削除し、`tools/structures` の `StructureInput` で自動正規化する（#216でバニラガラス・色付きガラス・板ガラスの自動正規化も追加）。
- 柵・扉・階段・ハーフはカタログからMinecraft標準のBlock/Itemタグ（`fences`・`doors`・`stairs`・`slabs`）も生成する。4種類の柵は非木製の同族として相互接続する。「壁」は全面の壁材Blockなので低いWallBlock用の`walls`には入れず、窓はIronBarsBlockの型による接続を使う。
- `recovery`は一般回収時に1個得るItem ID。loot倍率・初回開封・内部インベントリはG2の責務。保管容器は現時点では非稼働の外観であり、収納GUIやランダムlootを持たない。

## 立体鉄筋かご4段階・剥離3段階（#170・#186・#190・#193・#202）

新4IDはIssueの仮IDをそのまま採用し、#202で露出鉄筋かごを4段階（`exposed` / `corroded` / `thinned` / `broken`）へ拡張して旧IDとの[対応表](ruin-materials.md)を生成する。旧露出2種・RC2種は同じ登録・水平facing・見た目モデル・自身回収のまま保存でき、新一覧・003制作からだけ除外する。isLegacy(String)はV1の旧wallも含めた一覧用判定で、isLegacyWall(String)の壁専用契約は変えない。entries()/require()は旧IDも返す。

モデルはRuinGeometryの16分割整数boxから外面を抽出して生成し、露出鉄筋4種・剥離RC3種はcutout・6方向facingとする。鉄筋は`exposed`・`corroded`が各軸2×2本の井桁（太さ2px、横断座標3〜5/11〜13px、12box）、`thinned`が奥側 `z=11..16` を2pxに保ち露出側を細径化（16box）、`broken`が露出側 `z=0..6` で破断・欠落した非対称形状（14box以内）。剥離RCは軽度（母材16box・露出鉄筋0、`lightly_spalled_reinforced_concrete_mesh`）・中度・重度（不規則な段状母材16box＋鉄筋12box、計28box）の3段階とし、無筋コンクリート・中空ブロック・普通レンガ積みも軽度/中度/重度の3段階（各母材16box・6方向facing）へ拡張する（計12種）。重複共面・内部面を除いたquad上限は露出/腐食/破断168・断面減少180、剥離RC軽度48/中度110/重度175、その他欠損材47〜58。選択枠線（`getShape`）とエンティティ文脈の衝突形状（`getCollisionShape`）は対象廃墟ブロック（6方向17種・遺物鉄骨4種・中空外装8種・`RelicContent` の部分形状24種の計53種）でフルブロック（`Shapes.block()`）に統一し、空文脈の形状・視界形状・`noOcclusion()`・採光・既存の接続契約を保つ（#190・#193・#202）。板ガラス4種・旧窓4種（`IronBarsBlock` 系列）はバニラ板ガラスと同じく接続状態に応じた細い形状を保つ（#195）。

露出鉄筋かご4段階（#202・案A）は硬さ2.0、pickaxe適性、段階質量（0.45 / 0.40 / 0.30 / 0.15 kg）とし、ツルハシ採掘時に `steel_scrap`（3 / 2〜3 / 2 / 1個）を直接ドロップする。剥離・剥落12種（#193・案A）は硬さ2.0、pickaxe適性、段階質量（充実材 0.9 / 0.75 / 0.5 kg、中空 0.75 / 0.5 / 0.35 kg）とし、ツルハシ採掘時に母材がれき（軽度3・中度2・重度1、中空は軽度2・中度1〜2・重度1）と鉄筋コンクリートの`steel_scrap`（中度50%・重度1個確定）を直接ドロップする。BlockEntity/tick/接触傷害・強度・動的崩壊・新スクラップ・保存自動移行は加えない。earth_002の原稿・同梱資産と署名は保持し、1棟原則64格子セル以内の配置は4段階合計で後続003制作へ引き継ぐ。

## 容器と資料

- `RelicProperties.container(String, ResourceLocation, double)`は配置・loot・初期配布向け。水/油はBの品質IDを検査し、試薬は名前空間付き試薬IDを指定する。内容量は正の有限値kg。
- 品質は`ashen_frontier:quality_profile`、量は`ashen_frontier:content_mass_kg`、試薬は`ashen_frontier:reagent`、資料は`ashen_frontier:document`。品質・量・試薬・資料が違うItemStackは同じスタックとして扱わない。
- 通常の容器Itemは暫定配布単位1 kgで、水は`clean_water`、油は`light_low_sulfur_crude_oil`、試薬は物性未確定の`archived_reagent`。配置側は上記factoryで必要な品質・量を明示する。試薬名は成分や安全性の確定を意味しない。
- `RelicProperties.document(ResourceLocation)`で資料を作る。通常の資料Itemは`ashen_frontier:field_manual`。使用するとサーバーから所属チームの知識へIDを記録し、消費しない。資料を捨ててもチーム知識を失わない。初期資料の具体的内容と配布保証はJで設定する。

### 採取の判断

採水・採油・開封操作はF/M4へ引き継ぐ。M2の自然水域には容量kg・有限水源消費・元の海域マスク限定補給の責務があり、汎用の容器Itemだけでは正しく完結しない。BのmB量をkgへ換算する密度条件も未確定。今回は任意の換算値やクライアント側の採取を追加せず、密封済みの品質・量を保存する契約までを実装する。Fで採取を完成させる場合も、指定sourceの消費・海域補給・容器更新をサーバーで一体処理する。M4の汲上げ・浄水と混同しない。バニラのバケツ採取禁止を維持する。

## G2・H・I・Jへの引継ぎ

#157は#156と#102のmerge後に、relics.jsonの最終ID/shape/spriteと登録APIを参照して一般外殻を変換する。新材は非BE・静的で、初回loot/新設備を持たない。D5に新材を差し込まない。

G2はカタログの`behavior`と上記容器・資料factoryを使って有限lootを組む。生活消耗品倍率は資料・初期配布保証と分離して設計する。Hは構成物の形状ID、Iは設備本体と`recovery`・`domain`を参照してテンプレートを作り、BE付き設備と生きたEntityを混同しない。Jは簡易工具2品と品質・kg量・資料IDを明示した初期物資を配る。新しいID一覧を別に増やさず、カタログから照合する。

## 素材

#156の原稿40面・プロンプト・指定画素の手調整・16px再生成はtools/relic-assets/ruins-source-atlas.png、ruins-prompt.txt、ruins.pyとgenerate.py。建材の形状間で同じ材質図柄を共有し、全249件のpreview.pngで確認する。

組込みGPT imageの原本・プロンプト・Pillow変換・市松背景の確認シートは`tools/relic-assets/`。Itemは50品それぞれ異なる図柄で、縮小前に原本のマゼンタ背景を除去する。構成物の材質は形状間で共有する。基本16px、設備は全面を筐体で埋めた32pxの前面・側面・上面を持つ。設備の各面は`equipment-preview.png`でも確認できる。外部素材の転載なし。登録・形状モデル・翻訳・loot・材料データは`:core:1.21.1:runData`で生成し、`.cache/`を除いてGit管理する。
