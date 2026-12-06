# 原稿の切り出しとV3固定資料（#174）

廃墟は素材回収が目的で、用途・種類による分類はしない。ユーザーの建物を1つの原稿群とし、傾いた原稿も含める。原稿の受領・切り出し・製品取り込みは#188で行う。A原稿・A/B比較は使わない。

## ワールドからの切り出し

ワールド名・対角2点・正面・自由な棟名・使用の了承を受ける。保存・終了したワールドをregionと外部MCCごと作業用コピーへ保全し、原本へ書き込まない。既存runStructureConvertの引数：

- buildingWorld：ワールドの作業用コピー
- buildingCorners：対角2点の絶対XYZをカンマ区切り6値（両端包含）
- buildingFront：north/east/south/west
- buildingName：自由な識別名。小文字英数字・_・-のみ（例：ruin_01-tilted）
- buildingOutput：出力先（既定build/structure-cutouts）

例：./gradlew :world:1.21.1:runStructureConvert -PbuildingWorld=build/world-copy -PbuildingCorners=0,60,0,27,123,23 -PbuildingFront=east -PbuildingName=ruin_01-tilted

ashen-remote-verifyでubuntu-0へ作業用コピーを保全して実行する。出力は棟名.nbtと棟名.json。北正面・北西最下点原点へ正規化し、実寸法・入力hash・開口候補を記録する。同名出力は上書きしない。寸法上限・種類の列挙は設けない。通常EntityはRegionInputの対象外で、ブロックとBlockEntityを読み取る。開口候補は入口の断定や原稿の合否ではない。

## V3固定資料

composition-proposal.json/mdは362候補・半分174・上限362と、中心/半径/σ・固定ID・座標・回転・密度・残骸化の正本。districts-v3.jsonは地区設定で、候補探索ツールや種類別の割当は含めない。

#188で原稿群の実寸法・入口・支持/基礎・施工AIRと敷地制約を照合し、収まる原稿から棟の固定IDハッシュで選ぶ。原稿IDと対応を固定し、seedや列挙/チャンク順に依存させない。不適合候補は理由付き再案。候補のboundsは参考敷地包絡であり、原稿寸法の上限ではない。[ユーザー向け仕様](b-spec.md)に用途・寸法・床Yの表を設けない。
