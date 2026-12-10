package io.github.rs0325.ashenfrontier.core.catalog;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import java.util.Locale;

/** カタログItemの表示分類。形状は既存モデルを参照し、displayは分類の親だけに持つ。 */
enum ItemDisplay {
    BLOCK(.25, .40, .375, .625, false, "minecraft:block/block"),
    DETAIL(.25, .40, .375, .625, false, "minecraft:block/block"),
    WINDOW(.50, .68, .55, 1, true, "minecraft:item/generated"),
    SMALL(.50, .68, .55, 1, true, "minecraft:item/generated"),
    HANDHELD(.50, .68, .85, 1, true, "minecraft:item/handheld");

    final double ground, first, third, gui;
    final boolean flat;
    final String baseParent;
    ItemDisplay(double ground, double first, double third, double gui, boolean flat, String baseParent) {
        this.ground = ground; this.first = first; this.third = third; this.gui = gui; this.flat = flat; this.baseParent = baseParent;
    }

    String path() { return "display_" + name().toLowerCase(Locale.ROOT); }
    String parent() { return "ashen_frontier:item/" + path(); }

    static ItemDisplay of(NatureCatalog.Entry entry) {
        String id = entry.id();
        if (id.endsWith("_window") || id.endsWith("_glass_pane")) return WINDOW;
        if (entry.behavior().equals("simple_tool")) return HANDHELD;
        if (!entry.block() || entry.loose() || id.endsWith("_door")) return SMALL;
        if (id.endsWith("_fence") || id.endsWith("_casing")) return DETAIL;
        if (entry.shape() != null && switch (entry.shape()) {
            case "beam", "damaged_beam", "medium_beam", "damaged_medium_beam",
                    "small_beam", "damaged_small_beam", "rebar", "corroded_rebar", "spalled_rc", "severe_rc",
                    "rebar_mesh", "corroded_rebar_mesh", "thinned_rebar_mesh", "broken_rebar_mesh",
                    "lightly_spalled_rc_mesh", "spalled_rc_mesh", "severe_rc_mesh",
                    "sheet", "corrugated", "perforated_sheet", "perforated_corrugated",
                    "remnant_sheet", "remnant_corrugated", "split_board", "rotten_board" -> true;
            default -> false;
        }) return DETAIL;
        return BLOCK;
    }

    JsonObject model() {
        var model = new JsonObject();
        model.addProperty("parent", baseParent);
        var display = new JsonObject();
        boolean handheld = this == HANDHELD;
        for (String context : new String[]{"ground", "firstperson_righthand", "firstperson_lefthand",
                "thirdperson_righthand", "thirdperson_lefthand", "gui"}) {
            boolean firstPerson = context.startsWith("firstperson"), thirdPerson = context.startsWith("thirdperson");
            boolean left = context.endsWith("lefthand");
            double scale = firstPerson ? first : thirdPerson ? third : context.equals("ground") ? ground : gui;
            var transform = new JsonObject();
            double[] rotation = firstPerson
                    ? (handheld ? (left ? new double[]{0, 90, -25} : new double[]{0, -90, 25})
                        : flat ? new double[]{0, -90, 25} : new double[]{0, left ? 225 : 45, 0})
                    : thirdPerson
                        ? (handheld ? (left ? new double[]{0, 90, -55} : new double[]{0, -90, 55})
                            : flat ? new double[]{0, 0, 0} : new double[]{75, 45, 0})
                    : context.equals("gui") && !flat ? new double[]{30, 225, 0} : new double[]{0, 0, 0};
            double[] translation = firstPerson ? (flat ? new double[]{1.13, 3.2, 1.13} : new double[]{0, 0, 0})
                    : thirdPerson ? (handheld ? new double[]{0, 4, 0.5} : new double[]{0, flat ? 3 : 2.5, flat ? 1 : 0})
                    : context.equals("ground") ? new double[]{0, flat ? 2 : 3, 0} : new double[]{0, 0, 0};
            for (String field : new String[]{"rotation","translation","scale"}) {
                var array = new JsonArray();
                for (double value : field.equals("rotation") ? rotation : field.equals("translation") ? translation : new double[]{scale,scale,scale})
                    array.add(value);
                transform.add(field,array);
            }
            display.add(context, transform);
        }
        model.add("display", display);
        return model;
    }
}
