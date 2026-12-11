package io.github.rs0325.ashenfrontier.core.catalog;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import net.minecraft.data.CachedOutput;
import net.minecraft.data.DataProvider;
import net.minecraft.data.PackOutput;
import net.neoforged.neoforge.data.event.GatherDataEvent;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** カタログからアセットと回収テーブルを同時に生成し、参照元の二重管理を避ける。 */
public final class NatureDataProvider implements DataProvider {
    private final Path root;

    private NatureDataProvider(PackOutput output) {
        root = output.getOutputFolder();
    }

    public static void gatherData(GatherDataEvent event) {
        event.getGenerator().addProvider(event.includeClient() || event.includeServer(),
                new NatureDataProvider(event.getGenerator().getPackOutput()));
    }

    @Override
    public CompletableFuture<?> run(CachedOutput output) {
        List<CompletableFuture<?>> writes = new ArrayList<>();
        JsonObject english = new JsonObject();
        JsonObject japanese = new JsonObject();
        english.addProperty("itemGroup.ashen_frontier.building_blocks", "Building Blocks");
        japanese.addProperty("itemGroup.ashen_frontier.building_blocks", "建築ブロック");
        english.addProperty("itemGroup.ashen_frontier.natural_blocks", "Natural Blocks");
        japanese.addProperty("itemGroup.ashen_frontier.natural_blocks", "自然ブロック");
        english.addProperty("itemGroup.ashen_frontier.functional_blocks", "Functional Blocks");
        japanese.addProperty("itemGroup.ashen_frontier.functional_blocks", "機能ブロック");
        english.addProperty("itemGroup.ashen_frontier.tools", "Tools & Utilities");
        japanese.addProperty("itemGroup.ashen_frontier.tools", "ツール・実用");
        english.addProperty("itemGroup.ashen_frontier.food", "Food");
        japanese.addProperty("itemGroup.ashen_frontier.food", "食料");
        english.addProperty("itemGroup.ashen_frontier.materials", "Materials");
        japanese.addProperty("itemGroup.ashen_frontier.materials", "アイテム（素材）");
        english.addProperty("tooltip.ashen_frontier.recovery", "Recovers: %s");
        japanese.addProperty("tooltip.ashen_frontier.recovery", "回収先: %s");
        JsonArray pickaxe = new JsonArray();
        JsonArray soft = new JsonArray();
        JsonArray axe = new JsonArray();
        JsonArray shovel = new JsonArray();
        JsonArray simple = new JsonArray();
        JsonArray simpleTools = new JsonArray();
        Map<String, JsonArray> shapes = Map.of("fence", new JsonArray(), "door", new JsonArray(),
                "stairs", new JsonArray(), "slab", new JsonArray());
        for (var display : ItemDisplay.values())
            save(writes, output, "assets/ashen_frontier/models/item/" + display.path(), display.model().toString());
        for (var entry : RelicCatalog.entries()) {
            String id = entry.id();
            String key = (entry.block() ? "block." : "item.") + "ashen_frontier." + id;
            english.addProperty(key, entry.en());
            japanese.addProperty(key, entry.ja());
            if (entry.behavior().equals("simple_tool")) simpleTools.add("ashen_frontier:" + id);
            if (!entry.block()) continue;
            shapes.forEach((shape, values) -> {
                if (id.endsWith("_" + shape)) values.add("ashen_frontier:" + id);
            });
            (entry.kind().equals("equipment") ? simple : entry.material().equals("wood") ? axe : pickaxe).add("ashen_frontier:" + id);
            String recovery = "ashen_frontier:" + entry.recovery();
            String condition = entry.kind().equals("equipment")
                    ? ",{\"condition\":\"minecraft:match_tool\",\"predicate\":{\"items\":\"#ashen_frontier:simple_tools\"}}" : "";
            if (entry.kind().equals("structure")) condition += ",{\"condition\":\"minecraft:match_tool\",\"predicate\":{\"items\":\"#ashen_frontier:"
                    + (entry.material().equals("wood") ? "wood_tools" : "rock_tools") + "\"}}";
            if (id.endsWith("_door")) condition += ",{\"condition\":\"minecraft:block_state_property\",\"block\":\"ashen_frontier:"
                    + id + "\",\"properties\":{\"half\":\"lower\"}}";
            String functions = id.endsWith("_slab")
                    ? ",\"functions\":[{\"function\":\"minecraft:set_count\",\"count\":2,\"conditions\":[{\"condition\":\"minecraft:block_state_property\",\"block\":\"ashen_frontier:"
                    + id + "\",\"properties\":{\"type\":\"double\"}}]}]" : "";
            var spalled = spalledLoot(id);
            String extraPool = "";
            if (spalled != null) {
                var fnList = new ArrayList<String>();
                if (spalled.minCount() != spalled.maxCount()) {
                    fnList.add("{\"function\":\"minecraft:set_count\",\"count\":{\"type\":\"minecraft:uniform\",\"min\":"
                            + spalled.minCount() + ",\"max\":" + spalled.maxCount() + "}}");
                } else if (spalled.minCount() > 1) {
                    fnList.add("{\"function\":\"minecraft:set_count\",\"count\":" + spalled.minCount() + "}");
                }
                if (id.endsWith("_slab") && (spalled.doubleCount() != spalled.minCount() || spalled.minCount() != spalled.maxCount())) {
                    fnList.add("{\"function\":\"minecraft:set_count\",\"count\":" + spalled.doubleCount()
                            + ",\"conditions\":[{\"condition\":\"minecraft:block_state_property\",\"block\":\"ashen_frontier:"
                            + id + "\",\"properties\":{\"type\":\"double\"}}]}");
                }
                functions = fnList.isEmpty() ? "" : ",\"functions\":[" + String.join(",", fnList) + "]";
                if (id.endsWith("_slab") && (spalled.steelScrapChance() > 0 || spalled.doubleSteelScrapChance() > 0)) {
                    String isDouble = ",{\"condition\":\"minecraft:block_state_property\",\"block\":\"ashen_frontier:"
                            + id + "\",\"properties\":{\"type\":\"double\"}}";
                    String isNotDouble = ",{\"condition\":\"minecraft:inverted\",\"term\":{\"condition\":\"minecraft:block_state_property\",\"block\":\"ashen_frontier:"
                            + id + "\",\"properties\":{\"type\":\"double\"}}}";
                    if (spalled.steelScrapChance() > 0) {
                        String chance = spalled.steelScrapChance() < 1.0
                                ? ",{\"condition\":\"minecraft:random_chance\",\"chance\":" + spalled.steelScrapChance() + "}" : "";
                        extraPool += ",{\"rolls\":1,\"entries\":[{\"type\":\"minecraft:item\",\"name\":\"ashen_frontier:steel_scrap\"}],\"conditions\":[{\"condition\":\"minecraft:survives_explosion\"}"
                                + condition + isNotDouble + chance + "]}";
                    }
                    if (spalled.doubleSteelScrapChance() > 0) {
                        String chance = spalled.doubleSteelScrapChance() < 1.0
                                ? ",{\"condition\":\"minecraft:random_chance\",\"chance\":" + spalled.doubleSteelScrapChance() + "}" : "";
                        extraPool += ",{\"rolls\":1,\"entries\":[{\"type\":\"minecraft:item\",\"name\":\"ashen_frontier:steel_scrap\"}],\"conditions\":[{\"condition\":\"minecraft:survives_explosion\"}"
                                + condition + isDouble + chance + "]}";
                    }
                } else if (spalled.steelScrapChance() > 0) {
                    String chance = spalled.steelScrapChance() < 1.0
                            ? ",{\"condition\":\"minecraft:random_chance\",\"chance\":" + spalled.steelScrapChance() + "}" : "";
                    extraPool = ",{\"rolls\":1,\"entries\":[{\"type\":\"minecraft:item\",\"name\":\"ashen_frontier:steel_scrap\"}],\"conditions\":[{\"condition\":\"minecraft:survives_explosion\"}"
                            + condition + chance + "]}";
                }
            }
            save(writes, output, "data/ashen_frontier/loot_table/blocks/" + id,
                    "{\"type\":\"minecraft:block\",\"pools\":[{\"rolls\":1,\"entries\":[{\"type\":\"minecraft:item\",\"name\":\"" + recovery
                            + "\"" + functions + "}],\"conditions\":[{\"condition\":\"minecraft:survives_explosion\"}" + condition + "]}" + extraPool + "]}");
        }
        for (var pair : Map.of(
                "stored_salvage", new String[]{"Stored salvage: processing belongs to later technology", "保管・分解用: 加工は後続技術で解放"},
                "survival_supply", new String[]{"Survival supply: clothing / medical use belongs to physiology", "生活物資: 着用・医療効果は生理システムで対応"},
                "food", new String[]{"Ready to eat", "そのまま食べられる保存食"},
                "inert_equipment", new String[]{"Inert relic: recover using simple tools", "非稼働の遺物: 簡易工具で回収"},
                "simple_tool", new String[]{"Simple tool: recovers old equipment", "簡易工具: 旧設備の回収に使用"},
                "sealed_container", new String[]{"Sealed supply: collection / opening requires a later system", "密封物資: 採取・開封は後続システムで対応"},
                "document", new String[]{"Use to record knowledge for your team", "使用するとチームの知識に記録"}).entrySet()) {
            english.addProperty("tooltip.ashen_frontier." + pair.getKey(), pair.getValue()[0]);
            japanese.addProperty("tooltip.ashen_frontier." + pair.getKey(), pair.getValue()[1]);
        }
        english.addProperty("tooltip.ashen_frontier.quality", "Quality: %s");
        japanese.addProperty("tooltip.ashen_frontier.quality", "品質: %s");
        english.addProperty("tooltip.ashen_frontier.content_mass", "Contents: %s kg");
        japanese.addProperty("tooltip.ashen_frontier.content_mass", "内容量: %s kg");
        english.addProperty("tooltip.ashen_frontier.document_id", "Document: %s");
        japanese.addProperty("tooltip.ashen_frontier.document_id", "資料ID: %s");
        english.addProperty("message.ashen_frontier.document_recorded", "Recorded team knowledge: %s");
        japanese.addProperty("message.ashen_frontier.document_recorded", "チームの知識に記録しました: %s");
        for (var entry : NatureCatalog.entries()) {
            String id = entry.id();
            if (entry.sediment()) {
                soft.add("ashen_frontier:" + id);
                shovel.add("ashen_frontier:" + id);
            }
            if (entry.kind().equals("rock") || entry.kind().equals("ore") || entry.kind().equals("coal") || entry.kind().equals("ice")) {
                pickaxe.add("ashen_frontier:" + id);
            } else if (entry.block() && (entry.loose() || id.equals("decomposed_wood") || entry.kind().equals("soil")
                    || entry.kind().equals("natural") && !entry.material().equals("wood"))) {
                soft.add("ashen_frontier:" + id);
            } else if (entry.block() && entry.kind().equals("natural") && entry.material().equals("wood")) {
                axe.add("ashen_frontier:" + id);
            }
            String key = (entry.block() ? "block." : "item.") + "ashen_frontier." + id;
            english.addProperty(key, entry.en());
            japanese.addProperty(key, entry.ja());
            if (entry.fluid()) {
                english.addProperty("fluid_type.ashen_frontier." + id, entry.en());
                japanese.addProperty("fluid_type.ashen_frontier." + id, entry.ja());
                save(writes, output, "assets/ashen_frontier/blockstates/" + id,
                        "{\"variants\":{\"\":{\"model\":\"ashen_frontier:block/" + id + "\"}}}");
                save(writes, output, "assets/ashen_frontier/models/block/" + id,
                        "{\"textures\":{\"particle\":\"" + (entry.kind().equals("oil")
                                ? "ashen_frontier:block/" + id + "_still" : "minecraft:block/water_still") + "\"}}");
            } else {
                if (entry.layer()) {
                    sedimentLayer(writes, output, entry);
                } else if (entry.block()) {
                    if (entry.shape() == null) {
                        if (entry.crop()) {
                            save(writes, output, "assets/ashen_frontier/blockstates/" + id,
                                    "{\"variants\":{\"stage=0\":{\"model\":\"ashen_frontier:block/" + id + "_stage0\"},"
                                            + "\"stage=1\":{\"model\":\"ashen_frontier:block/" + id + "_stage1\"},"
                                            + "\"stage=2\":{\"model\":\"ashen_frontier:block/" + id + "_stage2\"},"
                                            + "\"stage=3\":{\"model\":\"ashen_frontier:block/" + id + "_stage3\"}}}");
                            boolean furrow = !id.equals("coppice_willow");
                            String parent = furrow ? "minecraft:block/crop" : "minecraft:block/cross";
                            String texKey = furrow ? "crop" : "cross";
                            for (int s = 0; s < 4; s++) {
                                save(writes, output, "assets/ashen_frontier/models/block/" + id + "_stage" + s,
                                        "{\"parent\":\"" + parent + "\",\"render_type\":\"minecraft:cutout\",\"textures\":{\"" + texKey
                                                + "\":\"ashen_frontier:block/" + id + "_stage" + s + "\"}}");
                            }
                            save(writes, output, "assets/ashen_frontier/models/block/" + id,
                                    "{\"parent\":\"" + parent + "\",\"render_type\":\"minecraft:cutout\",\"textures\":{\"" + texKey
                                            + "\":\"ashen_frontier:block/" + id + "\"}}");
                        } else {
                            save(writes, output, "assets/ashen_frontier/blockstates/" + id,
                                    "{\"variants\":{\"\":{\"model\":\"ashen_frontier:block/" + id + "\"}}}");
                        }
                        boolean cross = entry.loose();
                        if (entry.crop()) {
                            // 段階別モデルは上記で生成済み
                        } else if (id.equals("loose_pebble")) {
                            var model = new JsonObject();
                            model.addProperty("parent", "minecraft:block/block");
                            var textures = new JsonObject();
                            textures.addProperty("all", "ashen_frontier:block/limestone");
                            textures.addProperty("particle", "ashen_frontier:block/limestone");
                            model.add("textures", textures);
                            var elements = new JsonArray();
                            for (int[] box : RuinGeometry.PEBBLE.boxes) {
                                var element = new JsonObject(); var from = new JsonArray(); var to = new JsonArray();
                                for (int i = 0; i < 3; i++) { from.add(box[i]); to.add(box[i+3]); }
                                element.add("from", from); element.add("to", to);
                                var faces = new JsonObject();
                                for (String face : List.of("up","down","north","south","east","west")) {
                                    var value = new JsonObject(); value.addProperty("texture","#all"); faces.add(face,value);
                                }
                                element.add("faces",faces); elements.add(element);
                            }
                            model.add("elements",elements);
                            save(writes, output, "assets/ashen_frontier/models/block/" + id, model.toString());
                        } else save(writes, output, "assets/ashen_frontier/models/block/" + id,
                                cross ? "{\"parent\":\"minecraft:block/cross\",\"render_type\":\"minecraft:cutout\",\"textures\":{\"cross\":\"ashen_frontier:block/" + id + "\"}}"
                                        : "{\"parent\":\"minecraft:block/cube_all\"," + (entry.kind().equals("ice") ? "\"render_type\":\"minecraft:translucent\"," : "")
                                                + "\"textures\":{\"all\":\"ashen_frontier:block/" + id + "\"}}");
                    }
                    String recovery = entry.recovery().contains(":") ? entry.recovery() : "ashen_frontier:" + entry.recovery();
                    save(writes, output, "data/ashen_frontier/loot_table/blocks/" + id,
                            "{\"type\":\"minecraft:block\",\"pools\":[{\"rolls\":1,\"entries\":[{\"type\":\"minecraft:item\",\"name\":\"" + recovery
                                    + "\"}],\"conditions\":[{\"condition\":\"minecraft:survives_explosion\"}"
                                    + (id.equals("eroded_wood") ? ",{\"condition\":\"minecraft:match_tool\",\"predicate\":{\"items\":\"#ashen_frontier:wood_tools\"}}" : "")
                                    + "]}]}");
                }
                var item = new JsonObject();
                var display = ItemDisplay.of(entry);
                item.addProperty("parent", display.parent());
                var textures = new JsonObject();
                if (display.flat) {
                    textures.addProperty("layer0", "ashen_frontier:" + (entry.block() ? "block/" : "item/") + id);
                } else {
                    item.addProperty("loader", "neoforge:composite");
                    textures.addProperty("particle", "ashen_frontier:block/" + (entry.layer() ? entry.material() : id));
                    var child = new JsonObject(); child.addProperty("parent", "ashen_frontier:block/" + id + (entry.layer() ? "_1" : ""));
                    var children = new JsonObject(); children.add("block", child); item.add("children", children);
                    var order = new JsonArray(); order.add("block"); item.add("item_render_order", order);
                }
                item.add("textures", textures);
                save(writes, output, "assets/ashen_frontier/models/item/" + id, item.toString());
            }
        }
        writes.add(DataProvider.saveStable(output, english, root.resolve("assets/ashen_frontier_core/lang/en_us.json")));
        writes.add(DataProvider.saveStable(output, japanese, root.resolve("assets/ashen_frontier_core/lang/ja_jp.json")));
        for (String tag : List.of("dirt", "sand", "leaves", "crops", "flowers", "saplings",
                "replaceable", "sword_efficient", "underwater_bonemeals", "wool", "wool_carpets", "beds", "banners",
                "candles", "candle_cakes", "buttons", "pressure_plates", "flower_pots", "coral_blocks",
                "corals", "coral_plants", "wall_corals", "impermeable", "snow")) {
            soft.add("#minecraft:" + tag);
        }
        for (String id : List.of("gravel", "snow_block", "powder_snow", "glass_pane", "tinted_glass",
                "sponge", "wet_sponge", "hay_block", "slime_block", "honey_block", "honeycomb_block",
                "cobweb", "torch", "wall_torch", "soul_torch", "soul_wall_torch", "lantern", "soul_lantern",
                "redstone_wire", "redstone_torch", "redstone_wall_torch", "lever", "repeater", "comparator",
                "tripwire", "tripwire_hook", "cake", "dragon_egg", "turtle_egg", "sniffer_egg", "frogspawn",
                "skeleton_skull", "skeleton_wall_skull", "wither_skeleton_skull", "wither_skeleton_wall_skull",
                "zombie_head", "zombie_wall_head", "player_head", "player_wall_head", "creeper_head",
                "creeper_wall_head", "dragon_head", "dragon_wall_head", "piglin_head", "piglin_wall_head",
                "cactus", "kelp", "kelp_plant", "bamboo", "bamboo_sapling", "sea_pickle", "glowstone",
                "sea_lantern", "end_rod", "ochre_froglight", "verdant_froglight", "pearlescent_froglight",
                "decorated_pot", "tnt", "scaffolding", "azalea", "moss_block", "brown_mushroom_block", "red_mushroom_block",
                "mushroom_stem", "nether_wart_block", "warped_wart_block", "dried_kelp_block", "target", "shroomlight")) {
            soft.add("minecraft:" + id);
        }
        for (String color : List.of("white", "orange", "magenta", "light_blue", "yellow", "lime", "pink",
                "gray", "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black")) {
            soft.add("minecraft:" + color + "_stained_glass_pane");
        }
        for (String coral : List.of("tube", "brain", "bubble", "fire", "horn")) {
            for (String suffix : List.of("_coral", "_coral_block", "_coral_fan", "_coral_wall_fan")) {
                soft.add("minecraft:dead_" + coral + suffix);
            }
        }
        for (String id : List.of("ice", "packed_ice", "blue_ice", "frosted_ice", "reinforced_deepslate",
                "redstone_lamp", "beacon", "trial_spawner", "vault", "piston", "sticky_piston", "piston_head")) {
            pickaxe.add("minecraft:" + id);
        }
        saveTag(writes, output, "minecraft", "block", "mineable/pickaxe", pickaxe);
        saveTag(writes, output, "minecraft", "block", "mineable/axe", axe);
        saveTag(writes, output, "minecraft", "block", "mineable/shovel", shovel);
        shapes.forEach((shape, values) -> {
            String tag = shape.equals("stairs") ? shape : shape + "s";
            saveTag(writes, output, "minecraft", "block", tag, values);
            saveTag(writes, output, "minecraft", "item", tag, values);
        });
        saveTag(writes, output, "ashen_frontier", "block", "soft_for_hand", soft);
        saveTag(writes, output, "ashen_frontier", "block", "needs_simple_tool", simple);
        for (var tool : Map.of("rock_tools", List.of("pickaxes"), "wood_tools", List.of("axes"),
                "soil_tools", List.of("shovels", "hoes"), "simple_tools", List.<String>of()).entrySet()) {
            JsonArray values = new JsonArray();
            tool.getValue().forEach(tag -> values.add("#minecraft:" + tag));
            if (tool.getKey().equals("simple_tools")) values.addAll(simpleTools);
            saveTag(writes, output, "ashen_frontier", "item", tool.getKey(), values);
        }
        return CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new));
    }

    private void sedimentLayer(List<CompletableFuture<?>> writes, CachedOutput output, NatureCatalog.Entry entry) {
        String id = entry.id();
        JsonObject variants = new JsonObject();
        JsonArray functions = new JsonArray();
        for (int layers = 1; layers <= 8; layers++) {
            JsonObject model = new JsonObject();
            model.addProperty("model", "ashen_frontier:block/" + id + "_" + layers);
            variants.add("layers=" + layers, model);
            String texture = "ashen_frontier:block/" + entry.material();
            String faces = "\"down\":{\"texture\":\"#all\",\"cullface\":\"down\"},\"up\":{\"texture\":\"#all\"}";
            for (String face : List.of("north", "south", "east", "west")) {
                faces += ",\"" + face + "\":{\"uv\":[0," + (16-layers*2) + ",16,16],\"texture\":\"#all\",\"cullface\":\"" + face + "\"}";
            }
            save(writes, output, "assets/ashen_frontier/models/block/" + id + "_" + layers,
                    "{\"parent\":\"minecraft:block/thin_block\",\"textures\":{\"all\":\"" + texture + "\",\"particle\":\"" + texture
                            + "\"},\"elements\":[{\"from\":[0,0,0],\"to\":[16," + layers*2 + ",16],\"faces\":{" + faces + "}}]}");
            functions.add(JsonParser.parseString("{\"function\":\"minecraft:set_count\",\"count\":" + layers
                    + ",\"conditions\":[{\"condition\":\"minecraft:block_state_property\",\"block\":\"ashen_frontier:" + id
                    + "\",\"properties\":{\"layers\":\"" + layers + "\"}}]}"));
        }
        JsonObject state = new JsonObject();
        state.add("variants", variants);
        save(writes, output, "assets/ashen_frontier/blockstates/" + id, state.toString());
        save(writes, output, "data/ashen_frontier/loot_table/blocks/" + id,
                "{\"type\":\"minecraft:block\",\"pools\":[{\"rolls\":1,\"entries\":[{\"type\":\"minecraft:item\",\"name\":\"ashen_frontier:"
                        + id + "\",\"functions\":" + functions + "}],\"conditions\":[{\"condition\":\"minecraft:survives_explosion\"}]}]}");
    }

    private void saveTag(List<CompletableFuture<?>> writes, CachedOutput output, String namespace,
                         String type, String path, JsonArray values) {
        JsonObject tag = new JsonObject();
        tag.addProperty("replace", false);
        tag.add("values", values);
        writes.add(DataProvider.saveStable(output, tag,
                root.resolve("data/" + namespace + "/tags/" + type + "/" + path + ".json")));
    }

    private void save(List<CompletableFuture<?>> writes, CachedOutput output, String path, String json) {
        writes.add(DataProvider.saveStable(output, JsonParser.parseString(json), root.resolve(path + ".json")));
    }

    public record SpalledLoot(int minCount, int maxCount, double steelScrapChance,
                              int doubleCount, double doubleSteelScrapChance) {
        public SpalledLoot(int minCount, int maxCount, double steelScrapChance) {
            this(minCount, maxCount, steelScrapChance, minCount, steelScrapChance);
        }
    }

    public static SpalledLoot spalledLoot(String id) {
        return switch (id) {
            case "exposed_rebar_mesh" -> new SpalledLoot(3, 3, 0);
            case "corroded_rebar_mesh" -> new SpalledLoot(2, 3, 0);
            case "thinned_rebar_mesh" -> new SpalledLoot(2, 2, 0);
            case "broken_rebar_mesh" -> new SpalledLoot(1, 1, 0);
            case "lightly_spalled_reinforced_concrete_mesh", "lightly_broken_concrete", "lightly_spalled_brickwork" -> new SpalledLoot(3, 3, 0);
            case "spalled_reinforced_concrete_mesh" -> new SpalledLoot(2, 2, 0.5);
            case "severely_spalled_reinforced_concrete_mesh" -> new SpalledLoot(1, 1, 1.0);
            case "broken_concrete", "lightly_broken_hollow_concrete", "spalled_brickwork" -> new SpalledLoot(2, 2, 0);
            case "broken_hollow_concrete" -> new SpalledLoot(1, 2, 0);
            case "severely_broken_concrete", "severely_broken_hollow_concrete", "severely_spalled_brickwork" -> new SpalledLoot(1, 1, 0);
            case "lightly_spalled_reinforced_concrete_stairs", "lightly_broken_concrete_stairs", "lightly_spalled_brickwork_stairs" -> new SpalledLoot(2, 2, 0);
            case "lightly_spalled_reinforced_concrete_slab", "lightly_broken_concrete_slab", "lightly_spalled_brickwork_slab" -> new SpalledLoot(1, 2, 0, 3, 0);
            case "spalled_reinforced_concrete_stairs" -> new SpalledLoot(1, 2, 0.375);
            case "spalled_reinforced_concrete_slab" -> new SpalledLoot(1, 1, 0.25, 2, 0.5);
            case "broken_concrete_stairs", "spalled_brickwork_stairs" -> new SpalledLoot(1, 2, 0);
            case "broken_concrete_slab", "spalled_brickwork_slab" -> new SpalledLoot(1, 1, 0, 2, 0);
            case "severely_spalled_reinforced_concrete_stairs" -> new SpalledLoot(1, 1, 0.75);
            case "severely_spalled_reinforced_concrete_slab" -> new SpalledLoot(1, 1, 0.5, 1, 1.0);
            case "severely_broken_concrete_stairs", "severely_spalled_brickwork_stairs" -> new SpalledLoot(1, 1, 0);
            case "severely_broken_concrete_slab", "severely_spalled_brickwork_slab" -> new SpalledLoot(1, 1, 0, 1, 0);
            default -> null;
        };
    }

    @Override
    public String getName() {
        return "自然物の表示と回収";
    }

}
