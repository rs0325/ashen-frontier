package io.github.rs0325.ashenfrontier.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.catalog.RelicCatalog;
import org.junit.jupiter.api.Test;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Map;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;

class RuinCatalogTest {
    private record SpalledSpec(String recovery, double massKg, int minCount, int maxCount, double steelChance,
                               int doubleCount, double doubleSteelChance) {
        SpalledSpec(String recovery, double massKg, int minCount, int maxCount, double steelChance) {
            this(recovery, massKg, minCount, maxCount, steelChance, minCount, steelChance);
        }
    }

    private static final Map<String, SpalledSpec> SPALLED = Map.ofEntries(
            Map.entry("exposed_rebar_mesh", new SpalledSpec("steel_scrap", 0.45, 3, 3, 0)),
            Map.entry("corroded_rebar_mesh", new SpalledSpec("steel_scrap", 0.4, 2, 3, 0)),
            Map.entry("thinned_rebar_mesh", new SpalledSpec("steel_scrap", 0.3, 2, 2, 0)),
            Map.entry("broken_rebar_mesh", new SpalledSpec("steel_scrap", 0.15, 1, 1, 0)),
            Map.entry("lightly_spalled_reinforced_concrete_mesh", new SpalledSpec("concrete_rubble", 0.9, 3, 3, 0)),
            Map.entry("spalled_reinforced_concrete_mesh", new SpalledSpec("concrete_rubble", 0.75, 2, 2, 0.5)),
            Map.entry("severely_spalled_reinforced_concrete_mesh", new SpalledSpec("concrete_rubble", 0.5, 1, 1, 1.0)),
            Map.entry("lightly_broken_concrete", new SpalledSpec("concrete_rubble", 0.9, 3, 3, 0)),
            Map.entry("broken_concrete", new SpalledSpec("concrete_rubble", 0.75, 2, 2, 0)),
            Map.entry("severely_broken_concrete", new SpalledSpec("concrete_rubble", 0.5, 1, 1, 0)),
            Map.entry("lightly_broken_hollow_concrete", new SpalledSpec("concrete_rubble", 0.75, 2, 2, 0)),
            Map.entry("broken_hollow_concrete", new SpalledSpec("concrete_rubble", 0.5, 1, 2, 0)),
            Map.entry("severely_broken_hollow_concrete", new SpalledSpec("concrete_rubble", 0.35, 1, 1, 0)),
            Map.entry("lightly_spalled_brickwork", new SpalledSpec("brick_rubble", 0.9, 3, 3, 0)),
            Map.entry("spalled_brickwork", new SpalledSpec("brick_rubble", 0.75, 2, 2, 0)),
            Map.entry("severely_spalled_brickwork", new SpalledSpec("brick_rubble", 0.5, 1, 1, 0)),
            Map.entry("lightly_spalled_reinforced_concrete_stairs", new SpalledSpec("concrete_rubble", 0.68, 2, 2, 0)),
            Map.entry("lightly_spalled_reinforced_concrete_slab", new SpalledSpec("concrete_rubble", 0.45, 1, 2, 0, 3, 0)),
            Map.entry("spalled_reinforced_concrete_stairs", new SpalledSpec("concrete_rubble", 0.56, 1, 2, 0.375)),
            Map.entry("spalled_reinforced_concrete_slab", new SpalledSpec("concrete_rubble", 0.38, 1, 1, 0.25, 2, 0.5)),
            Map.entry("severely_spalled_reinforced_concrete_stairs", new SpalledSpec("concrete_rubble", 0.38, 1, 1, 0.75)),
            Map.entry("severely_spalled_reinforced_concrete_slab", new SpalledSpec("concrete_rubble", 0.25, 1, 1, 0.5, 1, 1.0)),
            Map.entry("lightly_broken_concrete_stairs", new SpalledSpec("concrete_rubble", 0.68, 2, 2, 0)),
            Map.entry("lightly_broken_concrete_slab", new SpalledSpec("concrete_rubble", 0.45, 1, 2, 0, 3, 0)),
            Map.entry("broken_concrete_stairs", new SpalledSpec("concrete_rubble", 0.56, 1, 2, 0)),
            Map.entry("broken_concrete_slab", new SpalledSpec("concrete_rubble", 0.38, 1, 1, 0, 2, 0)),
            Map.entry("severely_broken_concrete_stairs", new SpalledSpec("concrete_rubble", 0.38, 1, 1, 0)),
            Map.entry("severely_broken_concrete_slab", new SpalledSpec("concrete_rubble", 0.25, 1, 1, 0, 1, 0)),
            Map.entry("lightly_spalled_brickwork_stairs", new SpalledSpec("brick_rubble", 0.68, 2, 2, 0)),
            Map.entry("lightly_spalled_brickwork_slab", new SpalledSpec("brick_rubble", 0.45, 1, 2, 0, 3, 0)),
            Map.entry("spalled_brickwork_stairs", new SpalledSpec("brick_rubble", 0.56, 1, 2, 0)),
            Map.entry("spalled_brickwork_slab", new SpalledSpec("brick_rubble", 0.38, 1, 1, 0, 2, 0)),
            Map.entry("severely_spalled_brickwork_stairs", new SpalledSpec("brick_rubble", 0.38, 1, 1, 0)),
            Map.entry("severely_spalled_brickwork_slab", new SpalledSpec("brick_rubble", 0.25, 1, 1, 0, 1, 0)));

    private static final Map<String, Double> STEEL_BEAM_MASS = Map.ofEntries(
            Map.entry("intact_steel_beam", 1.0),
            Map.entry("weathered_steel_beam", 0.9),
            Map.entry("pitted_steel_beam", 0.75),
            Map.entry("section_loss_steel_beam", 0.5),
            Map.entry("intact_medium_steel_beam", 0.5),
            Map.entry("weathered_medium_steel_beam", 0.45),
            Map.entry("pitted_medium_steel_beam", 0.38),
            Map.entry("section_loss_medium_steel_beam", 0.25),
            Map.entry("intact_small_steel_beam", 0.25),
            Map.entry("weathered_small_steel_beam", 0.22),
            Map.entry("pitted_small_steel_beam", 0.18),
            Map.entry("section_loss_small_steel_beam", 0.12));

    @Test
    void newMaterialsHaveCorrectToolsStaticLootAndSixteenPixelAssets() throws Exception {
        var pickaxe = values("data/minecraft/tags/block/mineable/pickaxe.json");
        var axe = values("data/minecraft/tags/block/mineable/axe.json");
        int count = 0;
        for (var entry : RelicCatalog.entries()) {
            if (!entry.kind().equals("structure")) continue;
            var lootStr = json("data/ashen_frontier/loot_table/blocks/" + entry.id() + ".json").toString();
            assertTrue(lootStr.contains(entry.material().equals("wood") ? "wood_tools" : "rock_tools"),
                    "構成物の工具条件欠落: " + entry.id());
        }
        for (var entry : RelicCatalog.entries()) {
            if (entry.shape() == null) continue;
            String id = "ashen_frontier:" + entry.id();
            var spalled = SPALLED.get(entry.id());
            assertEquals(spalled != null ? spalled.recovery() : entry.id(), entry.recovery(), id);
            assertEquals(2, entry.hardness());
            double expectedMass = spalled != null ? spalled.massKg()
                    : STEEL_BEAM_MASS.getOrDefault(entry.id(), 1.0);
            assertEquals(expectedMass, entry.massKg(), id);
            assertTrue(entry.material().equals("wood") ? axe.contains(id) && !pickaxe.contains(id)
                    : pickaxe.contains(id) && !axe.contains(id), id);
            var lootJson = json("data/ashen_frontier/loot_table/blocks/" + entry.id() + ".json");
            var loot = lootJson.toString();
            assertTrue(loot.contains(entry.material().equals("wood") ? "wood_tools" : "rock_tools"), id);
            if (spalled != null) {
                boolean isSlab = entry.id().endsWith("_slab");
                var pools = lootJson.getAsJsonArray("pools");
                int expectedPools = 1 + (isSlab ? (spalled.steelChance() > 0 ? 1 : 0) + (spalled.doubleSteelChance() > 0 ? 1 : 0)
                        : (spalled.steelChance() > 0 ? 1 : 0));
                assertEquals(expectedPools, pools.size(), id);
                var primary = pools.get(0).getAsJsonObject().getAsJsonArray("entries").get(0).getAsJsonObject();
                assertEquals("ashen_frontier:" + spalled.recovery(), primary.get("name").getAsString(), id);
                boolean hasDoubleOverride = isSlab && (spalled.doubleCount() != spalled.minCount() || spalled.minCount() != spalled.maxCount());
                int fnIndex = 0;
                if (spalled.minCount() != spalled.maxCount()) {
                    var countObj = primary.getAsJsonArray("functions").get(fnIndex++).getAsJsonObject().getAsJsonObject("count");
                    assertEquals("minecraft:uniform", countObj.get("type").getAsString(), id);
                    assertEquals(spalled.minCount(), countObj.get("min").getAsInt(), id);
                    assertEquals(spalled.maxCount(), countObj.get("max").getAsInt(), id);
                } else if (spalled.minCount() > 1) {
                    assertEquals(spalled.minCount(), primary.getAsJsonArray("functions").get(fnIndex++).getAsJsonObject().get("count").getAsInt(), id);
                }
                if (hasDoubleOverride) {
                    var doubleFn = primary.getAsJsonArray("functions").get(fnIndex++).getAsJsonObject();
                    assertEquals(spalled.doubleCount(), doubleFn.get("count").getAsInt(), id);
                    assertTrue(doubleFn.getAsJsonArray("conditions").toString().contains("\"type\":\"double\""), id);
                }
                if (fnIndex == 0) {
                    assertFalse(primary.has("functions"), id);
                } else {
                    assertEquals(fnIndex, primary.getAsJsonArray("functions").size(), id);
                }
                if (isSlab && (spalled.steelChance() > 0 || spalled.doubleSteelChance() > 0)) {
                    var singleBonus = pools.get(1).getAsJsonObject();
                    assertEquals("ashen_frontier:steel_scrap",
                            singleBonus.getAsJsonArray("entries").get(0).getAsJsonObject().get("name").getAsString(), id);
                    assertTrue(singleBonus.getAsJsonArray("conditions").toString().contains("\"chance\":" + spalled.steelChance()), id);
                    assertTrue(singleBonus.getAsJsonArray("conditions").toString().contains("minecraft:inverted"), id);
                    var doubleBonus = pools.get(2).getAsJsonObject();
                    assertEquals("ashen_frontier:steel_scrap",
                            doubleBonus.getAsJsonArray("entries").get(0).getAsJsonObject().get("name").getAsString(), id);
                    assertTrue(doubleBonus.getAsJsonArray("conditions").toString().contains("\"type\":\"double\""), id);
                    if (spalled.doubleSteelChance() < 1.0) {
                        assertTrue(doubleBonus.getAsJsonArray("conditions").toString().contains("\"chance\":" + spalled.doubleSteelChance()), id);
                    }
                } else if (spalled.steelChance() > 0) {
                    var bonusPool = pools.get(1).getAsJsonObject();
                    assertEquals("ashen_frontier:steel_scrap",
                            bonusPool.getAsJsonArray("entries").get(0).getAsJsonObject().get("name").getAsString(), id);
                    if (spalled.steelChance() < 1.0) {
                        assertTrue(bonusPool.getAsJsonArray("conditions").toString().contains("\"chance\":" + spalled.steelChance()), id);
                    }
                }
            }
            String textureId = RelicCatalog.textureId(entry.id());
            var png = getClass().getResource("/assets/ashen_frontier/textures/block/" + textureId + ".png");
            assertNotNull(png, id);
            if (entry.shape().equals("stairs") || entry.shape().equals("slab") || entry.id().endsWith("_glass")
                    || entry.id().endsWith("_medium_steel_beam") || entry.id().endsWith("_small_steel_beam")) {
                assertNotEquals(entry.id(), textureId, "階段・ハーフ・フルブロックガラス・中小鉄骨は共有画像を使う: " + id);
                assertNull(getClass().getResource("/assets/ashen_frontier/textures/block/" + entry.id() + ".png"),
                        "重複PNGが残存: " + id);
            }
            var image = ImageIO.read(png);
            assertEquals(16, image.getWidth(), id);
            assertEquals(16, image.getHeight(), id);
            for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
                int alpha = image.getRGB(x,y) >>> 24;
                assertTrue(alpha == 0 || alpha == 255, id);
                if (!entry.id().endsWith("_glass_window") && !entry.id().endsWith("_glass_pane")
                        && !entry.id().endsWith("_glass")) assertEquals(255, alpha, id);
            }
            count++;
        }
        assertEquals(117, count);
    }

    private HashSet<String> values(String path) throws Exception {
        var result = new HashSet<String>();
        for (var value : json(path).getAsJsonArray("values")) result.add(value.getAsString());
        return result;
    }

    private JsonObject json(String path) throws Exception {
        var resource = getClass().getResource("/" + path);
        assertNotNull(resource, path);
        try (var reader = new InputStreamReader(resource.openStream(), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
