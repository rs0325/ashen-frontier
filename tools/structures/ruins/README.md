# 一般半壊建物の外殻制作（#157）

確定（ユーザー承認2026-11-27、施工上限Aは2026-12-01）。5群13基礎×2損傷の制作原稿を保持し、採用18種の標準NBTを共有し、7地域14窓へ81棟を固定配置する。主要施設7件と同じ製品索引へ合成する。

## 入力と権利

LostCities公式リポジトリの1.20ブランチ、固定commit 57714fc033958017276c77270e161488a2c47a52 の建物部品12件を使用する。作者はMcJty / LostCities contributors。リポジトリのMIT Licenseを一次情報で確認し、[原文](upstream/lostcities/LICENSE)をそのまま保存した。[権利・出典・入力版・SHA-256・改変内容](rights.json)を原本と一緒に管理する。LostCities本体のコード・ライブラリ・稼働設備は導入しない。

外部の文字パレットを機械やコンテナへ解決せず、床と外周壁の窓割りだけを抽出する。寸法・切欠き・入口・連続した損傷多角形・床抜け・直下のがれきは[手指定データ](authoring.json)に置く。全セル独立のランダム削除はしない。人工物の寸法は各地域の上限に収める。自然植生、地下室、loot、収納BE、駅・橋脚・鉄塔は追加しない。

R1の登録済み材へ置き換え、部分形状の方向はカタログを照合する。縦向き専用の薄板は壁に使い、屋根は全面材・ハーフで作る。制作する標準NBTはMinecraft 1.21.1 / DataVersion 3955。その入力hashとは別に、外部原本のcommitとhashをrights.jsonへ残す。

## 再生成

既存のStructureTool / StructureConverterとMinecraft標準のNBTを使用する。設定パスはリポジトリのルートから解決する。出力は毎回未作成のディレクトリを指定し、旧出力を上書きしない。

    :world:1.21.1:runStructureConvert -PruinAuthoring=tools/structures/ruins/authoring.json -PruinOutput=build/ruin-sources-new --no-daemon
    :world:1.21.1:test --tests io.github.rs0325.ashenfrontier.structures.RuinSourceWriterTest --no-daemon

出力のinputsは制作用NBTと変換設定、convertedは既存変換器の標準template・manifest・変換レポート、templates.jsonは全変換結果である。既存変換器がID/状態、許諾、禁止物、ペア、断片、索引、標準template往復を検査する。build配下のファイルと実行環境の絶対パスを含む設定/レポートは公開対象にしない。最終索引が参照する18個のNBTだけを製品資産へ移す。未参照8個は制作出力に保持し、製品と署名から外す。

単体検査は5群/13基礎/26損傷の寸法、異なる外殻、入口、がれきの支持、非収納の出力ID、上流原本hashを確認する。地域・保護・実配置・実描画・生成性能の検査の代替ではない。

## 最終配置の再生成

ubuntu-0のashen-remote-verifyから、次のGradle引数を渡す。

    :world:1.21.1:runStructureConvert -PruinPlacement=tools/structures/ruins/placement.json --no-daemon

placement.jsonはD4/D5・水土壌の最終terrain manifest hashに固定する。出力先は未作成のbuild/general-ruins。既存保護入力のobjectsを変更せず、既存索引の一般棟以外を保持して一般棟を合成する。出力dataを製品resourcesへ移し、index/protection/templateのSHA-256を照合する。LF出力。固定マップ地形そのものは再生成・改変しない。地形が更新された場合は先に所有側の正規再生成を終え、新hashで選定をやり直す。

protection.jsonの予約・実列・P1/P2・A1・露出を優先する。#60/#111の施工上限は[共有契約](../../../docs/design/16-m2-ruins.md)に従う。予備地は外接箱まで全高度で保守的に除外する。D4/D5実施工列と徒歩網は水平12Bを全高度で候補除外するため、覆い/頭上を含む本来の3D保護を狭めない。最終地表高の差が2Bを超える候補は採用しない。

[製品配置報告](../../../modules/world/src/main/resources/data/ashen_frontier/structures/earth_002/ruins-report.json)は全14窓の目標/実数/除外理由と各棟の種類・回転・XYZ外接寸法を記録する。M1は起伏/保護のため目標7棟に対し2棟。合計81棟で全7地域を満たす。位置選びだけを制作時の固定乱数で補助し、外殻と損傷輪郭へworld seedや全セル独立乱数を加えない。

earth_002の新規worldのgeneratorにruin_densityを保存する。0=なし、1=各窓の偶数制作番号だけ、2=全制作棟。主要施設は全設定で保持する。欄のない旧worldは0とし、新規一般棟を未生成部へ注入しない。D6の選択画面は確定値を明示して保存する。現行earth_001プリセットは変更しない。

配布jarのMETA-INF/licenses/general-ruinsに原文とrights.jsonを同梱する。制作原稿、実行ログ、build出力は同梱しない。正式な最終一覧と検証範囲は[設計記録](../../../docs/design/ruins-final.md)を参照する。

配置図と一覧はPython 3.12と既存のPillowでreport.pyを実行して再生成する。関連GameTestが書くbuild/ruin-restart/ruin-views.jsonを回収し、report.pyの--viewsへ渡すと、標準NBTの実セル透視も生成する。部分形状はセル包絡として表示し、実描画の確認と区別する。上記のGradle引数もubuntu-0のashen-remote-verifyから渡し、ローカルでは実行しない。

## 保護と入口の検査

RuinProtectionで制作とGameTestの保護読取りを共有する。予約/実列/境界のほか、placements[].xyz、positions、取水/接続/受渡し、採取の支持/頭上・eye→aimの保護も同じ入力から検査する。D4/D5の参照先実列は既存の別読取りを維持する。予約上端側に従来残していた1Bの保守的な候補除外を保つ。

RuinEntranceは原稿の指定入口2列で、床と直外の実衝突形状の支持面差1B以下・頭上2Bを検査し、半段は0.5Bとして扱う。内側は指定入口下側AIRの高さ以下にある床、直外はその床から±1Bの支持面を選び、各面から上2Bの衝突体積を調べる。床の上に1Bの空きと天井がある負例を4方向で拒否し、天井上端を床へ読み替えない。現行81棟は18棟の回転だけを変更して適合させ、位置/寸法/棟数/地域配分は維持した。別の崩落口を入口の代用として採用していない。通常のサバイバルでの全移動操作を確認したという意味ではない。

003の承認済みV3は[固定資料](../comparison-v6/composition-proposal.md)を正本とする。標準362棟・半分174棟・上限362。#188で版別に接続し、この手順の002偶奇選別・保存は変えない。
