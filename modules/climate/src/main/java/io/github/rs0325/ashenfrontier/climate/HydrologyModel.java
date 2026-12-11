package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.core.water.WaterSourceKey;
import io.github.rs0325.ashenfrontier.world.DynamicWaterSources;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 表流水3系・帯水層7系の有効涵養モデル（#136確定仕様）。
 * 蒸発散と無効流出は有効涵養率(1 - c_r)で一括控除し、既存貯留への負量減水は行わない。
 * 降雪(snowKgM2GameSecond)は即時液体涵養へ混ぜず、#178の融雪入力受け口(MeltInput)からのみ品質別に加算する。
 */
public final class HydrologyModel {
    static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final BigDecimal MG_PER_KG = BigDecimal.valueOf(1_000_000L);
    private static final BigDecimal SECONDS_PER_GAME_DAY = BigDecimal.valueOf(86_400L);
    private static final BigDecimal MAX_LONG = BigDecimal.valueOf(Long.MAX_VALUE);

    public enum RainAcceptance { RAW_ONLY, CONTAMINATED_ONLY, NONE }

    public record SourceSpec(String kindName, String localKey, String qualityPath,
                             long catchmentAreaM2, BigDecimal rechargeCoefficient, RainAcceptance acceptance) {
        public SourceSpec {
            Objects.requireNonNull(kindName);
            Objects.requireNonNull(localKey);
            Objects.requireNonNull(qualityPath);
            Objects.requireNonNull(rechargeCoefficient);
            Objects.requireNonNull(acceptance);
            if (catchmentAreaM2 < 0 || rechargeCoefficient.signum() < 0 || rechargeCoefficient.compareTo(BigDecimal.ONE) > 0)
                throw new IllegalArgumentException("水文涵養仕様が不正です: " + localKey);
        }

        public String storageKey() {
            return HydrologyModel.storageKey(kindName, localKey);
        }
    }

    /**
     * #178（季節積雪S1）からの品質別融雪水当量入力（kg/m²、非負）。
     * 同一セルを共有する複数水源から同区間に対して複数回呼ばれるため、meltKgM2は冪等な読み取りとする。
     * SWE台帳からの減算は#178側で区間確定時に一度だけ行い、readyThroughTick()で確定済み時刻を通知する。
     */
    @FunctionalInterface
    public interface MeltInput {
        MeltInput ZERO = (cell, fromTick, toTick, contaminated) -> 0.0;

        /** 指定気象セル(0..4095)・区間[fromTick, toTick]でSWEから差し引かれた融雪水当量kg/m²を返す。 */
        double meltKgM2(int cell, long fromTick, long toTick, boolean contaminated);

        /** この入力が確定済みで冪等に照会可能な末尾tick。HydrologyServiceはこの時刻を超えて涵養を確定しない。 */
        default long readyThroughTick() {
            return Long.MAX_VALUE;
        }
    }

    /** 端数加算結果。offeredMgはWaterSources.applyRechargeへ渡す非負整数mg、nextRemainderMgは[0, 1)。 */
    public record Accumulation(long offeredMg, BigDecimal nextRemainderMg) {
        public Accumulation {
            if (offeredMg < 0 || nextRemainderMg == null
                    || nextRemainderMg.signum() < 0 || nextRemainderMg.compareTo(BigDecimal.ONE) >= 0)
                throw new IllegalArgumentException("涵養端数計算結果が不正です");
        }
    }

    private static final Map<String, SourceSpec> SPECS;
    static {
        var map = new LinkedHashMap<String, SourceSpec>();
        register(map, "SURFACE", "nw05", "raw_water", 12_000_000L, "0.25", RainAcceptance.RAW_ONLY);
        register(map, "SURFACE", "nw06", "raw_water", 1_500_000L, "0.30", RainAcceptance.RAW_ONLY);
        register(map, "SURFACE", "nw16", "raw_water", 600_000L, "0.25", RainAcceptance.RAW_ONLY);
        register(map, "AQUIFER", "a01_central", "clean_water", 626_724L, "0.00", RainAcceptance.NONE);
        register(map, "AQUIFER", "a02_agriculture", "raw_water", 772_100L, "0.15", RainAcceptance.RAW_ONLY);
        register(map, "AQUIFER", "a03_mining", "contaminated_water", 487_650L, "0.05", RainAcceptance.CONTAMINATED_ONLY);
        register(map, "AQUIFER", "a04_arid", "polluted_seawater", 568_400L, "0.00", RainAcceptance.NONE);
        register(map, "AQUIFER", "a05_industry", "contaminated_water", 561_850L, "0.10", RainAcceptance.CONTAMINATED_ONLY);
        register(map, "AQUIFER", "a06_coast", "polluted_seawater", 499_600L, "0.00", RainAcceptance.NONE);
        register(map, "AQUIFER", "a07_north", "raw_water", 601_450L, "0.08", RainAcceptance.RAW_ONLY);
        SPECS = Collections.unmodifiableMap(map);
    }

    private static void register(Map<String, SourceSpec> map, String kindName, String localKey,
                                 String qualityPath, long areaM2, String cr, RainAcceptance acceptance) {
        var spec = new SourceSpec(kindName, localKey, qualityPath, areaM2, new BigDecimal(cr), acceptance);
        map.put(spec.storageKey(), spec);
    }

    private HydrologyModel() {}

    public static String storageKey(String kindName, String localKey) {
        return kindName + ":" + localKey;
    }

    public static String storageKey(WaterSourceKey key) {
        return storageKey(key.kind().name(), key.localKey());
    }

    public static Map<String, SourceSpec> specs() {
        return SPECS;
    }

    public static Optional<SourceSpec> spec(String kindName, String localKey) {
        return Optional.ofNullable(SPECS.get(storageKey(kindName, localKey)));
    }

    public static Optional<SourceSpec> spec(WaterSourceKey key) {
        return spec(key.kind().name(), key.localKey());
    }

    /** 単一日長区間[fromTick, toTick]の経過GAME秒を累計時刻の桁落ちなしで算出する。 */
    public static BigDecimal deltaGameSeconds(long fromTick, long toTick, long ticksPerDay) {
        if (fromTick < 0 || toTick <= fromTick || ticksPerDay <= 0)
            throw new IllegalArgumentException("涵養区間または日長が不正です");
        return BigDecimal.valueOf(toTick - fromTick)
                .multiply(SECONDS_PER_GAME_DAY, PRECISION)
                .divide(BigDecimal.valueOf(ticksPerDay), PRECISION);
    }

    /**
     * 1気象フレーム区間の有効涵養量（精密BigDecimal mg）を算出する。
     * Q8同品質規則に従い、受入対象外の雨・降雪は0として扱う。
     */
    public static BigDecimal intervalRechargeMg(SourceSpec spec, DynamicWaterSources.CellWeights weights,
                                                WeatherFrame frame, long fromTick, long toTick,
                                                double deltaGameSeconds, MeltInput meltInput) {
        if (!Double.isFinite(deltaGameSeconds) || deltaGameSeconds < 0)
            throw new IllegalArgumentException("涵養計算区間が不正です");
        return intervalRechargeMg(spec, weights, frame, fromTick, toTick,
                BigDecimal.valueOf(deltaGameSeconds), meltInput);
    }

    /** 日長履歴から直接算出したBigDecimal GAME秒で有効涵養量を算出する（長期稼働時の桁落ち防止）。 */
    public static BigDecimal intervalRechargeMg(SourceSpec spec, DynamicWaterSources.CellWeights weights,
                                                WeatherFrame frame, long fromTick, long toTick,
                                                BigDecimal deltaGameSeconds, MeltInput meltInput) {
        Objects.requireNonNull(spec);
        Objects.requireNonNull(frame);
        Objects.requireNonNull(deltaGameSeconds);
        Objects.requireNonNull(meltInput);
        if (fromTick < 0 || toTick <= fromTick || deltaGameSeconds.signum() < 0)
            throw new IllegalArgumentException("涵養計算区間が不正です");
        if (spec.acceptance() == RainAcceptance.NONE || spec.rechargeCoefficient().signum() == 0 || spec.catchmentAreaM2() == 0)
            return BigDecimal.ZERO;
        Objects.requireNonNull(weights);
        boolean wantContaminated = spec.acceptance() == RainAcceptance.CONTAMINATED_ONLY;
        double weightedRainRate = 0.0;
        double weightedMeltKgM2 = 0.0;
        int[] cells = weights.cells();
        double[] w = weights.weights();
        for (int i = 0; i < cells.length; i++) {
            int cell = cells[i];
            double weight = w[i];
            double rainRate = frame.get(cell, WeatherFrame.RAIN);
            if (rainRate > 0) {
                boolean contaminated = WeatherState.isContaminatedRain(
                        (int) frame.get(cell, WeatherFrame.EVENTS),
                        frame.get(cell, WeatherFrame.POLLUTION));
                if (contaminated == wantContaminated) {
                    weightedRainRate += rainRate * weight;
                }
            }
            double melt = meltInput.meltKgM2(cell, fromTick, toTick, wantContaminated);
            if (!Double.isFinite(melt) || melt < 0)
                throw new IllegalArgumentException("融雪入力が不正です: " + melt);
            if (melt > 0) {
                weightedMeltKgM2 += melt * weight;
            }
        }
        if (weightedRainRate == 0.0 && weightedMeltKgM2 == 0.0) return BigDecimal.ZERO;
        BigDecimal weightedDepthKgM2 = BigDecimal.ZERO;
        if (weightedRainRate > 0.0) {
            weightedDepthKgM2 = BigDecimal.valueOf(weightedRainRate).multiply(deltaGameSeconds, PRECISION);
        }
        if (weightedMeltKgM2 > 0.0) {
            weightedDepthKgM2 = weightedDepthKgM2.add(BigDecimal.valueOf(weightedMeltKgM2), PRECISION);
        }
        return weightedDepthKgM2
                .multiply(BigDecimal.valueOf(spec.catchmentAreaM2()), PRECISION)
                .multiply(spec.rechargeCoefficient(), PRECISION)
                .multiply(MG_PER_KG, PRECISION);
    }

    /** 既存の1 mg未満端数へ今回増分を加算し、整数mgと繰越端数[0, 1)へ分解する。 */
    public static Accumulation accumulate(BigDecimal remainderMg, BigDecimal deltaMg) {
        Objects.requireNonNull(remainderMg);
        Objects.requireNonNull(deltaMg);
        if (remainderMg.signum() < 0 || remainderMg.compareTo(BigDecimal.ONE) >= 0)
            throw new IllegalArgumentException("保存端数が[0, 1)の範囲外です: " + remainderMg);
        if (deltaMg.signum() < 0)
            throw new IllegalArgumentException("涵養増分は非負が必要です: " + deltaMg);
        BigDecimal total = remainderMg.add(deltaMg, PRECISION);
        BigDecimal whole = total.setScale(0, RoundingMode.FLOOR);
        if (whole.compareTo(MAX_LONG) > 0)
            throw new ArithmeticException("涵養量がlong上限を超過しました: " + whole);
        long offered = whole.longValueExact();
        BigDecimal nextRemainder = total.subtract(whole, PRECISION);
        return new Accumulation(offered, nextRemainder);
    }
}
