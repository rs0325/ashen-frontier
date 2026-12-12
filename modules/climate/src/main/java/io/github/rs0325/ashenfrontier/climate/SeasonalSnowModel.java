package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.world.MapCoordinates;

/**
 * 季節積雪（#178 S1）の水当量（SWE）・Degree-Day融雪・層数写像の純粋計算モデル。
 * 単位はSI（温度K、積雪水当量kg/m²、時間GAME秒）。
 */
public final class SeasonalSnowModel {
    public static final double MELT_THRESHOLD_K = 273.15;
    public static final double MELT_COEFF_PER_GAME_DAY = 4.0;
    public static final double SECONDS_PER_GAME_DAY = 86_400.0;
    public static final double MELT_COEFF_PER_GAME_SECOND = MELT_COEFF_PER_GAME_DAY / SECONDS_PER_GAME_DAY;
    public static final double LAYER_KG_M2 = 2.0;
    public static final int MAX_LAYERS = 4;
    public static final double CELL_AREA_M2 = (double) FixedClimate.CELL_SIZE * FixedClimate.CELL_SIZE;

    public record StepResult(double rawSweKgM2, double contaminatedSweKgM2,
                             double rawMeltKgM2, double contaminatedMeltKgM2) {
        public StepResult {
            if (!isNonNegativeFinite(rawSweKgM2) || !isNonNegativeFinite(contaminatedSweKgM2)
                    || !isNonNegativeFinite(rawMeltKgM2) || !isNonNegativeFinite(contaminatedMeltKgM2)) {
                throw new IllegalArgumentException("季節積雪のステップ結果が不正です");
            }
        }

        public double totalSweKgM2() {
            return rawSweKgM2 + contaminatedSweKgM2;
        }

        public double totalMeltKgM2() {
            return rawMeltKgM2 + contaminatedMeltKgM2;
        }
    }

    public record DeductResult(double rawSweKgM2, double contaminatedSweKgM2,
                               double rawDeductedKgM2, double contaminatedDeductedKgM2) {
        public DeductResult {
            if (!isNonNegativeFinite(rawSweKgM2) || !isNonNegativeFinite(contaminatedSweKgM2)
                    || !isNonNegativeFinite(rawDeductedKgM2) || !isNonNegativeFinite(contaminatedDeductedKgM2)) {
                throw new IllegalArgumentException("季節積雪の減算結果が不正です");
            }
        }

        public double totalSweKgM2() {
            return rawSweKgM2 + contaminatedSweKgM2;
        }

        public double totalDeductedKgM2() {
            return rawDeductedKgM2 + contaminatedDeductedKgM2;
        }
    }

    private SeasonalSnowModel() {}

    /**
     * 1区間（Δt_GAME秒）の降雪保留とDegree-Day融雪を計算する。
     * 降雪は通常雪/汚染雪へ全量保留し、T > 273.15 Kで M_melt = min(SWE, k_m * (T - 273.15) * Δt_GAME) を差し引く。
     * 同時降雪＋融雪のみぞれ帯でも区間分割に不変となるよう、異品質混在時は連続ODEの解析解を用いる。
     */
    public static StepResult step(double rawSweKgM2, double contaminatedSweKgM2,
                                  double snowRateKgM2GameSecond, boolean contaminatedSnow,
                                  double temperatureK, double deltaGameSeconds) {
        if (!isNonNegativeFinite(rawSweKgM2) || !isNonNegativeFinite(contaminatedSweKgM2)
                || !isNonNegativeFinite(snowRateKgM2GameSecond) || !isNonNegativeFinite(deltaGameSeconds)
                || !Double.isFinite(temperatureK)) {
            throw new IllegalArgumentException("季節積雪のステップ入力が不正です");
        }
        if (deltaGameSeconds == 0.0) {
            return new StepResult(rawSweKgM2, contaminatedSweKgM2, 0.0, 0.0);
        }
        double meltRate = temperatureK > MELT_THRESHOLD_K
                ? MELT_COEFF_PER_GAME_SECOND * (temperatureK - MELT_THRESHOLD_K)
                : 0.0;
        double snowAdded = snowRateKgM2GameSecond * deltaGameSeconds;
        if (meltRate == 0.0) {
            double nextRaw = contaminatedSnow ? rawSweKgM2 : rawSweKgM2 + snowAdded;
            double nextCont = contaminatedSnow ? contaminatedSweKgM2 + snowAdded : contaminatedSweKgM2;
            return new StepResult(nextRaw, nextCont, 0.0, 0.0);
        }
        double potentialMelt = meltRate * deltaGameSeconds;
        if (snowRateKgM2GameSecond == 0.0) {
            var deducted = deduct(rawSweKgM2, contaminatedSweKgM2, potentialMelt);
            return new StepResult(deducted.rawSweKgM2(), deducted.contaminatedSweKgM2(),
                    deducted.rawDeductedKgM2(), deducted.contaminatedDeductedKgM2());
        }
        // 同時降雪＋融雪（みぞれ帯）
        double total0 = rawSweKgM2 + contaminatedSweKgM2;
        double totalEnd = total0 + snowAdded - potentialMelt;
        if (totalEnd <= 0.0) {
            double rawMelt = contaminatedSnow ? rawSweKgM2 : rawSweKgM2 + snowAdded;
            double contMelt = contaminatedSnow ? contaminatedSweKgM2 + snowAdded : contaminatedSweKgM2;
            return new StepResult(0.0, 0.0, rawMelt, contMelt);
        }
        double other0 = contaminatedSnow ? rawSweKgM2 : contaminatedSweKgM2;
        if (other0 <= 0.0) {
            // 単一品質のみ存在：全融雪がその品質から生じる
            double nextRaw = contaminatedSnow ? 0.0 : totalEnd;
            double nextCont = contaminatedSnow ? totalEnd : 0.0;
            double rawMelt = contaminatedSnow ? 0.0 : potentialMelt;
            double contMelt = contaminatedSnow ? potentialMelt : 0.0;
            return new StepResult(nextRaw, nextCont, rawMelt, contMelt);
        }
        // 異品質混在の連続ODE解析解: dO/dt = -(M / W(t)) * O(t), W(t) = W0 + (S - M) * t
        double netRate = snowRateKgM2GameSecond - meltRate;
        double otherEnd;
        if (Math.abs(netRate) < 1e-15) {
            otherEnd = other0 * Math.exp(-potentialMelt / total0);
        } else {
            otherEnd = other0 * Math.pow(totalEnd / total0, -meltRate / netRate);
        }
        otherEnd = Math.clamp(otherEnd, 0.0, totalEnd);
        double otherMelt = Math.max(0.0, other0 - otherEnd);
        double incomingEnd = Math.max(0.0, totalEnd - otherEnd);
        double incomingMelt = Math.max(0.0, potentialMelt - otherMelt);
        if (contaminatedSnow) {
            return new StepResult(otherEnd, incomingEnd, otherMelt, incomingMelt);
        }
        return new StepResult(incomingEnd, otherEnd, incomingMelt, otherMelt);
    }

    /** 品質比率を保ちながらSWEから非負量だけ差し引く。残量は0未満にならない。 */
    public static DeductResult deduct(double rawSweKgM2, double contaminatedSweKgM2, double amountKgM2) {
        if (!isNonNegativeFinite(rawSweKgM2) || !isNonNegativeFinite(contaminatedSweKgM2)
                || !isNonNegativeFinite(amountKgM2)) {
            throw new IllegalArgumentException("季節積雪の減算入力が不正です");
        }
        double total = rawSweKgM2 + contaminatedSweKgM2;
        if (total <= 0.0 || amountKgM2 <= 0.0) {
            return new DeductResult(rawSweKgM2, contaminatedSweKgM2, 0.0, 0.0);
        }
        if (amountKgM2 >= total) {
            return new DeductResult(0.0, 0.0, rawSweKgM2, contaminatedSweKgM2);
        }
        double rawShare = rawSweKgM2 / total;
        double rawDeduct = Math.min(rawSweKgM2, amountKgM2 * rawShare);
        double contDeduct = Math.min(contaminatedSweKgM2, amountKgM2 - rawDeduct);
        double nextRaw = Math.max(0.0, rawSweKgM2 - rawDeduct);
        double nextCont = Math.max(0.0, contaminatedSweKgM2 - contDeduct);
        return new DeductResult(nextRaw, nextCont, rawDeduct, contDeduct);
    }

    /** SWE(kg/m²)をバニラ雪層数0〜4（1層=2.0 kg/m²、>=8.0 kg/m²で4層）へ写像する。 */
    public static int layersForSwe(double totalSweKgM2) {
        if (!Double.isFinite(totalSweKgM2) || totalSweKgM2 < LAYER_KG_M2) return 0;
        return Math.min(MAX_LAYERS, (int) Math.floor(totalSweKgM2 / LAYER_KG_M2));
    }

    /** 季節雪層(1〜4層)の通常破壊時に該当列から差し引く水当量(kg/m²)。 */
    public static double breakDeductionKgM2(int layers) {
        if (layers <= 0) return 0.0;
        return Math.min(MAX_LAYERS, layers) * LAYER_KG_M2;
    }

    /** ブロックXZ座標に対応する64×64気象セル番号(0..4095)を返す。 */
    public static int cellIndex(int blockX, int blockZ) {
        int cx = Math.clamp((blockX - MapCoordinates.MIN) >> 9, 0, FixedClimate.SIDE - 1);
        int cz = Math.clamp((blockZ - MapCoordinates.MIN) >> 9, 0, FixedClimate.SIDE - 1);
        return cz * FixedClimate.SIDE + cx;
    }

    /** ブロックXZ座標を1つのlongキーへパックする。 */
    public static long columnKey(int blockX, int blockZ) {
        return (((long) blockX) << 32) | (blockZ & 0xFFFFFFFFL);
    }

    static int columnX(long key) {
        return (int) (key >> 32);
    }

    static int columnZ(long key) {
        return (int) key;
    }

    private static boolean isNonNegativeFinite(double value) {
        return Double.isFinite(value) && value >= 0.0;
    }
}
