# 自然物アセット

カタログの正本は`core/src/main/resources/catalog/nature.json`。登録・datagen・素材生成はこのファイルを読む。

岩石の粒状模様、土、液体の周期模様は固定シードのコードで生成する。その他は組込みGPT imageで生成した`source-atlas.png`を使う。プロンプトは`prompt.txt`に保存する。バニラ画像は読み込まない。

Pillow 13.0.0で`generate.py`を実行する。アトラスをセル単位に切り、BOXで16×16へ面積平均してからアルファを二値化する。最近傍だけでは細い繊維や粒を取り落とし、Lanczosでは輪郭にリンギングが出るため、面積平均を採用する。拡大した確認シートは最近傍。鉱石は母岩と、鉱物の色を付けた粒のオーバーレイを合成する。

```powershell
python tools/nature-assets/generate.py
```

流体のstillは16×16、flowは標準の流体描画が半幅をサンプリングするため32×32。アニメーションのない周期模様とする。原本は組込みGPT imageで生成した画像をそのまま保存し、元セルのアルファを維持して縮小する。再実行に画像生成APIは不要。

## #173 自然劣化木

原稿は既存source-atlas.pngの32（枯木）・33（倒木）セルと既存prompt.txtを再利用する。追加の画像生成APIや外部素材は使わない。generate.pyのnatural_woodが16px切出しの明暗を灰褐色/褐色の固定乱数地へ合成し、浸食木は縦の繊維、分解木は不規則な裂け目を描く。樹皮・製材の板目地を追加しない。浸食木の端面は同じ地色から同心状の年輪を描く。全画素を不透明にして選択/衝突形状と見える輪郭を合わせる。

Python 3.12と既存requirements.txtのPillowで python tools/nature-assets/generate.py --natural-wood を実行し、ubuntu-0の :core:1.21.1:runData でモデルを生成する。原稿・色・切出し・全調整と固定乱数の種はスクリプトに保存され、PNGへの直接手直しはない。natural-wood-preview.pngは追加した16px画像の拡大一覧。既存材のPNGとpreview.pngは変更しない。軸ごとの端面・接地・手持ち・GUIは自動撮影の記録へ残す。
