package io.github.rs0325.ashenfrontier.core.logistics;

/**
 * 加工設備の面別搬入出割当規則（Minecraft非依存の純粋ロジック）。
 * 燃料スロットを持つ設備（hearth/fuel_still）は側面を乾燥燃料・上面を加工原料とし、
 * それ以外の加工設備は上面・側面を加工原料とする。下面（排出口）からの搬入と上面（搬入口）からの抽出は常に拒否する。
 */
public final class StationPortRules {
    public enum FaceKind { UP, DOWN, HORIZONTAL }
    public enum InsertSlot { INPUT, FUEL, REJECT }

    private StationPortRules() {}

    public static InsertSlot insertSlot(boolean hasFuelSlot, FaceKind face) {
        if (face == null || face == FaceKind.DOWN) return InsertSlot.REJECT;
        if (hasFuelSlot) {
            return face == FaceKind.UP ? InsertSlot.INPUT : InsertSlot.FUEL;
        }
        return InsertSlot.INPUT;
    }

    public static boolean allowsExtract(FaceKind face) {
        return face != null && face != FaceKind.UP;
    }
}
