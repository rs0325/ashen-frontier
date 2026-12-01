# 一般半壊建物の外殻制作（#157）

承認日2026-11-27。5群13基礎×2損傷の制作段階。配置・密度・地域別の最終表は未確定であり、製品マップへはまだ同梱しない。

## 入力と権利

LostCities公式リポジトリの1.20ブランチ、固定commit 57714fc033958017276c77270e161488a2c47a52 の建物部品12件を使用する。作者はMcJty / LostCities contributors。リポジトリのMIT Licenseを一次情報で確認し、[原文](upstream/lostcities/LICENSE)をそのまま保存した。[権利・出典・入力版・SHA-256・改変内容](rights.json)を原本と一緒に管理する。LostCities本体のコード・ライブラリ・稼働設備は導入しない。

外部の文字パレットを機械やコンテナへ解決せず、床と外周壁の窓割りだけを抽出する。寸法・切欠き・入口・連続した損傷多角形・床抜け・直下のがれきは[手指定データ](authoring.json)に置く。全セル独立のランダム削除はしない。人工物の寸法は各地域の上限に収める。自然植生、地下室、loot、収納BE、駅・橋脚・鉄塔は追加しない。

R1の登録済み材へ置き換え、部分形状の方向はカタログを照合する。縦向き専用の薄板は壁に使い、屋根は全面材・ハーフで作る。制作する標準NBTはMinecraft 1.21.1 / DataVersion 3955。その入力hashとは別に、外部原本のcommitとhashをrights.jsonへ残す。

## 再生成

既存のStructureTool / StructureConverterとMinecraft標準のNBTを使用する。設定パスはリポジトリのルートから解決する。出力は毎回未作成のディレクトリを指定し、旧出力を上書きしない。

    .\gradlew.bat :world:1.21.1:runStructureConvert "-PruinAuthoring=tools/structures/ruins/authoring.json" "-PruinOutput=build/ruin-sources-new" --no-daemon
    .\gradlew.bat :world:1.21.1:test --tests io.github.rs0325.ashenfrontier.structures.RuinSourceWriterTest --no-daemon

出力のinputsは制作用NBTと変換設定、convertedは既存変換器の標準template・manifest・変換レポート、templates.jsonは全変換結果である。既存変換器がID/状態、許諾、禁止物、ペア、断片、索引、標準template往復を検査する。build配下のファイルと実行環境の絶対パスを含む設定/レポートは公開対象にしない。採用するNBTだけを最終配置確定後に製品資産へ移す。

単体検査は5群/13基礎/26損傷の寸法、異なる外殻、入口、がれきの支持、非収納の出力ID、上流原本hashを確認する。地域・保護・実配置・実描画・生成性能の検査の代替ではない。

## 最終配置の開始待ち

#157の「保護入力が未確定の部分は選定を進めない」に従う。D5はF1/F2の予約・接面・候補余地を渡しているが、繁殖保全区の具体位置/保護、拡張栽培床の確定、#123の採水接面は、その予約を最終配置と読み替えない。

これらの保護範囲を受け取ってから、14候補窓の1B実列照合、既存manifestへの統合、密度保存、回収後非復活、全体検証・性能・描画確認を進める。7地域に最低1棟の保証を、未確認の位置で完了扱いにしない。
