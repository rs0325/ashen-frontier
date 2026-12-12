package io.github.rs0325.ashenfrontier.agriculture;

import io.github.rs0325.ashenfrontier.core.ItemPropertyMath;
import io.github.rs0325.ashenfrontier.core.food.IntakeRules;
import io.github.rs0325.ashenfrontier.primitive.HearthHeat;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class CookingModelTest {
    private static final double COOKED_LIFETIME_S = 20 * 86_400.0;
    private static final double DRIED_LIFETIME_S = 200 * 86_400.0;

    private record ExpectedFood(String id, double massKg, double energyJ, double proteinKg, double fatKg,
                                double waterKg, Set<String> vitamins) {}

    private static final List<ExpectedFood> EXPECTED_FOODS = List.of(
            new ExpectedFood("grain_meal", 0.25, 3_500_000, 0.025, 0.005, 0.025, Set.of()),
            new ExpectedFood("cooked_staple", 0.65, 3_500_000, 0.025, 0.005, 0.400, Set.of()),
            new ExpectedFood("cooked_soy", 0.30, 1_750_000, 0.035, 0.019, 0.200, Set.of("fat_soluble")),
            new ExpectedFood("vegetable_soup", 0.65, 300_000, 0.005, 0.002, 0.600, Set.of("c", "fat_soluble")),
            new ExpectedFood("dried_vegetables", 0.05, 300_000, 0.005, 0.002, 0.010, Set.of("c", "fat_soluble")),
            new ExpectedFood("dried_mushrooms", 0.04, 350_000, 0.008, 0.001, 0.005, Set.of("fat_soluble"))
    );

    private static final Map<String, Double> RAW_UNIT_MASS = Map.of(
            "ashen_frontier:barley_grain", 0.025,
            "ashen_frontier:soybean", 0.025,
            "ashen_frontier:leafy_greens", 0.25,
            "ashen_frontier:oyster_mushroom", 0.25
    );

    @Test
    void standardDietMeetsDailyNutritionAndWaterBudget() throws Exception {
        String nutritionJson = readText("/data/ashen_frontier/data_maps/item/nutrition.json");
        String staple = extractObjectBlock(nutritionJson, "ashen_frontier:cooked_staple");
        String soy = extractObjectBlock(nutritionJson, "ashen_frontier:cooked_soy");
        String soup = extractObjectBlock(nutritionJson, "ashen_frontier:vegetable_soup");

        // 標準食: 麦乾燥0.5 kg(粥2) + 大豆0.2 kg(煮大豆2) + 葉菜0.25 kg(野菜汁1)
        double energy = extractDouble(staple, "energy_joules") * 2 + extractDouble(soy, "energy_joules") * 2 + extractDouble(soup, "energy_joules");
        double protein = extractDouble(staple, "protein_kg") * 2 + extractDouble(soy, "protein_kg") * 2 + extractDouble(soup, "protein_kg");
        double fat = extractDouble(staple, "fat_kg") * 2 + extractDouble(soy, "fat_kg") * 2 + extractDouble(soup, "fat_kg");
        double foodWater = extractDouble(staple, "water_kg") * 2 + extractDouble(soy, "water_kg") * 2 + extractDouble(soup, "water_kg");
        Set<String> vitamins = new HashSet<>();
        vitamins.addAll(extractStringArray(staple, "vitamin_groups"));
        vitamins.addAll(extractStringArray(soy, "vitamin_groups"));
        vitamins.addAll(extractStringArray(soup, "vitamin_groups"));

        assertTrue(energy >= 10_000_000.0, "energy=" + energy);
        assertTrue(protein >= 0.060, "protein=" + protein);
        assertTrue(fat >= 0.040, "fat=" + fat);
        assertTrue(foodWater > 1.0 && foodWater < 3.0, "foodWater=" + foodWater);
        assertEquals(Set.of("c", "fat_soluble"), vitamins);
    }

    @Test
    void actualSevenRecipeJsonFilesCloseMassBalanceAndConditions() throws Exception {
        String materialJson = readText("/data/ashen_frontier/data_maps/item/material.json");
        Map<String, Double> unitMass = new java.util.HashMap<>(RAW_UNIT_MASS);
        for (var f : EXPECTED_FOODS) {
            String key = "ashen_frontier:" + f.id();
            unitMass.put(key, extractDouble(extractObjectBlock(materialJson, key), "mass_kg"));
        }

        List<String> recipes = List.of(
                "grain_meal", "cooked_staple", "soak_soybean", "cooked_soy",
                "vegetable_soup", "dried_vegetables", "dried_mushrooms");
        for (String name : recipes) {
            String json = readText("/data/ashen_frontier/recipe/agriculture/" + name + ".json");
            String inputItem = extractFirstString(json, "\"(?:item|items)\"\\s*:\\s*\"([^\"]+)\"");
            String processingBlock = extractObjectBlock(json, "processing");
            int inputCount = (int) extractDouble(processingBlock, "count");
            double waterKg = processingBlock.contains("\"water\"")
                    ? extractDouble(extractObjectBlock(processingBlock, "water"), "mass_kg")
                    : 0.0;
            double lossKg = extractDouble(processingBlock, "loss_kg");

            String outputsPart = json.substring(json.indexOf("\"outputs\""));
            String outputItem = extractFirstString(outputsPart, "\"id\"\\s*:\\s*\"([^\"]+)\"");
            int outputCount = (int) extractDouble(outputsPart, "count");

            double inMass = unitMass.get(inputItem) * inputCount + waterKg;
            double outMass = unitMass.get(outputItem) * outputCount + lossKg;
            assertEquals(inMass, outMass, 1e-9, "JSON mass balance failed for " + name);
        }

        String stapleJson = readText("/data/ashen_frontier/recipe/agriculture/cooked_staple.json");
        assertEquals(120.0, extractDouble(stapleJson, "duration_seconds"), 1e-9);
        assertEquals(2.0, extractDouble(stapleJson.substring(stapleJson.indexOf("\"outputs\"")), "count"), 1e-9);

        String soyJson = readText("/data/ashen_frontier/recipe/agriculture/cooked_soy.json");
        assertEquals(180.0, extractDouble(soyJson, "duration_seconds"), 1e-9);
        assertEquals(2.0, extractDouble(soyJson.substring(soyJson.indexOf("\"outputs\"")), "count"), 1e-9);

        String soupJson = readText("/data/ashen_frontier/recipe/agriculture/vegetable_soup.json");
        assertEquals(90.0, extractDouble(soupJson, "duration_seconds"), 1e-9);

        String soakJson = readText("/data/ashen_frontier/recipe/agriculture/soak_soybean.json");
        assertTrue(soakJson.contains("\"type\": \"ashen_frontier:food_soaking\""), "soak uses food_soaking type");
        assertEquals(43200.0, extractDouble(soakJson, "duration_seconds"), 1e-9);

        String dryVegJson = readText("/data/ashen_frontier/recipe/agriculture/dried_vegetables.json");
        String tempBlock = extractObjectBlock(dryVegJson, "temperature_k");
        assertEquals(323.15, extractDouble(tempBlock, "min"), 1e-9);
        assertEquals(333.15, extractDouble(tempBlock, "max"), 1e-9);
        assertEquals(21600.0, extractDouble(dryVegJson, "duration_seconds"), 1e-9);

        String dryMushJson = readText("/data/ashen_frontier/recipe/agriculture/dried_mushrooms.json");
        assertEquals(21600.0, extractDouble(dryMushJson, "duration_seconds"), 1e-9);
    }

    @Test
    void nutritionAndMaterialJsonMatchExpectedDefinitions() throws Exception {
        String nutritionJson = readText("/data/ashen_frontier/data_maps/item/nutrition.json");
        String materialJson = readText("/data/ashen_frontier/data_maps/item/material.json");

        for (var spec : EXPECTED_FOODS) {
            String key = "ashen_frontier:" + spec.id();
            String nBlock = extractObjectBlock(nutritionJson, key);
            String mBlock = extractObjectBlock(materialJson, key);

            assertEquals(spec.energyJ(), extractDouble(nBlock, "energy_joules"), 1e-6, key);
            assertEquals(spec.proteinKg(), extractDouble(nBlock, "protein_kg"), 1e-9, key);
            assertEquals(spec.fatKg(), extractDouble(nBlock, "fat_kg"), 1e-9, key);
            assertEquals(spec.waterKg(), extractDouble(nBlock, "water_kg"), 1e-9, key);
            assertEquals(spec.vitamins(), extractStringArray(nBlock, "vitamin_groups"), key);
            assertEquals(spec.massKg(), extractDouble(mBlock, "mass_kg"), 1e-9, key);
            assertTrue(spec.waterKg() < spec.massKg(), "water must be less than total mass: " + key);
        }
    }

    @Test
    void relativeRotAndContaminationQuantitativeInheritance() {
        double rawRef = 0.5 * COOKED_LIFETIME_S;
        double driedRef = IntakeRules.inheritedRot(rawRef, "leafy_greens", "dried_vegetables");
        assertEquals(0.5, driedRef / DRIED_LIFETIME_S, 1e-12);

        double rawMass = 0.25;
        double driedMass = 0.05;
        double rawLead = 1.0e-7;
        double driedLead = rawLead * rawMass / driedMass;
        assertEquals(5.0e-7, driedLead, 1e-18);
        assertEquals(IntakeRules.Status.INELIGIBLE,
                IntakeRules.check("dried_vegetables", "", driedMass, 0.1,
                        Set.of("c", "fat_soluble"), Map.of("lead", driedLead), "", 0, true, 0).status());

        double dryProgress = ItemPropertyMath.rotProgress(0.0, 86_400.0, 333.15, 293.15, 2.0);
        assertEquals(16.0 * 86_400.0, dryProgress, 1e-3);
        assertTrue(dryProgress / COOKED_LIFETIME_S < 1.0);
        double agedDryProgress = ItemPropertyMath.rotProgress(5.0 * 86_400.0, 86_400.0, 333.15, 293.15, 2.0);
        assertTrue(agedDryProgress / COOKED_LIFETIME_S >= 1.0);
    }

    @Test
    void hearthSideRackTempWorksAcrossSeasonsAndStopsWhenCooled() {
        // 外気 5C(278.15K)〜30C(303.15K) で稼働中炉(弱火450 K〜焼成1123 K)の横は 323.15〜333.15 K に収まる
        for (double ambient : new double[]{278.15, 288.15, 293.15, 303.15}) {
            double simmer = HearthHeat.hearthSideRackTempK(ambient, 450.0);
            assertTrue(simmer >= 323.15 && simmer <= 333.15, "ambient=" + ambient + " simmer=" + simmer);
            double hot = HearthHeat.hearthSideRackTempK(ambient, 1000.0);
            assertTrue(hot >= 323.15 && hot <= 333.15, "ambient=" + ambient + " hot=" + hot);
            double maxHearth = HearthHeat.hearthSideRackTempK(ambient, 1123.15);
            assertTrue(maxHearth >= 323.15 && maxHearth <= 333.15, "ambient=" + ambient + " max=" + maxHearth);
            // 炉が 400 K（423.15 K未満）まで冷えると 323.15 K を下回って停止
            double cooled = HearthHeat.hearthSideRackTempK(ambient, 400.0);
            assertTrue(cooled < 323.15, "ambient=" + ambient + " cooled=" + cooled);
        }
        // 氷点下(270K)では乾燥開始しない
        assertTrue(HearthHeat.hearthSideRackTempK(270.0, 1000.0) < 323.15);
    }

    private static String readText(String resourcePath) throws Exception {
        try (var in = CookingModelTest.class.getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Missing resource: " + resourcePath);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String extractObjectBlock(String json, String key) {
        int keyIdx = json.indexOf("\"" + key + "\"");
        assertTrue(keyIdx >= 0, "Missing JSON key: " + key);
        int open = json.indexOf('{', keyIdx);
        assertTrue(open >= 0, "Missing object open for: " + key);
        int depth = 0;
        for (int i = open; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '{') depth++;
            else if (c == '}') {
                depth--;
                if (depth == 0) return json.substring(open, i + 1);
            }
        }
        fail("Unclosed object for: " + key);
        return "";
    }

    private static double extractDouble(String block, String field) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*([0-9.eE+-]+)").matcher(block);
        assertTrue(m.find(), "Missing field " + field + " in " + block);
        return Double.parseDouble(m.group(1));
    }

    private static String extractFirstString(String block, String regex) {
        Matcher m = Pattern.compile(regex).matcher(block);
        assertTrue(m.find(), "Pattern not found: " + regex);
        return m.group(1);
    }

    private static Set<String> extractStringArray(String block, String field) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*\\[(.*?)]", Pattern.DOTALL).matcher(block);
        assertTrue(m.find(), "Missing array " + field + " in " + block);
        Set<String> out = new HashSet<>();
        Matcher item = Pattern.compile("\"([^\"]+)\"").matcher(m.group(1));
        while (item.find()) out.add(item.group(1));
        return out;
    }
}
