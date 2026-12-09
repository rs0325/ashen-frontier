package io.github.rs0325.ashenfrontier.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.catalog.RelicCatalog;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PaneModelTest {
    @Test void legacyWindowsRemainIdenticalAndNewPanesShareMultipartModels() throws Exception {
        var baseline = json("catalog/legacy-window-models.json");
        assertEquals(16, baseline.size());
        for (var entry : baseline.entrySet())
            assertEquals(entry.getValue(), json("assets/ashen_frontier/models/block/" + entry.getKey() + ".json"), entry.getKey());
        for (String kind : new String[]{"clear", "clouded", "cracked", "broken"}) {
            String old = kind + "_glass_window", id = kind + "_glass_pane";
            assertTrue(RelicCatalog.isLegacy(old));
            assertFalse(RelicCatalog.isLegacy(id));
            assertEquals(old, RelicCatalog.require(old).recovery());
            assertEquals(id, RelicCatalog.require(id).recovery());
            var multipart = json("assets/ashen_frontier/blockstates/" + id + ".json").getAsJsonArray("multipart");
            assertEquals(5, multipart.size());
            assertFalse(multipart.get(0).getAsJsonObject().has("when"));
            assertEquals("ashen_frontier:block/" + id + "_post",
                    multipart.get(0).getAsJsonObject().getAsJsonObject("apply").get("model").getAsString());
            String[] names = {"north", "east", "south", "west"};
            for (int i = 0; i < 4; i++) {
                var part = multipart.get(i+1).getAsJsonObject();
                assertEquals(1, part.getAsJsonObject("when").size());
                assertTrue(part.getAsJsonObject("when").get(names[i]).getAsBoolean());
                var apply = part.getAsJsonObject("apply");
                assertEquals("ashen_frontier:block/" + id + "_arm", apply.get("model").getAsString());
                assertEquals(i * 90, apply.has("y") ? apply.get("y").getAsInt() : 0);
            }
            for (String part : new String[]{"_post", "_arm"}) {
                var original = json("assets/ashen_frontier/models/block/" + id + part + ".json");
                assertEquals("minecraft:cutout", original.get("render_type").getAsString());
                assertEquals(part.equals("_arm") && kind.equals("broken") ? 4 : 1, original.getAsJsonArray("elements").size());
                if (part.equals("_arm") && kind.equals("broken")) {
                    var elements = original.getAsJsonArray("elements");
                    for (int idx = 2; idx < 4; idx++) {
                        var faces = elements.get(idx).getAsJsonObject().getAsJsonObject("faces");
                        for (String front : new String[]{"east", "west"})
                            assertFalse(faces.getAsJsonObject(front).has("uv"), "残片正面のUV固定を解除すること: " + idx + "/" + front);
                        for (var entry : faces.entrySet()) {
                            if (entry.getKey().equals("east") || entry.getKey().equals("west")) continue;
                            assertTrue(entry.getValue().getAsJsonObject().has("uv"), "破断端面にUVが必要: " + idx + "/" + entry.getKey());
                        }
                    }
                }
                for (int variant = 0; variant < 2; variant++) {
                    var elements = original.deepCopy().getAsJsonArray("elements");
                    if (variant == 1)
                        assertNotNull(elements.get(0).getAsJsonObject().getAsJsonObject("faces").remove("east"));
                    var invalid = new ArrayList<String>();
                    for (int index = 0; index < elements.size(); index++) {
                        var box = elements.get(index).getAsJsonObject();
                        var faces = box.getAsJsonObject("faces");
                        var from = box.getAsJsonArray("from");
                        var to = box.getAsJsonArray("to");
                        for (String name : new String[]{"west", "east", "down", "up", "north", "south"}) {
                            int axis = name.equals("west") || name.equals("east") ? 0 : name.equals("down") || name.equals("up") ? 1 : 2;
                            boolean positive = name.equals("east") || name.equals("up") || name.equals("south");
                            int u = (axis+1)%3, v = (axis+2)%3;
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
                    }
                    if (variant == 1)
                        assertEquals(List.of("0/east"), invalid, "外面欠落の負例を拒否できない: " + id + part);
                    else
                        assertTrue(invalid.isEmpty(), "外面の欠落または完全埋没面の出力: " + id + part + " " + invalid);
                }
            }
            assertEquals("ashen_frontier:item/display_window", json("assets/ashen_frontier/models/item/" + id + ".json").get("parent").getAsString());
            for (String lang : new String[]{"en_us", "ja_jp"})
                assertTrue(json("assets/ashen_frontier_core/lang/" + lang + ".json").has("block.ashen_frontier." + id));
        }
    }

    private JsonObject json(String path) throws Exception {
        try (var reader = new InputStreamReader(getClass().getResourceAsStream("/" + path), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
