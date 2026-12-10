package io.github.rs0325.ashenfrontier.primitive;

import io.github.rs0325.ashenfrontier.core.ItemPropertyMath;

/**
 * 燃料式蒸留器の集中定数熱収支モデル。
 * 燃料入力3 kW、熱利用効率20%（有効600 W）。4 kg汚染水を局所沸点へ予熱し、2 kg分の潜熱4.514 MJを供給する。
 * 20℃・1 atmからの総有効熱は約5.85 MJ、所要約9753実秒（気乾薪約1.83 kg）。非燃焼時はGAME秒で冷却する。
 */
public final class FuelStillHeat {
    static final double FUEL_POWER_W = 3_000.0;
    static final double EFFICIENCY = 0.20;
    static final double WATER_CAPACITY_J_K = 4.0 * 4180.0;
    static final double LATENT_J_KG = 2_257_000.0;
    static final double DISTILL_LATENT_J = 2.0 * LATENT_J_KG;
    static final long RESIDUE_MG = 2_000_000L;

    private double fuelJoules;
    private double heatingValueJKg;
    private double waterTemperatureK = Double.NaN;
    private double vaporJoules;
    private double sensibleJoules;

    public record Step(double burnedKg, double chemicalJoules, double retainedJoules,
                       double vaporJoulesAdded, double activeSeconds, double temperatureK) {}

    public double fuelJoules() { return fuelJoules; }
    public double heatingValueJKg() { return heatingValueJKg; }
    public double remainingKg() { return fuelJoules == 0 ? 0 : fuelJoules / heatingValueJKg; }
    public double temperatureK() { return waterTemperatureK; }
    public double vaporJoules() { return vaporJoules; }
    public double sensibleJoules() { return sensibleJoules; }

    public void addFuel(double massKg, double heatingValue) {
        if (!Double.isFinite(massKg) || massKg <= 0 || !Double.isFinite(heatingValue) || heatingValue <= 0) {
            throw new IllegalArgumentException("燃料の質量・発熱量は有限の正値が必要です");
        }
        if (fuelJoules > 0 && heatingValueJKg != heatingValue) {
            throw new IllegalArgumentException("燃焼中の異種燃料は混合しません");
        }
        heatingValueJKg = heatingValue;
        fuelJoules += massKg * heatingValue;
    }

    /** 燃焼を伴う区間評価。燃料消費はREAL秒、非燃焼部分の放熱はGAME秒。 */
    public Step advance(double realSeconds, double gameSeconds, double ambientK, double pressurePa, boolean lit, boolean distilling) {
        if (!Double.isFinite(realSeconds) || realSeconds < 0 || !Double.isFinite(gameSeconds) || gameSeconds < 0
                || !Double.isFinite(ambientK) || ambientK <= 0 || !Double.isFinite(pressurePa) || pressurePa <= 0) {
            throw new IllegalArgumentException("燃料蒸留器の区間入力が不正です");
        }
        if (Double.isNaN(waterTemperatureK)) waterTemperatureK = ambientK;
        double boilingK = BoilingHeat.boilingK(pressurePa);
        double burnedJ = lit ? Math.min(fuelJoules, FUEL_POWER_W * realSeconds) : 0.0;
        double burningSeconds = burnedJ / FUEL_POWER_W;
        fuelJoules -= burnedJ;
        double burningGameSeconds = realSeconds == 0 ? 0.0 : gameSeconds * (burningSeconds / realSeconds);

        double sensibleDelta = 0.0;
        double vaporAdded = 0.0;
        boolean canDistill = distilling && burnedJ > 0 && ambientK > 273.15 && boilingK > 273.16 && boilingK < 647.096;
        if (canDistill) {
            double effectiveJ = burnedJ * EFFICIENCY;
            double before = waterTemperatureK;
            double preheatNeeded = Math.max(0.0, (boilingK - waterTemperatureK) * WATER_CAPACITY_J_K);
            double preheatUsed = Math.min(effectiveJ, preheatNeeded);
            waterTemperatureK = Math.min(boilingK, waterTemperatureK + preheatUsed / WATER_CAPACITY_J_K);
            sensibleDelta = WATER_CAPACITY_J_K * (waterTemperatureK - before);
            sensibleJoules += sensibleDelta;
            double remainingEffective = effectiveJ - preheatUsed;
            if (remainingEffective > 0 && waterTemperatureK >= boilingK - 1e-9) {
                vaporAdded = Math.min(DISTILL_LATENT_J - vaporJoules, remainingEffective);
                vaporJoules += vaporAdded;
            }
        }
        double coolingGameSeconds = Math.max(0.0, gameSeconds - (canDistill ? burningGameSeconds : 0.0));
        double coolDelta = cool(coolingGameSeconds, ambientK);
        // 凝縮潜熱は空冷管で周囲空気へ放熱されるため、設備留保熱は槽水の顕熱変化のみ。
        return new Step(burnedJ == 0 ? 0 : burnedJ / heatingValueJKg, burnedJ,
                sensibleDelta + coolDelta, vaporAdded, canDistill ? burningSeconds : 0.0, waterTemperatureK);
    }

    /** 非燃焼時のGAME秒による指数冷却。留保熱の変化J（負値）を返す。 */
    public double cool(double gameSeconds, double ambientK) {
        if (!Double.isFinite(waterTemperatureK) || gameSeconds <= 0) return 0.0;
        double before = waterTemperatureK;
        waterTemperatureK = ItemPropertyMath.cool(waterTemperatureK, ambientK, gameSeconds, WATER_CAPACITY_J_K);
        double delta = WATER_CAPACITY_J_K * (waterTemperatureK - before);
        sensibleJoules += delta;
        return delta;
    }

    /** 移送・取消・廃棄で無効化した水温モデルの顕熱を精算して返す。 */
    public double resetWater() {
        double released = -sensibleJoules;
        waterTemperatureK = Double.NaN;
        vaporJoules = 0.0;
        sensibleJoules = 0.0;
        return released;
    }

    /** 蒸留完了時のリセット。顕熱は製品・残水へ引き継いだため再放出しない。 */
    public void completeWater() {
        waterTemperatureK = Double.NaN;
        vaporJoules = 0.0;
        sensibleJoules = 0.0;
    }

    public void restore(double fuelJ, double heatingValue, double kelvin, double vaporJ, double sensibleJ) {
        if (!Double.isFinite(fuelJ) || fuelJ < 0 || fuelJ > 0 && (!Double.isFinite(heatingValue) || heatingValue <= 0)
                || !Double.isNaN(kelvin) && (!Double.isFinite(kelvin) || kelvin <= 0)
                || !Double.isFinite(vaporJ) || vaporJ < 0 || vaporJ > DISTILL_LATENT_J
                || !Double.isFinite(sensibleJ)) {
            throw new IllegalArgumentException("保存した燃料蒸留器の熱状態が不正です");
        }
        fuelJoules = fuelJ;
        heatingValueJKg = heatingValue;
        waterTemperatureK = kelvin;
        vaporJoules = vaporJ;
        sensibleJoules = sensibleJ;
    }
}
