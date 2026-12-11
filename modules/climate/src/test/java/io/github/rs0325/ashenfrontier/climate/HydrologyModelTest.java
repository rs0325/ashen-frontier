package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.world.DynamicWaterSources;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class HydrologyModelTest {
    private static WeatherFrame uniformFrame(long tick, double rainRate, double snowRate, int events, double pollution) {
        double[] values = new double[WeatherFrame.CELLS * WeatherFrame.FIELDS];
        for (int i = 0; i < WeatherFrame.CELLS; i++) {
            int at = i * WeatherFrame.FIELDS;
            values[at + WeatherFrame.RAIN] = rainRate;
            values[at + WeatherFrame.SNOW] = snowRate;
            values[at + WeatherFrame.EVENTS] = events;
            values[at + WeatherFrame.POLLUTION] = pollution;
        }
        return new WeatherFrame(tick, 0, values);
    }

    @Test
    void allTenSourcesFollowCatchmentAreaAndQ8QualityRules() {
        var singleCell = new DynamicWaterSources.CellWeights(new int[]{0}, new double[]{1.0});
        // 通常雨: 1.0e-4 kg/(m^2 * GAME s) × 1000 GAME s = 0.1 kg/m^2
        var normalRain = uniformFrame(0, 1.0e-4, 0.0, 0, 0.0);
        // 酸性雨イベントによる汚染雨: 同強度
        var acidRain = uniformFrame(0, 1.0e-4, 0.0, WeatherEvent.ACID_RAIN.bit(), 0.0);
        // 大気汚染閾値超 (> 60e-9) による汚染雨
        var pollutedRain = uniformFrame(0, 1.0e-4, 0.0, 0, 70e-9);

        // 通常雨: raw_water 5水源のみ受入
        assertEquals(300_000_000_000L, offered("SURFACE", "nw05", singleCell, normalRain, 1000.0));
        assertEquals(45_000_000_000L, offered("SURFACE", "nw06", singleCell, normalRain, 1000.0));
        assertEquals(15_000_000_000L, offered("SURFACE", "nw16", singleCell, normalRain, 1000.0));
        assertEquals(11_581_500_000L, offered("AQUIFER", "a02_agriculture", singleCell, normalRain, 1000.0));
        assertEquals(4_811_600_000L, offered("AQUIFER", "a07_north", singleCell, normalRain, 1000.0));

        // 通常雨では clean / contaminated / polluted_seawater 水源は0 mg
        for (String id : List.of("a01_central", "a03_mining", "a04_arid", "a05_industry", "a06_coast")) {
            assertEquals(0L, offered("AQUIFER", id, singleCell, normalRain, 1000.0), id);
        }

        // 酸性雨・汚染雨: a03_mining / a05_industry のみ受入
        for (var frame : List.of(acidRain, pollutedRain)) {
            assertEquals(2_438_250_000L, offered("AQUIFER", "a03_mining", singleCell, frame, 1000.0));
            assertEquals(5_618_500_000L, offered("AQUIFER", "a05_industry", singleCell, frame, 1000.0));
            for (String id : List.of("nw05", "nw06", "nw16")) {
                assertEquals(0L, offered("SURFACE", id, singleCell, frame, 1000.0), id);
            }
            for (String id : List.of("a01_central", "a02_agriculture", "a04_arid", "a06_coast", "a07_north")) {
                assertEquals(0L, offered("AQUIFER", id, singleCell, frame, 1000.0), id);
            }
        }
    }

    @Test
    void intervalSplittingPreservesExactMilligramsWithRemainder() {
        var spec = HydrologyModel.spec("AQUIFER", "a07_north").orElseThrow();
        var weights = new DynamicWaterSources.CellWeights(new int[]{10, 11}, new double[]{0.3, 0.7});
        double[] values = new double[WeatherFrame.CELLS * WeatherFrame.FIELDS];
        // 微小雨量で端数繰越が何度も発生する条件
        values[10 * WeatherFrame.FIELDS + WeatherFrame.RAIN] = 1.234567e-13;
        values[11 * WeatherFrame.FIELDS + WeatherFrame.RAIN] = 2.345678e-13;
        var frame = new WeatherFrame(0, 0, values);

        double totalGameSeconds = 2160.0; // 600 tick at 24000 ticks/day
        var wholeDelta = HydrologyModel.intervalRechargeMg(spec, weights, frame, 0, 600,
                totalGameSeconds, HydrologyModel.MeltInput.ZERO);
        var wholeAcc = HydrologyModel.accumulate(BigDecimal.ZERO, wholeDelta);

        for (int splits : new int[]{2, 3, 5, 10, 60}) {
            long sumOffered = 0;
            BigDecimal rem = BigDecimal.ZERO;
            long step = 600 / splits;
            double dt = totalGameSeconds / splits;
            for (int i = 0; i < splits; i++) {
                var part = HydrologyModel.intervalRechargeMg(spec, weights, frame,
                        i * step, (i + 1) * step, dt, HydrologyModel.MeltInput.ZERO);
                var acc = HydrologyModel.accumulate(rem, part);
                sumOffered += acc.offeredMg();
                rem = acc.nextRemainderMg();
            }
            assertEquals(wholeAcc.offeredMg(), sumOffered, "splits=" + splits + " で整数mgが完全一致");
            assertTrue(wholeAcc.nextRemainderMg().subtract(rem).abs().compareTo(new BigDecimal("1e-20")) < 0,
                    "splits=" + splits + " の端数差: " + wholeAcc.nextRemainderMg().subtract(rem));
        }
    }

    @Test
    void snowfallIsExcludedFromImmediateRechargeWhileMeltInputIsAcceptedByQuality() {
        var rawSpec = HydrologyModel.spec("SURFACE", "nw05").orElseThrow();
        var contamSpec = HydrologyModel.spec("AQUIFER", "a05_industry").orElseThrow();
        var weights = new DynamicWaterSources.CellWeights(new int[]{5}, new double[]{1.0});
        // 降雪のみ（液体雨0）
        var snowOnly = uniformFrame(0, 0.0, 5.0e-4, 0, 0.0);
        assertEquals(0, HydrologyModel.intervalRechargeMg(rawSpec, weights, snowOnly, 0, 600, 2160.0,
                HydrologyModel.MeltInput.ZERO).signum(), "降雪は即時涵養へ混ぜない");
        assertEquals(0, HydrologyModel.intervalRechargeMg(contamSpec, weights, snowOnly, 0, 600, 2160.0,
                HydrologyModel.MeltInput.ZERO).signum(), "降雪は汚染帯水層へも混ぜない");

        // #178融雪入力：通常融雪0.02 kg/m^2、汚染融雪0.01 kg/m^2
        HydrologyModel.MeltInput melt = (cell, from, to, contaminated) -> contaminated ? 0.01 : 0.02;
        var rawMelt = HydrologyModel.accumulate(BigDecimal.ZERO,
                HydrologyModel.intervalRechargeMg(rawSpec, weights, snowOnly, 0, 600, 2160.0, melt));
        var contamMelt = HydrologyModel.accumulate(BigDecimal.ZERO,
                HydrologyModel.intervalRechargeMg(contamSpec, weights, snowOnly, 0, 600, 2160.0, melt));
        // nw05: 0.02 * 12_000_000 * 0.25 * 1_000_000 = 60_000_000_000 mg
        assertEquals(60_000_000_000L, rawMelt.offeredMg());
        // a05: 0.01 * 561_850 * 0.10 * 1_000_000 = 561_850_000 mg
        assertEquals(561_850_000L, contamMelt.offeredMg());
        assertEquals(Long.MAX_VALUE, HydrologyModel.MeltInput.ZERO.readyThroughTick());
    }

    @Test
    void longRunningDeltaGameSecondsAvoidsCancellationDrift() {
        // 100ゲーム年超の大きなtickでも単一日長区間の差分は桁落ちせず厳密に一致する
        long base = 100L * 24L * 24_000L;
        var whole = HydrologyModel.deltaGameSeconds(base, base + 600L, 24_000L);
        assertEquals(0, new BigDecimal("2160").compareTo(whole));
        var part1 = HydrologyModel.deltaGameSeconds(base, base + 200L, 24_000L);
        var part2 = HydrologyModel.deltaGameSeconds(base + 200L, base + 600L, 24_000L);
        assertEquals(0, whole.compareTo(part1.add(part2)));
    }

    private static long offered(String kindName, String localKey, DynamicWaterSources.CellWeights weights,
                                WeatherFrame frame, double deltaGameSeconds) {
        var spec = HydrologyModel.spec(kindName, localKey).orElseThrow();
        var delta = HydrologyModel.intervalRechargeMg(spec, weights, frame, 0, 600, deltaGameSeconds,
                HydrologyModel.MeltInput.ZERO);
        return HydrologyModel.accumulate(BigDecimal.ZERO, delta).offeredMg();
    }
}
