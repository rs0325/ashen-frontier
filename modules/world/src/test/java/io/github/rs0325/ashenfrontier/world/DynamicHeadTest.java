package io.github.rs0325.ashenfrontier.world;

import org.junit.jupiter.api.Test;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class DynamicHeadTest {
    private static MapVersion earth002() throws Exception {
        try (var stream = DynamicHeadTest.class.getResourceAsStream("/data/ashen_frontier/fixed_map/earth_002/manifest.json")) {
            assertNotNull(stream);
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(stream.readAllBytes()));
            return new MapVersion("earth_002", 1, hash);
        }
    }

    @Test
    void dynamicHeadFormulaMatchesFloorBoundsAndAvoidsOverflow() {
        assertEquals(60, DynamicWaterSources.dynamicHeadY(60, 78, 0L, 112_810_320_000_000L));
        assertEquals(72, DynamicWaterSources.dynamicHeadY(60, 78, 75_206_880_000_000L, 112_810_320_000_000L));
        assertEquals(71, DynamicWaterSources.dynamicHeadY(60, 78, 75_206_880_000_000L - 1L, 112_810_320_000_000L));
        assertEquals(77, DynamicWaterSources.dynamicHeadY(60, 78, 112_810_320_000_000L - 1L, 112_810_320_000_000L));
        assertEquals(78, DynamicWaterSources.dynamicHeadY(60, 78, 112_810_320_000_000L, 112_810_320_000_000L));
        // Long.MAX_VALUE近傍でもオーバーフローしない（Long.MAX_VALUEは奇数のため /2 は厳密な半分未満でfloor=155）
        assertEquals(171, DynamicWaterSources.dynamicHeadY(140, 172, Long.MAX_VALUE - 1L, Long.MAX_VALUE));
        assertEquals(172, DynamicWaterSources.dynamicHeadY(140, 172, Long.MAX_VALUE, Long.MAX_VALUE));
        assertEquals(155, DynamicWaterSources.dynamicHeadY(140, 172, Long.MAX_VALUE / 2, Long.MAX_VALUE));
        assertEquals(156, DynamicWaterSources.dynamicHeadY(140, 172, (Long.MAX_VALUE - 1L) / 2, Long.MAX_VALUE - 1L));
        // 連続水頭は1 mg減少で急落せず連続変化する
        double cont = DynamicWaterSources.continuousHeadY(60, 78, 75_206_880_000_000L - 4_000_000L, 112_810_320_000_000L);
        assertTrue(cont > 71.999 && cont < 72.0, "連続水頭: " + cont);
    }

    @Test
    void earth002AquifersMatchInitialHeadAndProvideNormalizedCellWeights() throws Exception {
        var version = earth002();
        var cat = FixedWaterSources.catalogue(version);
        for (int i = 0; i < cat.layout.aquifers.size(); i++) {
            var a = cat.layout.aquifers.get(i);
            var def = cat.definitions.stream()
                    .filter(d -> d.key().localKey().equals(a.id()))
                    .findFirst().orElseThrow();
            var stock = def.stock().orElseThrow();
            assertEquals(a.head(), DynamicWaterSources.dynamicHeadY(a.low(), a.high(), stock.initialMg(), stock.capacityMg()), a.id() + " の初期水頭一致");
            assertEquals(a.low(), DynamicWaterSources.dynamicHeadY(a.low(), a.high(), 0L, stock.capacityMg()), a.id() + " の枯渇時水頭");
            assertEquals(a.high(), DynamicWaterSources.dynamicHeadY(a.low(), a.high(), stock.capacityMg(), stock.capacityMg()), a.id() + " の満水時水頭");
        }
        var weights = DynamicWaterSources.weatherCellWeights(version);
        for (String id : List.of("nw05", "nw06", "nw16", "a01_central", "a02_agriculture",
                "a03_mining", "a04_arid", "a05_industry", "a06_coast", "a07_north")) {
            var w = weights.get(id);
            assertNotNull(w, id + " の気象セル重みが存在する");
            double sum = 0;
            for (int j = 0; j < w.cells().length; j++) {
                assertTrue(w.cells()[j] >= 0 && w.cells()[j] < 4096, "セル範囲外");
                assertTrue(w.weights()[j] > 0 && w.weights()[j] <= 1.0, "重み範囲外");
                sum += w.weights()[j];
            }
            assertEquals(1.0, sum, 1e-12, id + " の重み合計は1.0");
        }
    }
}
