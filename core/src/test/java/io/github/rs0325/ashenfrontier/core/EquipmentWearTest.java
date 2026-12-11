package io.github.rs0325.ashenfrontier.core;

import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.catalog.RelicCatalog;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentWear;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class EquipmentWearTest {
    @Test
    void wearStagesAndPerformanceFactorsMatchDesignThresholds() {
        assertEquals(EquipmentWear.Stage.INTACT, EquipmentWear.stage(0, 100));
        assertEquals(1.0, EquipmentWear.factor(0, 100));
        assertEquals(EquipmentWear.Stage.INTACT, EquipmentWear.stage(74.99, 100));
        assertEquals(1.0, EquipmentWear.factor(74.99, 100));

        assertEquals(EquipmentWear.Stage.WORN, EquipmentWear.stage(75.0, 100));
        assertEquals(0.5, EquipmentWear.factor(75.0, 100));
        assertEquals(EquipmentWear.Stage.WORN, EquipmentWear.stage(99.0, 100));
        assertEquals(0.5, EquipmentWear.factor(99.0, 100));

        assertEquals(EquipmentWear.Stage.BROKEN, EquipmentWear.stage(100.0, 100));
        assertEquals(0.0, EquipmentWear.factor(100.0, 100));
        assertEquals(EquipmentWear.Stage.BROKEN, EquipmentWear.stage(120.0, 100));
        assertEquals(0.0, EquipmentWear.factor(120.0, 100));
    }

    @Test
    void repairDecaysMaxByTenPercentAndStopsAtThirtyPercentFloorForAllEquipmentMaxValues() {
        Map<Double, Double> expectedFloors = Map.of(
                200.0, 60.0,
                360.0, 108.0,
                240.0, 72.0,
                64.0, 19.0,
                80.0, 24.0,
                96.0, 29.0,
                120.0, 36.0
        );
        for (var entry : expectedFloors.entrySet()) {
            double initialMax = entry.getKey();
            double expectedMin = entry.getValue();
            assertEquals(expectedMin, EquipmentWear.minMaximum(initialMax), "M_min for " + initialMax);

            double currentMax = initialMax;
            for (int i = 0; i < 15; i++) {
                currentMax = EquipmentWear.repairedMaximum(currentMax, initialMax);
                assertTrue(currentMax >= expectedMin, "maximum never drops below M_min");
            }
            assertEquals(expectedMin, currentMax, "repeated repair converges to M_min for " + initialMax);
        }
    }

    @Test
    void wearByClampsAtMaximumWithoutDestroyingItem() {
        double next = EquipmentWear.clampWear(60, 10, 64);
        assertEquals(64.0, next);
        assertEquals(0.0, EquipmentWear.factor(next, 64));
    }

    @Test
    void solarTransmittanceInterpolatesWithWearFactor() {
        assertEquals(0.70, EquipmentWear.effectiveSolarTransmittance(0.70, 1.0), 1e-9);
        assertEquals(0.85, EquipmentWear.effectiveSolarTransmittance(0.70, 0.5), 1e-9);
        assertEquals(1.00, EquipmentWear.effectiveSolarTransmittance(0.70, 0.0), 1e-9);
    }

    @Test
    void coreRelicMassesAndEquipmentDataMapMatchDesignSpec() throws Exception {
        assertEquals(0.25, RelicCatalog.require("protective_gloves").massKg(), 1e-9);
        assertEquals(0.20, RelicCatalog.require("filter_cartridge").massKg(), 1e-9);
        assertEquals(0.05, RelicCatalog.require("seal_ring").massKg(), 1e-9);
        assertEquals(1.0, RelicCatalog.require("work_jacket").massKg(), 1e-9);
        assertEquals(1.0, RelicCatalog.require("work_boots").massKg(), 1e-9);

        try (var reader = new InputStreamReader(
                getClass().getResourceAsStream("/data/ashen_frontier/data_maps/item/equipment.json"),
                StandardCharsets.UTF_8)) {
            var values = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("values");
            assertEquals(3, values.size());
            assertEquals("chest", values.getAsJsonObject("ashen_frontier:work_jacket").get("slot").getAsString());
            assertEquals(200, values.getAsJsonObject("ashen_frontier:work_jacket").get("initial_wear_max").getAsInt());
            assertEquals("feet", values.getAsJsonObject("ashen_frontier:work_boots").get("slot").getAsString());
            assertEquals(360, values.getAsJsonObject("ashen_frontier:work_boots").get("initial_wear_max").getAsInt());
            assertEquals("hands", values.getAsJsonObject("ashen_frontier:protective_gloves").get("slot").getAsString());
            assertEquals(240, values.getAsJsonObject("ashen_frontier:protective_gloves").get("initial_wear_max").getAsInt());
            assertEquals(0.90, values.getAsJsonObject("ashen_frontier:protective_gloves").get("hand_contact_reduction").getAsDouble(), 1e-9);
        }
    }
}
