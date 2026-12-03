package io.github.rs0325.ashenfrontier.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.catalog.NatureCatalog;
import io.github.rs0325.ashenfrontier.core.catalog.RelicCatalog;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NaturalWoodModelTest {
    @Test void shapesMassAndLegacyIdsMatchTheContract() throws Exception {
        for (String id : List.of("dead_tree","fallen_log")) {
            assertTrue(RelicCatalog.isLegacy(id));
            assertEquals("minecraft:oak_log", NatureCatalog.require(id).recovery());
            assertEquals("minecraft:block/cube_all", json("assets/ashen_frontier/models/block/"+id).get("parent").getAsString());
        }
        for (String id : List.of("eroded_wood","decomposed_wood")) {
            assertFalse(RelicCatalog.isLegacy(id));
            assertFalse(NatureCatalog.require(id).loose());
            assertEquals("ashen_frontier:item/display_block",json("assets/ashen_frontier/models/item/"+id).get("parent").getAsString());
            var model=json("assets/ashen_frontier/models/block/"+id);
            var elements=model.getAsJsonArray("elements");
            assertEquals(id.equals("eroded_wood")?1:3,elements.size());
            for(var element:elements) {
                var box=element.getAsJsonObject();
                assertEquals(0,box.getAsJsonArray("from").get(1).getAsInt());
                assertTrue(box.getAsJsonArray("to").get(1).getAsInt()<=(id.equals("eroded_wood")?16:8));
                assertEquals(6,box.getAsJsonObject("faces").size());
            }
            assertTrue(validMass(json("data/ashen_frontier/data_maps/item/material").getAsJsonObject("values").getAsJsonObject("ashen_frontier:"+id)));
        }
        var changed=json("data/ashen_frontier/data_maps/item/material").getAsJsonObject("values").getAsJsonObject("ashen_frontier:eroded_wood").deepCopy();
        changed.addProperty("mass_kg",4);
        assertFalse(validMass(changed),"質量を1値変えた負例を拒否");
    }

    @Test void allAxesKeepEndFacesAndNoRecipesAreIntroduced() throws Exception {
        var states=json("assets/ashen_frontier/blockstates/eroded_wood").getAsJsonObject("variants");
        assertEquals(3,states.size());
        for (String axis : List.of("x","y","z")) {
            String path=states.getAsJsonObject("axis="+axis).get("model").getAsString().substring("ashen_frontier:".length());
            var model=json("assets/ashen_frontier/"+path.replace("block/","models/block/"));
            var faces=model.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
            for (String face : List.of("west","east","up","down","north","south")) {
                boolean end=switch(axis) {case "x"->face.equals("west")||face.equals("east");case "y"->face.equals("up")||face.equals("down");default->face.equals("north")||face.equals("south");};
                assertEquals(end?"#end":"#all",faces.getAsJsonObject(face).get("texture").getAsString());
            }
        }
        for (String id : List.of("eroded_wood","decomposed_wood")) {
            assertNull(getClass().getResource("/data/ashen_frontier/recipe/"+id+".json"));
            var loot=json("data/ashen_frontier/loot_table/blocks/"+id);
            var entry=loot.getAsJsonArray("pools").get(0).getAsJsonObject().getAsJsonArray("entries").get(0).getAsJsonObject();
            assertEquals(id.equals("eroded_wood")?"minecraft:oak_log":"ashen_frontier:wood_scrap",entry.get("name").getAsString());
            assertFalse(entry.has("functions"));
        }
    }

    private boolean validMass(JsonObject value) { return value.get("mass_kg").getAsDouble()==1; }

    private JsonObject json(String path) throws Exception {
        try(var reader=new InputStreamReader(getClass().getResourceAsStream("/"+path+".json"),StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
