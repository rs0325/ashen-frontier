# 主要施設の制作入力

Q1-A（ユーザー承認 2026-11-30）の採用部品だけを収録する。地形・施設アンカー・予約寸法はr20/D5を正本とする。Lost Citiesの文字グリッドとKenneyのOBJは制作時だけ読み、配布jarでは標準NBTだけを使う。

## 出典と改変

個別の入力ハッシュ、固定commit、配布版、権利は`sources.json`、原文の許諾は`sources/*/LICENSE.txt`を参照。Lost CitiesはMIT、Kenney City Kit Industrial 2.0はCC0-1.0。Kenneyのロゴ・テクスチャ・未使用モデルを取り込まない。

- 文字グリッドは既存core建材へ置換し、縮尺・入口・屋根・欠損を変更する。元Modのパレットや機能を再現するものではない。歩行床は全体を支持できる建材とする。
- 採用OBJの面は制作時にブロックへ再構成する。外部モデルの実行時読込みや外部Mod依存はない。
- 温室骨組み・乾いた塩田跡・船台・入口・基礎・斜路は限定的な派生制作。塩や水源・稼働機械を追加しない。
- 標準NBTの`native/*.nbt`を既存の`StructureConverter`と同じ経路で48³以下に分割する。Entity、外部の持物・loot・コマンドは含めない。変換後も標識、静的core設備、遅延lootだけを保持する。

## 再生成

ビルド・検証は`ashen-remote-verify`で行う。リモートの同期先を`<checkout>`として、制作ランへ次を渡す。

```text
:world:1.21.1:runStructureConvert -PmajorFacilities=<checkout>/tools/structures/major-facilities/plan.json --no-daemon
```

`build/major-facilities`へ標準NBT・変換設定・変換結果・実セルと保護目録を書き出す。既存の出力は上書きしない。制作先を確認して退避した後に再生成する。`data/`以下がworldのリソース、`work/<施設>/source.nbt`が`native/<施設>.nbt`に対応する。成果物はLFのJSONとバイナリNBTで照合する。

関連検査は`:world:1.21.1:runMajorFacilityCheck`、全体の正式検証は`build`と`gameTest`。専用検査でも標準のNOISE→FEATURES呼出しと実ProtoChunk・標準templateを使い、別seed/逆順・保存済みFEATURESの再配置防止・水/鉱床の非破壊・栽培床・通行を確認する。クライアントは起動しない。

## 有限資源と後続への引継ぎ

- F1の初期採取物は礫16・火打石8・枯れ枝16・植物繊維20の60点。既存の無衝突の自然採取ブロックを、整数/半段の徒歩線から水平3B以内・高低差1B以内の実地表へ置く。収集後は保存済み生成状態によって再配置しない。M4の最初の道具用であり、T3の未確定BOMを満たしたとは扱わない。
- 一般物資と固定資料の保証枠を別lootテーブルにする。初回開封・倍率・保存済み内容の扱いは#57の既存処理を使う。資料は既存`archive_document`の`field_manual`。共有水336kgと個人15kg/UUIDを含めず、一回配布は#60へ渡す。
- P1は土83/支持82の16面、周囲の通行床は83。開口接面は(-6678,Y84,-8200)、共有水の収納候補は(-6674,Y84,-8194)。安全なシェルターと地上への接続完成は#60。
- P2は土101/支持100の64面。D5の低い既存踏面と頭上を保持し、温室側の通行床を土と同じ高さにする。元の土壌汚染を引き継ぎ、食品適合・灌漑・生育を保証したとは扱わない。
- A1の自然片麻岩(-6460,Y71,-8175)、立ち位置(-6461,Y71,-8175)・支持70とcity_metro接続を貼り替えない。新しい井戸・ポンプ・水面を作らない。

## #157の保護目録

`data/ashen_frontier/structures/earth_002/protection.json`の`objects`を使う。

- `columns`は`[X,Z,minY,maxY]`（Yは両端を含む）。実配置の支持・建材・掘削AIR・入口・設備を連続区間へまとめる。施設の`reservation_xz`は上端を含まない予約であり、全域を掘削する指示ではない。
- `bounds`は`[minX,minY,minZ,maxX,maxY,maxZ]`（両端を含む）。P1/P2とA1の実接面・頭上・接続を含む。
- `horizontal_margin_B`は一般棟との水平離隔。施設/栽培床32B、A1取水16B。地形/徒歩/鉱床/C01の既存保護は`existing_protection`に示すD4/D5の正本も併用する。既存の8B/12B等の余裕を取り消さない。
- 配置索引を合成するときは、施設manifestの`pieces/bounds`との非交差も確認する。標準templateの疎なセルが空いていても、断片の外接箱が重なるものは既存`FacilityPlacement`が拒否する。
- `outline_xz`はP2周囲の予備地（`vertical_scope=all`、全高度を保留）。F2の予約へ切り詰めず保護し、繁殖保全区の具体配置は別承認まで保留する。一般棟候補窓のP1/P2と栽培床を混同しない。
- `access_x_z_support_y`は制作後の取付け路と北方斜路の検査用踏面。床高はブロック支持の基準で、足位置は原則+1B。0.5Bの段差には4B以上の間隔を取り、最終の実形状でも確認する。

外観の実画面確認は、施設種別の判読、欠損と素材の馴染み、温室と土の段差、港湾外装と水際、北方保管庫の入口/覆い、旧鉄道の接続、標識の読みやすさを別途確認する。

## Q2-A（確定・ユーザー承認 2026-12-01）

`initial-deposits.json`の全56セルを変更せず使う。F1の表土だけを粘土16/砂32/砂利8へ置換し、地表高と母岩/既存D5/水を維持する。最終合成後の採掘順序と踏面内の目の位置を`protection.json.resource_access`へ出力する。砂利8セルは既存lootフックで固定回収し、火打石抽選による必須材料の欠落を防ぐ。対象外/earth_001には適用しない。

初期倒木7Bは既存coreのfallen_logを使う。生産量や製法を増やさず適性工具の回収先へ接続する。有限資源の採掘後は保存済みFEATURESへ再配置しない。

採取物67セルの既存配置は`plan.json`のspawnの`initial_gathering`へ固定する。採取証明の修正でセルを選び直さない。採取者は完成D5踏面と取付け路の内側から選び、合成後の衝突形状で足裏の支持と幅0.6B・高さ1.8Bの空間を確認する。支持上面から目高1.62Bを加え、bottom slabはブロックY+0.5を支持上面とする。採取済みセルも各段階の支持・遮蔽判定から除く。

施設の配置候補はD5の制作中心線から求めるが、非破壊対象と実通行検査は固定マップindexの完成済み`walkways[].points_x_z_y`を使う。中心線からの1Bのずれや半段を保つ。初期採取物60セルと倒木7セルの採取順・目と狙いの位置は`protection.json.gathering_access`、材料露出56セルは`resource_access`へ記録する。最終合成後のOUTLINE形状でrayを検査し、GameTestでは同じ位置から通常採掘する。

メモリ計測は既存の `map-render.init.gradle` と `check-memory.json`、`-PwaterMemory=true` を使う。計測専用Agent/ソースは配布jarの実行時依存ではない。

## #60のシェルター完成と合成

`../shelter/controls.json`を同じ制作入口で読み、F1の予約内に寝台・標識・照明・2B幅の地表階段、P1/既存D5側の接続を加える。P1は16面・支持・開口を保持し、北の通路だけ共有壁まで広げる。入力地形の丸めや新しい自然地形を制作しない。既存の素材原文・許諾は一切変更しない。

正規の制作後、次で一般棟81棟を保持したまま共有索引へ合成する。

```text
python tools/structures/major-facilities/assemble.py build/major-facilities
```

`native/*.nbt`、本番の標準NBT、index/protection/ruins-reportの索引SHA-256、shelter.jsonを合わせる。JSONはLF。未参照の旧主要施設断片だけを除去し、一般棟のNBT/manifestを作り直さない。D5接続の実セルは既存F1/引継ぎ保護に収め、#59の32B余裕を接続の外へ足さない。

`check.py`は新しいシェルター経路もD5と同じ完成列・残岩・24B見通し検査へ渡す。ubuntu-0のrunShelterCheckでFEATURES後の支持・頭上・水没・P1照明・共有水と根由来を確認し、coreのGameTestで受領と保存/救済を検査する。実画面の確認は#103後の一覧へ残す。
