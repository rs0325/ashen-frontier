package io.github.rs0325.ashenfrontier.core;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StarterPackageTest {
    @Test void approvedQuantitySpeciesAndBilingualInstructions() throws Exception {
        var values=new HashMap<String,Integer>();
        try(var input=getClass().getResourceAsStream("/data/ashen_frontier/shelter/starter-package.json")) {
            var data=JsonParser.parseReader(new InputStreamReader(input,StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals(1,data.get("version").getAsInt());
            for(var element:data.getAsJsonArray("items")) {
                var row=element.getAsJsonObject();
                assertNull(values.put(row.get("key").getAsString(),row.get("count").getAsInt()),"配布キーの重複");
                var item=row.get("item").getAsString();
                assertTrue(io.github.rs0325.ashenfrontier.core.catalog.RelicCatalog.entries().stream().anyMatch(e->e.id().equals(item))
                        ||io.github.rs0325.ashenfrontier.core.catalog.NatureCatalog.entries().stream().anyMatch(e->e.id().equals(item)),"未承認の品目: "+item);
            }
        }
        assertEquals(15,values.get("water"));
        assertTrue(1.45*values.get("cans")+4.5*values.get("rations")>=50,"Q8の食品量");
        assertEquals(16,values.get("barley")+values.get("soybean")+values.get("greens"));
        assertEquals(4,values.get("flax"));
        assertEquals(6,values.get("willow"));
        assertEquals(1,values.get("fungus"));
        for(var lang:java.util.List.of("ja_jp","en_us"))try(var input=getClass().getResourceAsStream("/assets/ashen_frontier/lang/"+lang+".json")) {
            var text=JsonParser.parseReader(new InputStreamReader(input,StandardCharsets.UTF_8)).getAsJsonObject();
            for(var key:java.util.List.of("pending","welcome","instructions","unsafe","cursor","no_room"))
                assertFalse(text.get("shelter.ashen_frontier."+key).getAsString().isBlank());
        }
    }
}
