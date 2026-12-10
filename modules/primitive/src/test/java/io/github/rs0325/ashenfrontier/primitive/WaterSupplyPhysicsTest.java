package io.github.rs0325.ashenfrontier.primitive;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/** #110の吸上げ圧・雨水回収・日射蒸留・燃料蒸留熱収支・レシピデータの単体テスト。 */
class WaterSupplyPhysicsTest {
    private static JsonObject read(String path) {
        var stream = WaterSupplyPhysicsTest.class.getResourceAsStream("/data/ashen_frontier/" + path + ".json");
        assertNotNull(stream, path);
        return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    @Test
    void handPumpSuctionUsesRealMetersAndLocalPressure() {
        double seaLevelMax = HandPumpPhysics.maxSuctionHeadM(101325.0);
        assertEquals(7.2326, seaLevelMax, 0.01);
        assertTrue(HandPumpPhysics.canLift(70, 63, 101325.0)); // 7 m <= 7.23 m
        assertFalse(HandPumpPhysics.canLift(71, 63, 101325.0)); // 8 m > 7.23 m
        // 低気圧では同じ実ブロック差でも吸上げ限界が下がる（仮想標高25倍は使わない）
        double lowPressureMax = HandPumpPhysics.maxSuctionHeadM(60000.0);
        assertEquals(4.2828, lowPressureMax, 0.01);
        assertTrue(HandPumpPhysics.canLift(67, 63, 60000.0));
        assertFalse(HandPumpPhysics.canLift(68, 63, 60000.0));
        // 水頭がポンプ以上なら吸上げ高さ0 m
        assertEquals(0.0, HandPumpPhysics.suctionLiftM(60, 65));
        assertTrue(HandPumpPhysics.isFrozen(273.15));
        assertFalse(HandPumpPhysics.isFrozen(273.16));
        assertThrows(IllegalArgumentException.class, () -> HandPumpPhysics.maxSuctionHeadM(0));
    }

    @Test
    void rainCollectorAppliesAreaEfficiencyFreezingCoverAndQuality() {
        assertEquals(700_000L, RainCollectorPhysics.collectedMg(1.0, 290.0, true));
        assertEquals(1_750_000L, RainCollectorPhysics.collectedMg(2.5, 290.0, true));
        assertEquals(0L, RainCollectorPhysics.collectedMg(5.0, 273.15, true));
        assertEquals(0L, RainCollectorPhysics.collectedMg(5.0, 290.0, false));
        assertEquals(0L, RainCollectorPhysics.collectedMg(0.0, 290.0, true));
        assertTrue(RainCollectorPhysics.validRainQuality("ashen_frontier", "raw_water"));
        assertTrue(RainCollectorPhysics.validRainQuality("ashen_frontier", "contaminated_water"));
        assertFalse(RainCollectorPhysics.validRainQuality("ashen_frontier", "clean_water"));
        assertFalse(RainCollectorPhysics.validRainQuality("ashen_frontier", "toxic_water"));
    }

    @Test
    void solarStillIntegratesSunlightAndStopsWhenShadedNightOrFrozen() {
        assertEquals(SolarStillPhysics.BATCH_SOLAR_JOULES_M2,
                SolarStillPhysics.effectiveSolarJoulesM2(20_000_000.0, 293.15, 101325.0, true));
        assertEquals(0.0, SolarStillPhysics.effectiveSolarJoulesM2(20_000_000.0, 293.15, 101325.0, false));
        assertEquals(0.0, SolarStillPhysics.effectiveSolarJoulesM2(20_000_000.0, 273.15, 101325.0, true));
        assertEquals(0.0, SolarStillPhysics.effectiveSolarJoulesM2(0.0, 293.15, 101325.0, true));
    }

    @Test
    void fuelStillPreservesRealTimeHeatAndWoodFuelBalance() {
        var heat = new FuelStillHeat();
        heat.addFuel(2.0, 16_000_000.0); // 気乾薪2 kg = 32 MJ
        // 20℃・1 atmから4 kg予熱（1.3376 MJ）＋2 kg蒸発（4.514 MJ）= 5.8516 MJ有効熱
        // 3 kW × 20% = 600 W → 9752.67実秒、薪消費約1.829 kg
        var step = heat.advance(9753.0, 9753.0 * 72.0, 293.15, 101325.0, true, true);
        assertEquals(FuelStillHeat.DISTILL_LATENT_J, heat.vaporJoules(), 1.0);
        assertEquals(373.15, heat.temperatureK(), 1e-6);
        assertEquals(1.8287, step.burnedKg(), 0.01);
        assertEquals(1_337_600.0, heat.sensibleJoules(), 1.0);
        // 燃焼停止後はGAME秒で冷却し、resetWaterで残り顕熱を全量精算する
        double coolDelta = heat.cool(86400.0, 293.15);
        assertTrue(coolDelta < 0);
        double resetDelta = heat.resetWater();
        assertEquals(-1_337_600.0, coolDelta + resetDelta, 1.0);
    }

    @Test
    void waterSupplyRecipesAndResearchMatchApprovedMassAndProgression() {
        var masses = read("data_maps/item/material").getAsJsonObject("values");
        assertEquals(2.1, masses.getAsJsonObject("ashen_frontier:hand_pump").get("mass_kg").getAsDouble(), 1e-9);
        assertEquals(4.5, masses.getAsJsonObject("ashen_frontier:rain_collector").get("mass_kg").getAsDouble(), 1e-9);
        assertEquals(4.0, masses.getAsJsonObject("ashen_frontier:solar_still").get("mass_kg").getAsDouble(), 1e-9);
        assertEquals(6.5, masses.getAsJsonObject("ashen_frontier:fuel_still").get("mass_kg").getAsDouble(), 1e-9);

        var solar = read("recipe/primitive/solar_distill");
        assertEquals("ashen_frontier:contaminated_water",
                solar.getAsJsonObject("processing").getAsJsonObject("water").get("quality").getAsString());
        assertEquals(4.0, solar.getAsJsonObject("processing").getAsJsonObject("water").get("mass_kg").getAsDouble(), 1e-9);
        assertEquals(2.0, solar.getAsJsonObject("processing").get("loss_kg").getAsDouble(), 1e-9);
        assertEquals(20_000_000.0, solar.getAsJsonObject("conditions").get("energy_joules").getAsDouble(), 1e-9);
        assertFalse(solar.getAsJsonObject("conditions").has("duration_seconds"));

        var fuel = read("recipe/primitive/fuel_distill");
        assertEquals("ashen_frontier:contaminated_water",
                fuel.getAsJsonObject("processing").getAsJsonObject("water").get("quality").getAsString());
        assertEquals(4_514_000.0, fuel.getAsJsonObject("conditions").get("energy_joules").getAsDouble(), 1e-9);
        assertFalse(fuel.getAsJsonObject("conditions").has("duration_seconds"));

        var research = read("ashen_frontier/research/t0/water_supply");
        assertEquals(2, research.getAsJsonArray("prerequisites").size());
        assertEquals(6, research.getAsJsonArray("unlocks").size());
    }

    @Test
    void fuelStillHeatThawsAfterColdIdleAndHaltsWhileAmbientFrozen() {
        var heat = new FuelStillHeat();
        heat.addFuel(3.0, 16_000_000.0);
        // 氷点下外気では蒸留進行しない（activeSeconds == 0, vapor == 0）
        var frozen = heat.advance(100.0, 7200.0, 270.0, 101325.0, true, true);
        assertEquals(0.0, frozen.activeSeconds());
        assertEquals(0.0, frozen.vaporJoulesAdded());
        assertTrue(heat.temperatureK() <= 273.15);

        // 外気が293.15 Kへ回復すれば凍結水温からでも加熱・蒸留が進行する
        var thawed = heat.advance(10_500.0, 10_500.0 * 72.0, 293.15, 101325.0, true, true);
        assertTrue(thawed.activeSeconds() > 0);
        assertEquals(373.15, heat.temperatureK(), 1e-6);
        assertEquals(FuelStillHeat.DISTILL_LATENT_J, heat.vaporJoules(), 1.0);
    }
}
