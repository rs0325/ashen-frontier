# 一般半壊建物：earth_002の履歴とearth_003のV3配置

状態：earth_002は確定した配置履歴（2026-11-27、施工上限2026-12-01）。earth_003のV3設計は確定（2026-12-06承認）、製品実装は#188。

earth_002は標準81棟・半分44棟・0棟と主要7施設を保持する。旧176棟・14窓・M1不足5棟は002の履歴で003には適用しない。

## earth_003 V3【確定・2026-12-06承認】

標準は既存81＋追加281＝362棟（残骸化31棟を含む）、密度0/半分/標準は0/174/362棟。主要7施設は別枠で全設定に保持し、標準の全建物は369件。一般棟のハード上限は362棟、未配分枠は0。旧003案の145棟・176棟上限と18矩形窓の割当を廃止する。

半分は標準集合を再探索せず、同じ密度場pを0.5倍する条件付き間引き。旧81棟は基底p=1、追加281棟はV3で採択済みの固定母集団とする。固定IDのUTF-8文字列「earth_003/v3/density/」＋IDのSHA-256先頭8byteをunsigned big-endian整数hとし、u=h/2^64を倍率0/0.5/1と比較する。u<倍率を採択し、半分は174棟（旧36＋追加138）。半分の期待強度は0.5pで、位置・向き・寸法は変えない。固定ID一覧も保存し、181棟に丸めない。旧001/002の偶数制作番号選別と保存は変更せず、003だけ別Issueで接続する。

|地区|中心X,Z|半径R / σ (B)|追加候補数|
|---|---|---|---:|
|U1|-7130, -8115|180 / 145|37|
|U2|-7513, -8139|160 / 130|34|
|I1|-6049, -6339|140 / 110|59|
|I2|-5452, -6905|150 / 120|54|
|M1|-8255, -9464|80 / 70|0|
|M2|-11515, -11124|110 / 100|27|
|P1|-4346, -5127|100 / 85|20|
|P2|-4292, -5708|130 / 100|50|

【確定・2026-12-06追加決定】廃墟の主目的は素材の回収。用途・建物種類を区別せず、ユーザーの建物を自由な大きさ・数・形の1つの原稿群として扱う。傾いた原稿も同じ群へ含める。種類別の比率・割当・寸法表は廃止する。正面には入口を設け、棟名は識別用の自由な名前とする。

#188で各原稿の実寸法・入口・回転・支持/基礎・AIRを含む施工体積と候補敷地を照合する。敷地に収まる原稿から棟の固定IDハッシュで選び、原稿IDと選択対応を固定してworld seed・列挙/チャンク順に依存させない。収まる原稿がない候補は理由付き再案に戻す。寸法に上限は設けず、壁間・道路・保護・基礎2B以内の制約は維持する。候補boundsは探索時の参考敷地包絡であり、原稿の寸法上限ではない。

実装入力の正本は[固定配置JSON](../../tools/structures/comparison-v6/composition-proposal.json)と[資料契約](../../tools/structures/comparison-v6/composition-proposal.md)。362件の固定ID・参考敷地のXYZ包絡・回転・密度・半分ID・残骸化を保存し、画像・表示用の全密度標本・試行ログ・アーカイブは公開しない。

納屋7棟は基礎だけ、住宅系22棟と北方宿舎2棟は基礎と壁の一部を残す。31棟の位置と1棟の数え方を維持し、新規追加として数えない。原稿の実寸法・入口・回転・基礎・AIRを含む施工体積を再照合し、不適合候補は理由付き再案とする。無断移動・保護縮小・基礎2B超で穴埋めしない。製品反映は#188で、今回の承認は002置換・既定版切替を含まない。

地形輪郭・密度式・性能概算は[設計16](16-m2-ruins.md)を参照。以下の002の一覧・図・旧署名を保持し、今回の設計反映で002の資産を更新しない。

## earth_002の配置履歴

![実データ配置図](images/ruins-final.png)

この図は最終地域ラスター・D5実歩行列と製品配置報告から作る。黒記号は識別のため拡大しており実寸ではない。GPT概略図とは区別する。正確な寸法と高さは以下の両端包含XYZで確認する。

![集合住宅・倉庫・北寒冷小棟の標準NBT実セル透視](images/ruins-final-cells.png)

透視図はGameTestが標準NBTから読んだ実セルを示す。部分形状はセルの外接包絡で描いている。実ゲームのテクスチャ・cutout・衝突・FPSの確認ではない。

## 14窓の採否

|窓|承認上限|目標|採用|候補の除外件数（先に検出した理由）|
|---|---:|---:|---:|---|
|U1|28|14|14|{'d4_d5': 8, 'facility_or_reserved': 1, 'relief': 54, 'spacing': 27, 'window': 5}|
|U2|20|10|10|{'relief': 1, 'spacing': 5, 'window': 1}|
|A1|16|8|8|{'spacing': 5, 'window': 2}|
|A2|12|6|6|{'facility_or_reserved': 3, 'relief': 2, 'spacing': 6, 'window': 7}|
|M1|14|7|2|{'d4_d5': 6, 'relief': 30698, 'spacing': 4124, 'unfilled_target': 5, 'window': 3657}|
|M2|10|5|5|{'relief': 1, 'spacing': 1}|
|D1|7|3|3|{'d4_d5': 2, 'relief': 5, 'window': 6}|
|D2|5|2|2|{'relief': 53, 'spacing': 1}|
|I1|18|9|9|{'relief': 3, 'spacing': 10, 'window': 8}|
|I2|14|7|7|{'relief': 2}|
|P1|14|7|7|{'d4_d5': 3, 'region': 4, 'relief': 7, 'spacing': 10, 'window': 10}|
|P2|10|5|5|{'spacing': 1}|
|N1|5|2|2|{'glacier_or_snow_valley': 72, 'region': 82, 'relief': 396, 'spacing': 9, 'window': 374}|
|N2|3|1|1|{'relief': 177}|

relief=地表差2B超、spacing=間隔/都市群、window=窓外、region=地域違い、facility_or_reserved=確定保護、d4_d5=既存施工/徒歩列、glacier_or_snow_valley=G01/雪谷。除外件数は候補試行数で、独立した敷地数ではない。

## 最終棟一覧

外壁間隔は平面外接箱の隙間のユークリッド距離。都市群以外は同じ窓内で最も近い棟、都市群は同じ群の最小値を示す。孤立した1棟の窓は—。

|ID末尾|地域|種類・損傷|回転|最小XYZ → 最大XYZ|幅×奥行×高さB|最近外壁間隔B|都市群|
|---|---:|---|---|---|---|---:|---:|
|u1/000|1|row_house / side_collapse|NONE|[-7267, 129, -8431] → [-7254, 136, -8420]|14×12×8|25.18|0|
|u1/001|1|row_house / roof_floor_break|CLOCKWISE_90|[-7271, 127, -8390] → [-7260, 134, -8377]|12×14×8|23.00|0|
|u1/002|1|apartment / side_collapse|COUNTERCLOCKWISE_90|[-7300, 124, -8355] → [-7285, 136, -8340]|16×16×13|15.00|0|
|u1/003|1|repair_shop / roof_floor_break|CLOCKWISE_90|[-7228, 132, -8446] → [-7219, 139, -8435]|10×12×8|25.18|0|
|u1/004|1|row_house / side_collapse|CLOCKWISE_180|[-7269, 126, -8353] → [-7256, 133, -8342]|14×12×8|15.00|0|
|u1/005|1|row_house / roof_floor_break|CLOCKWISE_90|[-7136, 124, -8122] → [-7125, 131, -8109]|12×14×8|22.80|1|
|u1/006|1|apartment / side_collapse|COUNTERCLOCKWISE_90|[-7129, 116, -8078] → [-7114, 128, -8063]|16×16×13|22.00|1|
|u1/007|1|repair_shop / roof_floor_break|NONE|[-7166, 117, -8094] → [-7155, 124, -8085]|12×10×8|19.00|1|
|u1/008|1|row_house / side_collapse|CLOCKWISE_180|[-7165, 115, -8065] → [-7152, 122, -8054]|14×12×8|19.00|1|
|u1/009|1|row_house / roof_floor_break|NONE|[-7080, 116, -8084] → [-7067, 123, -8073]|14×12×8|33.00|1|
|u1/010|1|apartment / side_collapse|NONE|[-6767, 100, -8107] → [-6752, 112, -8092]|16×16×13|17.46|2|
|u1/011|1|repair_shop / roof_floor_break|CLOCKWISE_90|[-6732, 101, -8108] → [-6723, 108, -8097]|10×12×8|19.00|2|
|u1/012|1|row_house / side_collapse|CLOCKWISE_90|[-6747, 101, -8074] → [-6736, 108, -8061]|12×14×8|17.46|2|
|u1/013|1|row_house / roof_floor_break|CLOCKWISE_90|[-6782, 100, -8055] → [-6771, 107, -8042]|12×14×8|23.54|2|
|u2/000|1|row_house / side_collapse|COUNTERCLOCKWISE_90|[-7557, 111, -8176] → [-7546, 118, -8163]|12×14×8|28.30|0|
|u2/001|1|row_house / roof_floor_break|NONE|[-7568, 114, -8131] → [-7555, 121, -8120]|14×12×8|22.00|0|
|u2/002|1|apartment / side_collapse|COUNTERCLOCKWISE_90|[-7521, 111, -8147] → [-7506, 123, -8132]|16×16×13|28.30|0|
|u2/003|1|repair_shop / roof_floor_break|CLOCKWISE_180|[-7603, 116, -8146] → [-7592, 123, -8137]|12×10×8|23.54|0|
|u2/004|1|row_house / side_collapse|CLOCKWISE_180|[-7565, 115, -8097] → [-7552, 122, -8086]|14×12×8|22.00|0|
|u2/005|1|row_house / roof_floor_break|COUNTERCLOCKWISE_90|[-7402, 111, -8167] → [-7391, 118, -8154]|12×14×8|14.00|1|
|u2/006|1|apartment / side_collapse|NONE|[-7408, 111, -8139] → [-7393, 123, -8124]|16×16×13|14.00|1|
|u2/007|1|repair_shop / roof_floor_break|COUNTERCLOCKWISE_90|[-7366, 111, -8147] → [-7357, 118, -8136]|10×12×8|24.74|1|
|u2/008|1|row_house / side_collapse|CLOCKWISE_180|[-7395, 113, -8195] → [-7382, 120, -8184]|14×12×8|16.00|1|
|u2/009|1|row_house / roof_floor_break|NONE|[-7427, 113, -8213] → [-7414, 120, -8202]|14×12×8|18.97|1|
|a1/000|2|farmhouse / side_collapse|CLOCKWISE_90|[-5377, 137, -8847] → [-5366, 144, -8834]|12×14×8|43.00|0|
|a1/001|2|barn / roof_floor_break|COUNTERCLOCKWISE_90|[-5322, 134, -8834] → [-5311, 141, -8819]|12×16×8|32.53|0|
|a1/002|2|barn / side_collapse|NONE|[-5287, 133, -8795] → [-5272, 140, -8784]|16×12×8|32.53|0|
|a1/003|2|greenhouse_annex / roof_floor_break|CLOCKWISE_90|[-5302, 134, -8744] → [-5293, 141, -8733]|10×12×8|39.32|0|
|a1/004|2|farmhouse / side_collapse|CLOCKWISE_90|[-5444, 137, -8851] → [-5433, 144, -8838]|12×14×8|45.00|0|
|a1/005|2|barn / roof_floor_break|COUNTERCLOCKWISE_90|[-5486, 138, -8795] → [-5475, 145, -8780]|12×16×8|51.61|0|
|a1/006|2|barn / side_collapse|CLOCKWISE_180|[-5496, 137, -8890] → [-5481, 144, -8879]|16×12×8|45.00|0|
|a1/007|2|greenhouse_annex / roof_floor_break|CLOCKWISE_180|[-5212, 133, -8727] → [-5201, 140, -8718]|12×10×8|80.16|0|
|a2/000|2|farmhouse / side_collapse|CLOCKWISE_180|[-5651, 104, -8012] → [-5638, 111, -8001]|14×12×8|74.00|0|
|a2/001|2|barn / roof_floor_break|CLOCKWISE_180|[-5574, 108, -7949] → [-5559, 115, -7938]|16×12×8|52.09|0|
|a2/002|2|barn / side_collapse|COUNTERCLOCKWISE_90|[-5470, 109, -7971] → [-5459, 116, -7956]|12×16×8|88.20|0|
|a2/003|2|greenhouse_annex / roof_floor_break|NONE|[-5639, 106, -7926] → [-5628, 113, -7917]|12×10×8|47.51|0|
|a2/004|2|farmhouse / side_collapse|NONE|[-5591, 110, -7885] → [-5578, 117, -7874]|14×12×8|47.51|0|
|a2/005|2|barn / roof_floor_break|NONE|[-5536, 111, -7800] → [-5521, 118, -7789]|16×12×8|83.73|0|
|m1/000|3|mine_office / side_collapse|CLOCKWISE_90|[-8262, 389, -9471] → [-8249, 395, -9458]|14×14×7|56.30|0|
|m1/003|3|mine_office / roof_floor_break|NONE|[-8195, 363, -9504] → [-8182, 369, -9491]|14×14×7|56.30|0|
|m2/000|3|mine_office / side_collapse|NONE|[-11471, 112, -11151] → [-11458, 118, -11138]|14×14×7|38.33|0|
|m2/001|3|worker_dormitory / roof_floor_break|CLOCKWISE_90|[-11521, 108, -11132] → [-11510, 118, -11117]|12×16×11|35.81|0|
|m2/002|3|workshop / side_collapse|CLOCKWISE_90|[-11488, 109, -11087] → [-11475, 115, -11072]|14×16×7|35.81|0|
|m2/003|3|mine_office / roof_floor_break|CLOCKWISE_180|[-11470, 106, -11027] → [-11457, 112, -11014]|14×14×7|44.18|0|
|m2/004|3|worker_dormitory / side_collapse|CLOCKWISE_180|[-11606, 110, -11156] → [-11591, 120, -11145]|16×12×11|70.04|0|
|d1/000|4|mine_office / side_collapse|COUNTERCLOCKWISE_90|[-8052, 143, -5909] → [-8039, 149, -5896]|14×14×7|117.00|0|
|d1/001|4|warehouse / roof_floor_break|CLOCKWISE_90|[-8062, 144, -5778] → [-8049, 151, -5763]|14×16×8|117.00|0|
|d1/002|4|row_house / side_collapse|COUNTERCLOCKWISE_90|[-8216, 138, -5783] → [-8205, 145, -5770]|12×14×8|142.00|0|
|d2/000|4|mine_office / side_collapse|CLOCKWISE_90|[-8564, 150, -6873] → [-8551, 156, -6860]|14×14×7|149.16|0|
|d2/001|4|warehouse / roof_floor_break|CLOCKWISE_90|[-8515, 140, -6714] → [-8502, 147, -6699]|14×16×8|149.16|0|
|i1/000|5|small_factory / side_collapse|CLOCKWISE_180|[-6009, 107, -6285] → [-5994, 119, -6270]|16×16×13|42.80|0|
|i1/001|5|warehouse / roof_floor_break|NONE|[-6057, 108, -6346] → [-6042, 115, -6333]|16×14×8|30.08|0|
|i1/002|5|warehouse / side_collapse|CLOCKWISE_90|[-6086, 110, -6305] → [-6073, 117, -6290]|14×16×8|24.00|0|
|i1/003|5|mine_office / roof_floor_break|CLOCKWISE_90|[-6079, 109, -6405] → [-6066, 115, -6392]|14×14×7|32.00|0|
|i1/004|5|small_factory / side_collapse|NONE|[-6033, 108, -6391] → [-6018, 120, -6376]|16×16×13|30.08|0|
|i1/005|5|warehouse / roof_floor_break|NONE|[-6051, 109, -6235] → [-6036, 116, -6222]|16×14×8|29.68|0|
|i1/006|5|warehouse / side_collapse|NONE|[-6092, 109, -6265] → [-6077, 116, -6252]|16×14×8|24.00|0|
|i1/007|5|mine_office / roof_floor_break|COUNTERCLOCKWISE_90|[-5986, 107, -6389] → [-5973, 113, -6376]|14×14×7|31.00|0|
|i1/008|5|small_factory / side_collapse|CLOCKWISE_90|[-5963, 106, -6435] → [-5948, 118, -6420]|16×16×13|31.32|0|
|i2/000|5|small_factory / side_collapse|COUNTERCLOCKWISE_90|[-5460, 100, -6913] → [-5445, 112, -6898]|16×16×13|33.00|0|
|i2/001|5|warehouse / roof_floor_break|CLOCKWISE_90|[-5417, 95, -6846] → [-5404, 102, -6831]|14×16×8|36.01|0|
|i2/002|5|warehouse / side_collapse|CLOCKWISE_90|[-5411, 102, -6913] → [-5398, 109, -6898]|14×16×8|33.00|0|
|i2/003|5|mine_office / roof_floor_break|CLOCKWISE_180|[-5369, 94, -6814] → [-5356, 100, -6801]|14×14×7|37.58|0|
|i2/004|5|small_factory / side_collapse|NONE|[-5435, 104, -6985] → [-5420, 116, -6970]|16×16×13|56.57|0|
|i2/005|5|warehouse / roof_floor_break|NONE|[-5469, 96, -6861] → [-5454, 103, -6848]|16×14×8|28.00|0|
|i2/006|5|warehouse / side_collapse|COUNTERCLOCKWISE_90|[-5511, 97, -6867] → [-5498, 104, -6852]|14×16×8|28.00|0|
|p1/000|6|warehouse / side_collapse|CLOCKWISE_180|[-4402, 107, -5067] → [-4387, 114, -5054]|16×14×8|33.29|0|
|p1/001|6|warehouse / roof_floor_break|CLOCKWISE_90|[-4434, 106, -5111] → [-4421, 113, -5096]|14×16×8|33.29|0|
|p1/002|6|row_house / side_collapse|CLOCKWISE_90|[-4352, 100, -5134] → [-4341, 107, -5121]|12×14×8|41.68|0|
|p1/003|6|mine_office / roof_floor_break|COUNTERCLOCKWISE_90|[-4309, 104, -5212] → [-4296, 110, -5199]|14×14×7|65.00|0|
|p1/004|6|warehouse / side_collapse|COUNTERCLOCKWISE_90|[-4230, 102, -5203] → [-4217, 109, -5188]|14×16×8|65.00|0|
|p1/005|6|warehouse / roof_floor_break|CLOCKWISE_180|[-4319, 103, -5084] → [-4304, 110, -5071]|16×14×8|41.68|0|
|p1/006|6|row_house / side_collapse|CLOCKWISE_90|[-4410, 100, -5165] → [-4399, 107, -5152]|12×14×8|41.23|0|
|p2/000|6|warehouse / side_collapse|CLOCKWISE_180|[-4378, 98, -5677] → [-4363, 105, -5664]|16×14×8|29.00|0|
|p2/001|6|warehouse / roof_floor_break|NONE|[-4300, 96, -5715] → [-4285, 103, -5702]|16×14×8|37.00|0|
|p2/002|6|row_house / side_collapse|CLOCKWISE_180|[-4247, 99, -5703] → [-4234, 106, -5692]|14×12×8|37.00|0|
|p2/003|6|mine_office / roof_floor_break|CLOCKWISE_180|[-4421, 98, -5686] → [-4408, 104, -5673]|14×14×7|29.00|0|
|p2/004|6|warehouse / side_collapse|COUNTERCLOCKWISE_90|[-4218, 101, -5654] → [-4205, 108, -5639]|14×16×8|39.92|0|
|n1/000|7|cold_dormitory / side_collapse|CLOCKWISE_90|[-6775, 108, -13998] → [-6764, 115, -13987]|12×12×8|109.22|0|
|n1/001|7|cold_store / roof_floor_break|COUNTERCLOCKWISE_90|[-6894, 106, -13979] → [-6885, 113, -13968]|10×12×8|109.22|0|
|n2/000|7|cold_dormitory / side_collapse|COUNTERCLOCKWISE_90|[-6012, 178, -13412] → [-6001, 185, -13401]|12×12×8|—|0|

## 版・保護・権利

地形manifest SHA-256: 322f5760e8da7e94b8d2aa3d38534529929d17b7e8b34687f76cc93f65be04a0。地形資産は変更しない。

- structures/earth_002/index.json: d19c6884c9342f533c69d8da9c7af323dd633cc7584e538f371b8f8040c80308
- structures/earth_002/protection.json: fb1b1766ff27b1614a2541dc7c94d5eb8c84e1de20e4f41cb7e728b5ff7a3a86
- structures/earth_002/ruins-report.json: 2963dd156bfedd1e6c17328f6c67725263af500ca661707e6f867b32edc24901

保護正本のobjects（AIRを含む実列・予約・P1/P2・A1・露出・全高度予備地）を保持し、統合索引とtemplate参照hashだけを更新した。D4/D5実施工列・徒歩列は水平12Bを全高度で候補除外する保守的な検索制約。実保護体積を縮小しない。

素材はLostCitiesのMIT許諾を確認した固定版。作者・出典・入力hash・改変手順はtools/structures/ruins/rights.jsonと同READMEに記録し、原文と権利記録を配布jarにも含める。

必要な検証結果・実測値は公開時のPRへ記録する。描画未確認を実測済みとは扱わない。
