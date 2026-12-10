package io.github.rs0325.ashenfrontier.primitive;

/**
 * 太陽熱蒸留器の日射積算モデル。
 * 1 m²集光面で晴天1ゲーム日（約20 MJ/m²）あたり上限2 kg/バッチ（4 kg汚染水→2 kg清浄水＋2 kg濃縮残水）。
 */
public final class SolarStillPhysics {
    static final double BATCH_SOLAR_JOULES_M2 = 20_000_000.0;
    static final double INPUT_KG = 4.0;
    static final double OUTPUT_KG = 2.0;
    static final long RESIDUE_MG = 2_000_000L;

    private SolarStillPhysics() {}

    /** 区間で有効に積算できる日射量J/m²。遮光・凍結・無日照・冷却面不成立では0。 */
    public static double effectiveSolarJoulesM2(double solarJoulesM2, double temperatureK, double pressurePa, boolean skyOpen) {
        if (!Double.isFinite(solarJoulesM2) || solarJoulesM2 < 0
                || !Double.isFinite(temperatureK) || temperatureK <= 0
                || !Double.isFinite(pressurePa) || pressurePa <= 0) {
            throw new IllegalArgumentException("日射・気温・気圧が不正です");
        }
        if (!skyOpen || temperatureK <= 273.15 || solarJoulesM2 == 0) return 0.0;
        double boilingK = BoilingHeat.boilingK(pressurePa);
        if (temperatureK >= boilingK) return 0.0;
        return solarJoulesM2;
    }
}
