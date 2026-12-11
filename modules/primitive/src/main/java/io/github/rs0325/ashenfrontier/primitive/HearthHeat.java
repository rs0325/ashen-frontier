package io.github.rs0325.ashenfrontier.primitive;

import io.github.rs0325.ashenfrontier.core.ItemPropertyMath;

/** 炉の集中定数モデル。発熱量と余熱はJ、温度はK、燃焼は実秒、冷却はゲーム秒。係数は短い焼成用のゲーム設定。 */
public final class HearthHeat {
    static final double POWER_W = 120_000;
    static final double CAPACITY_J_K = 500;
    static final double COOLING_TIME_CONSTANT_GAME_SECONDS = 7200;
    static final double MAXIMUM_K = 1123;
    public static final double MAX_FORCED_DRAFT_M3_S = 0.020;
    public static final double FORCED_DRAFT_MAXIMUM_K = 1420.0;
    public static final double FORCED_DRAFT_POWER_GAIN = 1.0;
    private double fuelJoules;
    private double heatingValueJKg;
    private double temperatureK = Double.NaN;

    public record Step(double burnedKg, double chemicalJoules, double storedJoules,
                       double processJoules, double processSeconds, double temperatureK) {}

    public double fuelJoules() { return fuelJoules; }
    public double remainingKg() { return fuelJoules == 0 ? 0 : fuelJoules / heatingValueJKg; }
    public double temperatureK() { return temperatureK; }
    public double heatingValueJKg() { return heatingValueJKg; }

    /** 強制送風量（m³/s）に応じた実効燃焼出力W。未送風時は自然通風POWER_W、最大0.020 m³/sで2倍。 */
    public static double effectivePowerW(double forcedDraftM3PerSec) {
        double ratio = clampDraftRatio(forcedDraftM3PerSec);
        return POWER_W * (1.0 + FORCED_DRAFT_POWER_GAIN * ratio);
    }

    /** 強制送風量（m³/s）に応じた最高到達温度K。自然通風1,123 Kから送風時最大1,420 Kへ上昇する。 */
    public static double effectiveMaximumK(double forcedDraftM3PerSec) {
        double ratio = clampDraftRatio(forcedDraftM3PerSec);
        return MAXIMUM_K + (FORCED_DRAFT_MAXIMUM_K - MAXIMUM_K) * ratio;
    }

    private static double clampDraftRatio(double forcedDraftM3PerSec) {
        if (!Double.isFinite(forcedDraftM3PerSec) || forcedDraftM3PerSec < 0) {
            throw new IllegalArgumentException("強制送風量は非負の有限値が必要です");
        }
        return Math.min(1.0, forcedDraftM3PerSec / MAX_FORCED_DRAFT_M3_S);
    }

    /**
     * 炉脇の乾燥棚の実効温度K（設計13の「炉脇棚 323〜333 K」のゲーム近似式）。
     * 隣接炉が 673.15 K 以上かつ外気が 273.15〜333.15 K のとき 323.15〜333.15 K 帯へ収束し、
     * 炉が冷えて 673.15 K 未満になると 323.15 K を下回って停止する。
     */
    public static double hearthSideRackTempK(double ambientK, double hearthK) {
        if (!Double.isFinite(hearthK) || hearthK <= ambientK) return ambientK;
        if (ambientK > 273.15 && ambientK <= 333.15 && hearthK >= 673.15) {
            return 323.15 + (Math.min(hearthK, 1123.15) - 673.15) / (1123.15 - 673.15) * 10.0;
        }
        return Math.min(315.0, ambientK + (hearthK - ambientK) * 0.05);
    }

    public void addFuel(double massKg, double heatingValue) {
        if (!Double.isFinite(massKg) || massKg <= 0 || !Double.isFinite(heatingValue) || heatingValue <= 0) {
            throw new IllegalArgumentException("燃料の質量・発熱量は有限の正値が必要です");
        }
        if (fuelJoules > 0 && heatingValueJKg != heatingValue) throw new IllegalArgumentException("燃焼中の異種燃料は混合しません");
        heatingValueJKg = heatingValue;
        fuelJoules += massKg * heatingValue;
    }

    /**
     * secondsは評価対象の燃焼実秒、gameSecondsは同じ区間の冷却ゲーム秒。無燃焼の遅延評価はsecondsを0にする。
     * 入力は有限の非負秒と正の気温K。戻り値は実際の燃焼・蓄熱・加工熱と適合した実秒を示す。
     */
    public Step advance(double seconds, double gameSeconds, double ambientK, boolean lit, boolean process) {
        return advance(seconds, gameSeconds, ambientK, lit, process, 973.0);
    }

    /** 調理など 973 K 未満で進行する加工では minProcessTempK に下限温度Kを指定する。 */
    public Step advance(double seconds, double gameSeconds, double ambientK, boolean lit, boolean process, double minProcessTempK) {
        return advance(seconds, gameSeconds, ambientK, lit, process, minProcessTempK, 0.0);
    }

    /** 強制送風量（m³/s）を加味した燃焼・昇温・排熱ステップ。燃料消費と化学発熱量は実効出力に比例する。 */
    public Step advance(double seconds, double gameSeconds, double ambientK, boolean lit, boolean process,
                        double minProcessTempK, double forcedDraftM3PerSec) {
        if (!Double.isFinite(seconds) || seconds < 0 || !Double.isFinite(gameSeconds) || gameSeconds < 0 || !Double.isFinite(ambientK) || ambientK <= 0) {
            throw new IllegalArgumentException("炉の区間秒数と気温が不正です");
        }
        double powerW = effectivePowerW(forcedDraftM3PerSec);
        double maxK = effectiveMaximumK(forcedDraftM3PerSec);
        if (Double.isNaN(temperatureK)) temperatureK = ambientK;
        double before = temperatureK;
        double burned = lit ? Math.min(fuelJoules, powerW * seconds) : 0;
        double burningSeconds = burned / powerW;
        fuelJoules -= burned;
        double burningGameSeconds = seconds == 0 ? 0 : gameSeconds * (burningSeconds / seconds);
        if (burningGameSeconds > 0) {
            double equilibrium = ambientK + burned * 0.05 / CAPACITY_J_K
                    * (COOLING_TIME_CONSTANT_GAME_SECONDS / burningGameSeconds);
            temperatureK = ItemPropertyMath.cool(before, equilibrium, burningGameSeconds, COOLING_TIME_CONSTANT_GAME_SECONDS);
        } else {
            temperatureK += burned * 0.05 / CAPACITY_J_K;
        }
        if (burned > 0) temperatureK = Math.min(maxK, temperatureK);
        double delivered = process && before >= minProcessTempK && temperatureK >= minProcessTempK ? burned * 0.15 : 0;
        temperatureK = ItemPropertyMath.cool(temperatureK, ambientK, gameSeconds - burningGameSeconds, COOLING_TIME_CONSTANT_GAME_SECONDS);
        return new Step(burned == 0 ? 0 : burned / heatingValueJKg, burned,
                CAPACITY_J_K * (temperatureK - before), delivered, delivered == 0 ? 0 : burningSeconds, temperatureK);
    }

    void restore(double fuelJ, double heatingValue, double kelvin) {
        if (!Double.isFinite(fuelJ) || fuelJ < 0 || fuelJ > 0 && (!Double.isFinite(heatingValue) || heatingValue <= 0)
                || !Double.isNaN(kelvin) && (!Double.isFinite(kelvin) || kelvin <= 0)) {
            throw new IllegalArgumentException("保存した炉の熱量が不正です");
        }
        fuelJoules = fuelJ;
        heatingValueJKg = heatingValue;
        temperatureK = kelvin;
    }
}
