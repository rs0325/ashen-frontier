package io.github.rs0325.ashenfrontier.core.research;

/**
 * 個人端末および研究ツリーUIのレイアウト寸法・エッジ経路・ラベル幅の純粋Java計算。
 * Minecraftクライアント環境なしで単体テストできるように分離している。
 */
public final class ResearchUiMetrics {
    public static final int OUTER_PADDING = 8;
    public static final int HEADER_HEIGHT = 18;
    public static final int TAB_HEIGHT = 20;
    public static final int TAB_GAP = 4;
    public static final int CONTENT_TOP_GAP = 6;
    public static final int SUBBAR_HEIGHT = 20;
    public static final int SUBBAR_GAP = 4;
    public static final int PANE_GAP = 6;
    public static final int CANVAS_FOOTER_HEIGHT = 14;
    public static final int NODE_SIZE = 26;
    public static final int COL_STEP = 92;
    public static final int ROW_STEP = 58;

    private ResearchUiMetrics() {}

    public record PanelBounds(int left, int top, int width, int height,
                              int innerX, int innerWidth, int tabY, int contentY, int contentHeight) {}

    public record TabSlot(int x, int width) {}

    public record PaneBounds(int canvasX, int canvasY, int canvasW, int canvasH,
                             int detailX, int detailY, int detailW, int detailH) {}

    /** ウィンドウ寸法から個人端末のレスポンシブ大画面枠を計算する。 */
    public static PanelBounds computePanel(int screenWidth, int screenHeight) {
        int minW = Math.min(360, Math.max(240, screenWidth - 8));
        int minH = Math.min(210, Math.max(160, screenHeight - 8));
        int panelWidth = clamp(screenWidth - 24, minW, 520);
        int panelHeight = clamp(screenHeight - 24, minH, 310);
        int panelLeft = (screenWidth - panelWidth) / 2;
        int panelTop = (screenHeight - panelHeight) / 2;
        int innerX = panelLeft + OUTER_PADDING;
        int innerWidth = Math.max(0, panelWidth - OUTER_PADDING * 2);
        int tabY = panelTop + OUTER_PADDING + HEADER_HEIGHT;
        int contentY = tabY + TAB_HEIGHT + CONTENT_TOP_GAP;
        int contentHeight = Math.max(0, panelTop + panelHeight - OUTER_PADDING - contentY);
        return new PanelBounds(panelLeft, panelTop, panelWidth, panelHeight,
                innerX, innerWidth, tabY, contentY, contentHeight);
    }

    /** 登録済みタブ数に応じて均等幅のタブ配置を計算する（5タブ・極小幅でも末尾が潰れない）。 */
    public static TabSlot[] computeTabSlots(int innerX, int innerWidth, int tabCount) {
        if (tabCount <= 0) return new TabSlot[0];
        int totalGap = TAB_GAP * (tabCount - 1);
        int available = Math.max(tabCount, innerWidth - totalGap);
        int baseWidth = available / tabCount;
        int remainder = available % tabCount;
        TabSlot[] slots = new TabSlot[tabCount];
        int cursor = innerX;
        for (int i = 0; i < tabCount; i++) {
            int w = baseWidth + (i < remainder ? 1 : 0);
            slots[i] = new TabSlot(cursor, w);
            cursor += w + TAB_GAP;
        }
        return slots;
    }

    /** 研究タブ内の2ペイン領域を計算する。常に与えられた領域内へ厳密に収める。 */
    public static PaneBounds computePanes(int areaX, int areaY, int areaWidth, int areaHeight) {
        int contentTop = areaY + SUBBAR_HEIGHT + SUBBAR_GAP;
        int contentHeight = Math.max(0, areaHeight - SUBBAR_HEIGHT - SUBBAR_GAP);
        int usableW = Math.max(0, areaWidth - PANE_GAP);
        int canvasW = (int) Math.round(usableW * 0.59);
        int detailW = usableW - canvasW;
        int detailX = areaX + canvasW + PANE_GAP;
        return new PaneBounds(areaX, contentTop, canvasW, contentHeight,
                detailX, contentTop, detailW, contentHeight);
    }

    /**
     * 2列以上またぐ前提エッジでも中間列ノードを貫通しない垂直折り返しX座標を返す。
     * 子ノード直前の列間ギャップ中央へ寄せる。
     */
    public static int computeEdgeMidX(int fromRightX, int toLeftX, float zoom) {
        if (toLeftX <= fromRightX + 4) {
            return (fromRightX + toLeftX) / 2;
        }
        int gapHalf = Math.max(4, (int) Math.round((COL_STEP - NODE_SIZE) * zoom * 0.5));
        return clamp(toLeftX - gapHalf, fromRightX + 2, toLeftX - 2);
    }

    /** ズーム倍率に応じて隣接列と重ならないノード下ラベルの最大テキスト幅を返す。 */
    public static int maxNodeLabelWidth(float zoom) {
        int scaledStep = (int) Math.floor(COL_STEP * zoom);
        // ピル左右余白(各3px) + 列間最小余白(4px) を差し引く
        return Math.max(20, scaledStep - 10);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
