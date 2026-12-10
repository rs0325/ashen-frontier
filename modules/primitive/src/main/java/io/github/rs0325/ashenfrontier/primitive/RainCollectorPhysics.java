package io.github.rs0325.ashenfrontier.primitive;

/** 雨水回収の収支計算。1 m²×降水mm×回収率0.7 kg/(m²·mm)、凍結時・覆い時は0。 */
public final class RainCollectorPhysics {
    static final double AREA_M2 = 1.0;
    static final double EFFICIENCY = 0.7;
    static final double TANK_CAPACITY_KG = 4.0;

    private RainCollectorPhysics() {}

    /** 区間降水kg/m²（=mm）から回収mgを算出する。凍結（273.15 K以下）・遮蔽時は0。 */
    public static long collectedMg(double precipitationKgM2, double temperatureK, boolean skyOpen) {
        if (!Double.isFinite(precipitationKgM2) || precipitationKgM2 < 0
                || !Double.isFinite(temperatureK) || temperatureK <= 0) {
            throw new IllegalArgumentException("降水量または気温が不正です");
        }
        if (!skyOpen || temperatureK <= 273.15 || precipitationKgM2 == 0) return 0L;
        return Math.round(AREA_M2 * precipitationKgM2 * EFFICIENCY * 1_000_000.0);
    }

    /** 雨水回収が受け入れる水質（通常raw_water、汚染雨contaminated_waterのみ）。常時清浄雨は作らない。 */
    public static boolean validRainQuality(String namespace, String path) {
        return "ashen_frontier".equals(namespace) && ("raw_water".equals(path) || "contaminated_water".equals(path));
    }
}
