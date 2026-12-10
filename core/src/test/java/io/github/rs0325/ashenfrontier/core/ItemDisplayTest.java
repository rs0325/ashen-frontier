package io.github.rs0325.ashenfrontier.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.catalog.NatureCatalog;
import io.github.rs0325.ashenfrontier.core.catalog.RelicCatalog;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ItemDisplayTest {
    private static final String[] GROUPS = {"block","detail","window","small","handheld"};
    private static final String[] CONTEXTS = {"ground","firstperson_righthand","firstperson_lefthand",
            "thirdperson_righthand","thirdperson_lefthand","gui"};
    private static final double[][] SCALES = {{.25,.40,.375,.625},{.25,.40,.375,.625},{.50,.68,.55,1},{.50,.68,.55,1},{.50,.68,.85,1}};
    private static final Set<String> HANDHELDS = Set.of("stone_hammer", "simple_wrench");
    private static final Set<String> DETAILS = Set.of("concrete_fence", "reinforced_concrete_fence", "corroded_steel_fence", "corroded_steel_pipe_casing", "corroded_steel_cable_casing", "firebrick_pipe_casing", "insulation_pipe_casing", "insulation_cable_casing", "chemical_tile_pipe_casing", "composite_fence", "composite_pipe_casing", "composite_cable_casing", "damaged_reactor_casing", "spalled_reinforced_concrete", "severely_spalled_reinforced_concrete", "exposed_rebar", "corroded_exposed_rebar", "split_timber_board", "rotten_timber_board", "intact_steel_beam", "weathered_steel_beam", "pitted_steel_beam", "section_loss_steel_beam", "intact_medium_steel_beam", "weathered_medium_steel_beam", "pitted_medium_steel_beam", "section_loss_medium_steel_beam", "intact_small_steel_beam", "weathered_small_steel_beam", "pitted_small_steel_beam", "section_loss_small_steel_beam", "coated_steel_sheet", "coated_corrugated_steel_sheet", "rusted_steel_sheet", "rusted_corrugated_steel_sheet", "perforated_steel_sheet", "perforated_corrugated_steel_sheet", "remnant_steel_sheet", "remnant_corrugated_steel_sheet", "exposed_rebar_mesh", "corroded_rebar_mesh", "thinned_rebar_mesh", "broken_rebar_mesh", "lightly_spalled_reinforced_concrete_mesh", "spalled_reinforced_concrete_mesh", "severely_spalled_reinforced_concrete_mesh");

    @Test void allCatalogItemsInheritExactlyOneCompleteDisplay() throws Exception {
        var parents = new LinkedHashMap<String,JsonObject>();
        var models = new LinkedHashMap<String,JsonObject>();
        for (String group : GROUPS) parents.put(group, json("models/item/display_" + group));
        for (var entry : Stream.concat(NatureCatalog.entries().stream(),RelicCatalog.entries().stream()).toList())
            if (!entry.fluid()) models.put(entry.id(),json("models/item/" + entry.id()));
        models.put("contamination_meter",json("models/item/contamination_meter"));
        assertEquals(List.of(), invalid(models,parents));
        var changed = new LinkedHashMap<String,JsonObject>(parents);
        var parent = parents.get("window").deepCopy();
        parent.getAsJsonObject("display").getAsJsonObject("ground").getAsJsonArray("scale").set(0,new com.google.gson.JsonPrimitive(.51));
        changed.put("window",parent);
        assertTrue(invalid(models,changed).contains("window/ground/scale"), "指定値1つの変異を拒否する");
        var changedTrans = new LinkedHashMap<String,JsonObject>(parents);
        var blockParent = parents.get("block").deepCopy();
        blockParent.getAsJsonObject("display").getAsJsonObject("firstperson_righthand").getAsJsonArray("translation").set(2,new com.google.gson.JsonPrimitive(-4));
        changedTrans.put("block",blockParent);
        assertTrue(invalid(models,changedTrans).contains("block/firstperson_righthand/translation"), "一人称translationの変異を拒否する");
        var removed = new LinkedHashMap<String,JsonObject>(models);
        removed.remove("exposed_rebar_mesh");
        assertTrue(invalid(removed,parents).contains("exposed_rebar_mesh/missing"), "分類から1件欠落した負例を拒否する");
        var wrong = new LinkedHashMap<String,JsonObject>(models);
        var item = models.get("clear_glass_window").deepCopy(); item.addProperty("parent","ashen_frontier:item/display_small");
        wrong.put("clear_glass_window",item);
        assertTrue(invalid(wrong,parents).contains("clear_glass_window/category"), "誤分類を拒否する");
    }

    private List<String> invalid(Map<String,JsonObject> models, Map<String,JsonObject> parents) {
        var errors = new ArrayList<String>();
        for (int g=0;g<GROUPS.length;g++) {
            var parent = parents.get(GROUPS[g]);
            boolean handheld = GROUPS[g].equals("handheld");
            String expectedBase = handheld ? "minecraft:item/handheld" : g>=2 ? "minecraft:item/generated" : "minecraft:block/block";
            if (!parent.get("parent").getAsString().equals(expectedBase))
                errors.add(GROUPS[g]+"/base");
            var display = parent.getAsJsonObject("display");
            if (!display.keySet().equals(Set.of(CONTEXTS))) errors.add(GROUPS[g]+"/contexts");
            for (String context : CONTEXTS) {
                boolean first=context.startsWith("firstperson"), third=context.startsWith("thirdperson");
                boolean left=context.endsWith("lefthand");
                double scale=SCALES[g][first?1:third?2:context.equals("ground")?0:3];
                double[] rotation=first
                        ? (handheld ? (left ? new double[]{0,90,-25} : new double[]{0,-90,25})
                            : g>=2 ? new double[]{0,-90,25} : new double[]{0,left?225:45,0})
                        : third
                            ? (handheld ? (left ? new double[]{0,90,-55} : new double[]{0,-90,55})
                                : g>=2 ? new double[]{0,0,0} : new double[]{75,45,0})
                        : context.equals("gui")&&g<2 ? new double[]{30,225,0}:new double[]{0,0,0};
                double[] translation=first ? (g>=2 ? new double[]{1.13,3.2,1.13}:new double[]{0,0,0})
                        : third ? (handheld ? new double[]{0,4,0.5} : new double[]{0,g>=2?3:2.5,g>=2?1:0})
                        : context.equals("ground")?new double[]{0,g>=2?2:3,0}:new double[]{0,0,0};
                for (String field : new String[]{"scale","rotation","translation"}) {
                    var values=display.getAsJsonObject(context).getAsJsonArray(field);
                    double[] expected=field.equals("scale")?new double[]{scale,scale,scale}:field.equals("rotation")?rotation:translation;
                    for (int i=0;i<3;i++) if (values.get(i).getAsDouble()!=expected[i]) { errors.add(GROUPS[g]+"/"+context+"/"+field); break; }
                }
            }
        }
        var seen = new HashSet<String>();
        for (var entry : Stream.concat(NatureCatalog.entries().stream(),RelicCatalog.entries().stream()).toList()) {
            if (entry.fluid()) continue;
            String id=entry.id();
            if (!seen.add(id)) errors.add(id+"/duplicate");
            var model=models.get(id);
            if (model==null) { errors.add(id+"/missing"); continue; }
            String group=id.endsWith("_window")||id.endsWith("_glass_pane")?"window"
                    : HANDHELDS.contains(id)?"handheld"
                    : DETAILS.contains(id)?"detail"
                    : entry.kind().equals("item")||entry.kind().equals("natural")&&!Set.of("dead_tree","fallen_log","eroded_wood","decomposed_wood").contains(id)||id.endsWith("_door")?"small":"block";
            if (!model.get("parent").getAsString().equals("ashen_frontier:item/display_"+group)) errors.add(id+"/category");
            if (model.has("display")) errors.add(id+"/duplicated_display");
            if (group.equals("block")||group.equals("detail")) {
                if (!model.get("loader").getAsString().equals("neoforge:composite")
                        || model.getAsJsonObject("children").size()!=1) errors.add(id+"/geometry");
            } else if (model.has("loader")||!model.getAsJsonObject("textures").has("layer0")) errors.add(id+"/flat");
        }
        seen.add("contamination_meter");
        var meter=models.get("contamination_meter");
        if (meter==null) errors.add("contamination_meter/missing");
        else if (!meter.get("parent").getAsString().equals("ashen_frontier:item/display_small")
                || meter.has("display") || meter.has("loader")
                || !meter.getAsJsonObject("textures").has("layer0")) errors.add("contamination_meter/category");
        if (!seen.equals(models.keySet())) errors.add("coverage");
        return errors;
    }

    @Test void allOldAndNewWindowIconsHaveTwoPixelTransparentMargins() throws Exception {
        int checked=0;
        for (var entry:RelicCatalog.entries()) {
            if (!entry.id().endsWith("_window")&&!entry.id().endsWith("_glass_pane")) continue;
            var image=ImageIO.read(getClass().getResource("/assets/ashen_frontier/textures/item/"+entry.id()+".png"));
            assertEquals(16,image.getWidth());assertEquals(16,image.getHeight());
            int pixels=0;
            for (int y=0;y<16;y++) for(int x=0;x<16;x++) {
                int alpha=image.getRGB(x,y)>>>24;
                if (x<2||x>=14||y<2||y>=14) assertEquals(0,alpha,entry.id());
                if (alpha>0) pixels++;
            }
            assertTrue(pixels>0&&pixels<144,entry.id());
            checked++;
        }
        assertEquals(12,checked);
    }

    private JsonObject json(String path) throws Exception {
        try(var reader=new InputStreamReader(getClass().getResourceAsStream("/assets/ashen_frontier/"+path+".json"),StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
