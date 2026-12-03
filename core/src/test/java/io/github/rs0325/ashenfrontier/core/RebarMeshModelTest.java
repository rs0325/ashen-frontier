package io.github.rs0325.ashenfrontier.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.catalog.RelicCatalog;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RebarMeshModelTest {
    private static final Map<String, String> PAIRS = Map.of(
            "exposed_rebar", "exposed_rebar_mesh",
            "corroded_exposed_rebar", "corroded_rebar_mesh",
            "spalled_reinforced_concrete", "spalled_reinforced_concrete_mesh",
            "severely_spalled_reinforced_concrete", "severely_spalled_reinforced_concrete_mesh");

    @Test
    void legacyGeometryAndModelsRemainIdenticalToV1() throws Exception {
        var baseline = json("catalog/legacy-rebar-models.json");
        for (var item : baseline.entrySet())
            assertEquals(item.getValue(), json("assets/ashen_frontier/models/block/" + item.getKey() + ".json"), item.getKey());
        assertEquals(16, baseline.size());
        assertEquals(16, RelicCatalog.entries().stream().filter(e -> RelicCatalog.isLegacy(e.id())).count());
        for (var pair : PAIRS.entrySet()) {
            var old = RelicCatalog.require(pair.getKey());
            var next = RelicCatalog.require(pair.getValue());
            assertTrue(RelicCatalog.isLegacy(old.id()));
            assertFalse(RelicCatalog.isLegacy(next.id()));
            assertEquals(old.id(), old.recovery());
            assertEquals(next.id(), next.recovery());
            assertEquals(old.hardness(), next.hardness());
            assertEquals(old.massKg(), next.massKg());
            assertEquals(old.material(), next.material());
        }
    }

    @Test
    void everyMeshFaceMatchesTheExposedBoundary() throws Exception {
        for (String id : PAIRS.values()) for (String suffix : new String[]{"", "_east", "_south", "_west"}) {
            var original = json("assets/ashen_frontier/models/block/" + id + suffix + ".json");
            int cases = id.equals("exposed_rebar_mesh") && suffix.isEmpty() ? 2 : 1;
            for (int variant = 0; variant < cases; variant++) {
                var model = original.deepCopy();
                var elements = model.getAsJsonArray("elements");
                if (variant == 1)
                    assertNotNull(elements.get(0).getAsJsonObject().getAsJsonObject("faces").remove("west"));
                var invalid = new ArrayList<String>();
                int count = 0;
                for (int index = 0; index < elements.size(); index++) {
                    var box = elements.get(index).getAsJsonObject();
                    var faces = box.getAsJsonObject("faces");
                    for (String name : new String[]{"west", "east", "down", "up", "north", "south"}) {
                        int axis = name.equals("west") || name.equals("east") ? 0 : name.equals("down") || name.equals("up") ? 1 : 2;
                        boolean positive = name.equals("east") || name.equals("up") || name.equals("south");
                        int u = (axis+1)%3, v = (axis+2)%3;
                        var from = box.getAsJsonArray("from");
                        var to = box.getAsJsonArray("to");
                        boolean exposed = false;
                        for (int x = from.get(u).getAsInt(); x < to.get(u).getAsInt(); x++)
                            for (int y = from.get(v).getAsInt(); y < to.get(v).getAsInt(); y++) {
                                double[] point = new double[3];
                                point[axis] = (positive ? to : from).get(axis).getAsDouble() + (positive ? .01 : -.01);
                                point[u] = x+.5; point[v] = y+.5;
                                boolean inside = false;
                                for (var other : elements) {
                                    var low = other.getAsJsonObject().getAsJsonArray("from");
                                    var high = other.getAsJsonObject().getAsJsonArray("to");
                                    if (point[0] > low.get(0).getAsDouble() && point[0] < high.get(0).getAsDouble()
                                            && point[1] > low.get(1).getAsDouble() && point[1] < high.get(1).getAsDouble()
                                            && point[2] > low.get(2).getAsDouble() && point[2] < high.get(2).getAsDouble()) inside = true;
                                }
                                if (!inside) exposed = true;
                            }
                        if (exposed != faces.has(name)) invalid.add(index + "/" + name);
                    }
                    count += faces.size();
                }
                if (variant == 1)
                    assertEquals(List.of("0/west"), invalid, "外面を1枚削除した負例を拒否できない: " + id);
                else
                    assertTrue(invalid.isEmpty(), "外面の欠落または完全埋没面の出力: " + id + suffix + " " + invalid);
                assertTrue(count < (id.contains("reinforced_concrete") ? 84 : 72), id);
            }
        }
    }

    private JsonObject json(String path) throws Exception {
        try (var reader = new InputStreamReader(getClass().getResourceAsStream("/" + path), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
