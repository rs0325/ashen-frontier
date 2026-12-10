# アイテム表示と地上の小石（#172）

確定した設計12・16のV4。earth_002の下半段上の初期小石1セルは、旧crossでも0.5B浮いていた既知の差として保持し、V9（#177）のearth_003で修正する方針が確定した。既存のRelicModelsとNatureDataProviderで生成する。

| 分類・親モデル | ground | 一人称 | 三人称 | GUI |
|---|---:|---:|---:|---:|
| 通常3D / display_block | .25 | .40 | .375 | .625 |
| 梁・網・突出 / display_detail | .25 | .40 | .375 | .625 |
| 窓2D / display_window | .50 | .68 | .55 | 1 |
| 小物2D / display_small | .50 | .68 | .55 | 1 |
| 手持ち工具2D / display_handheld | .50 | .68 | .85 | 1 |

対象はNatureCatalogとRelicCatalogの非流体Item全件（旧IDも含む）と、カタログ外の既存contamination_meter。窓12種はwindow、簡易工具2種（`stone_hammer`, `simple_wrench`、`behavior == "simple_tool"`）はhandheld（親 `minecraft:item/handheld`、#227）、その他Item・地上の小物・扉の既存2Dアイコンはsmall、梁・旧鉄筋/RC・新メッシュ・板材・割れ板・柵・ケーシングはdetail、残りの立体材はblockにする。汚染計はsmallを維持し、専用テクスチャ `ashen_frontier:item/contamination_meter` を参照する（#227）。分類の正本はItemDisplay、独立した期待分類と全件照合はItemDisplayTestに置く。

3Dは導入済みNeoForgeの標準CompositeModelを用いる。分類の親にdisplay、子に既存blockモデルを参照させることで、形状を複製せず同じ変換を共有する。追加の依存・独自レンダラーはない。柵のインベントリ形状もblockモデルへ生成する。回転とtranslationおよび全コンテキストのscaleはバニラ準拠（3Dは`minecraft:block/block`、一人称translation `[0,0,0]`、2Dは`minecraft:item/generated`、一人称translation `[1.13,3.2,1.13]`、手持ち工具は`minecraft:item/handheld`、三人称scale `0.85`・左右対称回転）に揃える。GUIの2Dは正面、左右の手も親に明記する。

窓は旧8種と新pane4種をgeneratedアイコンにする。原稿・調整・再生成はtools/relic-assets/README.mdを参照。GUIには16px中2pxの透明余白を設ける。

loose_pebbleはRuinGeometry.PEBBLEの2boxをモデルと選択に共用する。座標は[5,0,5]〜[11,1,11]と[6,1,6]〜[10,2,10]で、幅6/16・高さ2/16。既存limestone画像を使い、輪郭を不透明に保つ。衝突なし。模型の下面は配置セルの底面。全面支持材では上面に接する。earth_002の(-6656,102,-8191)だけは直下がconcrete_slab[type=bottom,waterlogged=false]で上面Y101.5、模型下面Y102となる既知の差。資産・署名を保つためV4では変更しない。支持の除去など配置後の挙動は従来のままにする。回収は従来どおりpebble1個。配置セル、初期材料数、登録ID、保存形式、earth_002の資産は変更しない。

検査は分類・寸法・左右変換・継承の重複、指定値の変異と分類欠落の負例、窓の透明余白、小石のモデル/選択一致・寸法・衝突・支持・単一回収を対象とする。素材GameTestではこの版・座標・直下状態だけを例外とし、別座標の浮きと指定座標の異なる状態を負例で拒否する。15セルの接地と既知例外1セル、初期材料16/8/16/20・倒木7Bの通常採取による総回収、123セルの保存/再読込み・生成器の再作成後の非復活も照合する。
