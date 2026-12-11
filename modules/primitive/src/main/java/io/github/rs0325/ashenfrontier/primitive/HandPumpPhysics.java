package io.github.rs0325.ashenfrontier.primitive;

/** 手動揚水の吸上げ高さと凍結判定。仮想標高の25 m/ブロックではなく実ブロック差（1ブロック=1 m）と局所気圧Paを使う。 */
public final class HandPumpPhysics {
    static final double WATER_DENSITY_KG_M3 = 1000.0;
    static final double GRAVITY_M_S2 = 9.80665;
    static final double PRACTICAL_SUCTION_RATIO = 0.70;
    static final double PUMP_SECONDS = 10.0;
    static final double MAX_VOLUME_KG = 1.0;
    static final int MAX_WELL_SCAN_DEPTH = 16;

    private HandPumpPhysics() {}

    /** 局所気圧Paにおける実用吸上げ限界m（FAO Wells–Pumpsの標準大気圧約7 m目安を気圧比例で計算）。 */
    public static double maxSuctionHeadM(double pressurePa) {
        if (!Double.isFinite(pressurePa) || pressurePa <= 0) {
            throw new IllegalArgumentException("気圧は有限の正のPaが必要です");
        }
        return PRACTICAL_SUCTION_RATIO * pressurePa / (WATER_DENSITY_KG_M3 * GRAVITY_M_S2);
    }

    /** 実ブロック差SI mでの吸上げ高さ。水頭がポンプ位置以上なら0 m。 */
    public static double suctionLiftM(int pumpY, int headY) {
        return suctionLiftM(pumpY, (double) headY);
    }

    /** 連続水頭h(t)に対する吸上げ高さSI m。水頭がポンプ位置以上なら0 m。 */
    public static double suctionLiftM(int pumpY, double headY) {
        return Math.max(0.0, pumpY - headY);
    }

    /** 局所気圧で吸上げ可能か。 */
    public static boolean canLift(int pumpY, int headY, double pressurePa) {
        return canLift(pumpY, (double) headY, pressurePa);
    }

    /** 局所気圧で連続水頭h(t)から吸上げ可能か。 */
    public static boolean canLift(int pumpY, double headY, double pressurePa) {
        return suctionLiftM(pumpY, headY) <= maxSuctionHeadM(pressurePa);
    }

    /** 凍結温度（273.15 K以下）では揚水不可。 */
    public static boolean isFrozen(double temperatureK) {
        if (!Double.isFinite(temperatureK) || temperatureK <= 0) {
            throw new IllegalArgumentException("気温は有限の正のKが必要です");
        }
        return temperatureK <= 273.15;
    }
}
