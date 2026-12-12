package io.github.rs0325.ashenfrontier.logistics;

import java.util.ArrayList;
import java.util.List;

/**
 * 初期搬送設備の純粋な物理・質量・スパン・仕分け計算。
 * 設計正本: docs/design/18-m5-tier1-kinetics-logistics.md（3.2節）。
 */
public final class LogisticsMath {
    public static final int WOODEN_CRATE_SLOTS = 9;
    public static final double WOODEN_CRATE_MAX_MASS_KG = 32.0;

    public static final int REPAIRED_CRATE_SLOTS = 18;
    public static final double REPAIRED_CRATE_MAX_MASS_KG = 64.0;

    public static final int CHUTE_MAX_ITEMS = 8;
    public static final double CHUTE_MAX_MASS_KG = 4.0;
    public static final int CHUTE_INTERVAL_TICKS = 20;

    public static final int BELT_MAX_SPAN = 16;
    public static final double BELT_BASE_TORQUE_NM = 1.5;
    public static final double BELT_PER_BLOCK_TORQUE_NM = 0.4;
    public static final double BELT_PER_RISE_TORQUE_NM = 2.0;
    public static final double BELT_MIN_OMEGA_RAD_S = 0.5;
    public static final double BELT_RATED_OMEGA_RAD_S = 12.0;
    public static final double BELT_RATED_TORQUE_NM = 300.0;
    public static final double BELT_SPEED_M_PER_RAD = 0.125;
    public static final int BELT_INTERVAL_TICKS = 10;

    public static final int SORTER_MAX_ITEMS = 4;
    public static final double SORTER_MASS_THRESHOLD_KG = 0.25;
    public static final int SORTER_INTERVAL_TICKS = 20;

    private static final double EPS = 1e-9;

    private LogisticsMath() {}

    /** コンベアスパンの必要トルク τ_req = 1.5 + 0.4 L + 2.0 ΔY [N·m]（ΔY >= 0）。 */
    public static double beltRequiredTorqueNm(int spanLength, int deltaY) {
        if (spanLength <= 0) {
            throw new IllegalArgumentException("スパン長は正の整数が必要です: " + spanLength);
        }
        int clampedRise = Math.max(0, deltaY);
        return BELT_BASE_TORQUE_NM + BELT_PER_BLOCK_TORQUE_NM * spanLength + BELT_PER_RISE_TORQUE_NM * clampedRise;
    }

    /** コンベア搬送速度 v = 0.125 |ω| [m/s]。 */
    public static double beltSpeedMps(double omegaRadS) {
        return BELT_SPEED_M_PER_RAD * Math.abs(omegaRadS);
    }

    /** 直線連結されたベルト列を最大16 Bのスパン長列へ分割する。 */
    public static List<Integer> splitSpanSizes(int totalLength) {
        if (totalLength <= 0) return List.of();
        List<Integer> sizes = new ArrayList<>();
        int remaining = totalLength;
        while (remaining > 0) {
            int chunk = Math.min(BELT_MAX_SPAN, remaining);
            sizes.add(chunk);
            remaining -= chunk;
        }
        return List.copyOf(sizes);
    }

    /** 重力シュートが1周期（20 tick）で移送できる最大個数（最大8個または4.0 kg、単体4.0 kg超は1個）。 */
    public static int chuteMaxTransferCount(double unitMassKg) {
        if (!Double.isFinite(unitMassKg) || unitMassKg <= 0.0) {
            return CHUTE_MAX_ITEMS;
        }
        int byMass = Math.max(1, (int) Math.floor(CHUTE_MAX_MASS_KG / unitMassKg + EPS));
        return Math.min(CHUTE_MAX_ITEMS, byMass);
    }

    /** 合計質量上限 maxMassKg の範囲で追加可能な個数を返す。 */
    public static int maxFitByMass(double currentMassKg, double maxMassKg, double unitMassKg, int requestedCount) {
        if (requestedCount <= 0) return 0;
        if (!Double.isFinite(unitMassKg) || unitMassKg <= 0.0) return requestedCount;
        double remaining = maxMassKg - currentMassKg;
        if (remaining < -EPS) return 0;
        int fit = (int) Math.floor((remaining + EPS) / unitMassKg);
        return Math.max(0, Math.min(requestedCount, fit));
    }

    /** 機械式仕分け器の分岐判定。trueなら分岐出口、falseなら本線出口へ送る。 */
    public static boolean matchesSorter(SorterMode mode, boolean sampleMatch, double unitMassKg, double moistureKg) {
        return switch (mode) {
            case SAMPLE -> sampleMatch;
            case LIGHT_MASS -> unitMassKg < SORTER_MASS_THRESHOLD_KG - EPS;
            case HEAVY_MASS -> unitMassKg >= SORTER_MASS_THRESHOLD_KG - EPS;
            case DRY_ONLY -> moistureKg <= EPS;
        };
    }
}
