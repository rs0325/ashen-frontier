package io.github.rs0325.ashenfrontier.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.catalog.RelicCatalog;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RepresentativeMaterialTest {
    private static final Map<String, String[]> MATERIALS = Map.of(
            "concrete", new String[]{"Concrete", "コンクリート"},
            "reinforced_concrete", new String[]{"Reinforced Concrete", "鉄筋コンクリート"},
            "corroded_steel", new String[]{"Corroded Steel", "腐食鋼板"},
            "firebrick", new String[]{"Firebrick", "耐火煉瓦"},
            "insulation", new String[]{"Insulation", "断熱材"},
            "chemical_tile", new String[]{"Chemical-resistant Tile", "耐薬品タイル"},
            "shielding", new String[]{"Shielding", "遮蔽材"},
            "composite", new String[]{"Composite", "複合材"});

    @Test
    void eightLegacyWallsRetainIdsAndShareRecoveryAndMaterialUnits() {
        assertEquals(8, RelicCatalog.entries().stream().filter(e -> RelicCatalog.isLegacyWall(e.id())).count());
        for (var material : MATERIALS.entrySet()) {
            var floor = RelicCatalog.require(material.getKey() + "_floor");
            var wall = RelicCatalog.require(material.getKey() + "_wall");
            assertTrue(RelicCatalog.isLegacyWall(wall.id()));
            assertFalse(RelicCatalog.isLegacyWall(floor.id()));
            assertEquals(floor.id(), wall.recovery());
            assertEquals(floor.id(), floor.recovery());
            assertEquals(floor.material(), wall.material());
            assertEquals(floor.hardness(), wall.hardness());
            assertEquals(floor.massKg(), wall.massKg());
            assertEquals(material.getValue()[0], floor.en());
            assertEquals(material.getValue()[1], floor.ja());
        }
    }

    @Test
    void generatedRecoveryAndToolTagsMatchBothIds() throws Exception {
        String pickaxe = json("data/minecraft/tags/block/mineable/pickaxe.json").toString();
        for (String material : MATERIALS.keySet()) {
            for (String suffix : new String[]{"floor", "wall"}) {
                String id = material + "_" + suffix;
                var loot = json("data/ashen_frontier/loot_table/blocks/" + id + ".json");
                var pools = loot.getAsJsonArray("pools");
                assertEquals(1, pools.size(), id);
                var pool = pools.get(0).getAsJsonObject();
                assertEquals(1, pool.get("rolls").getAsInt(), id);
                var entries = pool.getAsJsonArray("entries");
                assertEquals(1, entries.size(), id);
                assertEquals("ashen_frontier:" + material + "_floor", entries.get(0).getAsJsonObject().get("name").getAsString());
                assertTrue(pool.get("conditions").toString().contains("#ashen_frontier:rock_tools"), id);
                assertTrue(pickaxe.contains("ashen_frontier:" + id), id);
            }
        }
    }

    @Test
    void legacyAndRepresentativeModelsShareSixFacesWithDistinctTopAndSide() throws Exception {
        for (String material : MATERIALS.keySet()) {
            var floor = json("assets/ashen_frontier/models/block/" + material + "_floor.json");
            var wall = json("assets/ashen_frontier/models/block/" + material + "_wall.json");
            assertEquals(floor, wall, material);
            var textures = floor.getAsJsonObject("textures");
            if (material.equals("concrete") || material.equals("reinforced_concrete")) {
                assertEquals("minecraft:block/cube_all", floor.get("parent").getAsString(), material);
                assertEquals("ashen_frontier:block/" + material + "_floor", textures.get("all").getAsString(), material);
                assertNull(getClass().getResource("/assets/ashen_frontier/textures/block/" + material + "_floor_top.png"), material);
                assertNull(getClass().getResource("/assets/ashen_frontier/textures/block/" + material + "_floor_side.png"), material);
                var image = ImageIO.read(getClass().getResource("/assets/ashen_frontier/textures/block/" + material + "_floor.png"));
                assertEquals(16, image.getWidth());
                assertEquals(16, image.getHeight());
            } else {
                assertEquals("ashen_frontier:block/" + material + "_floor_top", textures.get("top").getAsString());
                assertEquals(textures.get("top"), textures.get("bottom"));
                assertEquals("ashen_frontier:block/" + material + "_floor_side", textures.get("side").getAsString());
                for (String face : new String[]{"top", "side"}) {
                    var image = ImageIO.read(getClass().getResource("/assets/ashen_frontier/textures/block/" + material + "_floor_" + face + ".png"));
                    assertEquals(16, image.getWidth());
                    assertEquals(16, image.getHeight());
                }
            }
        }
    }

    private JsonObject json(String path) throws Exception {
        try (var reader = new InputStreamReader(getClass().getResourceAsStream("/" + path), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
