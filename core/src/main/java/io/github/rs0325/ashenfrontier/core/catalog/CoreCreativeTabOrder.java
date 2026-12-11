package io.github.rs0325.ashenfrontier.core.catalog;

import java.util.Comparator;
import java.util.List;

/** Minecraftクラスに依存しない、6タブのカタログ並び順定義。 */
public final class CoreCreativeTabOrder {
    private CoreCreativeTabOrder() {}

    public static List<String> buildingBlockIds() {
        return RelicCatalog.entries().stream()
                .filter(entry -> entry.kind().equals("structure") && !RelicCatalog.isLegacy(entry.id()))
                .map(NatureCatalog.Entry::id)
                .sorted(Comparator.comparing(CoreCreativeTabOrder::buildingSortKey))
                .toList();
    }

    public static List<String> naturalBlockIds() {
        return NatureCatalog.entries().stream()
                .filter(entry -> entry.blockItem() && !RelicCatalog.isLegacy(entry.id()))
                .sorted(Comparator.comparingInt(CoreCreativeTabOrder::naturalGroupRank))
                .map(NatureCatalog.Entry::id)
                .toList();
    }

    public static List<String> functionalEquipmentIds() {
        return RelicCatalog.entries().stream()
                .filter(entry -> entry.kind().equals("equipment") && !RelicCatalog.isLegacy(entry.id()))
                .sorted(Comparator.comparing(NatureCatalog.Entry::domain))
                .map(NatureCatalog.Entry::id)
                .toList();
    }

    public static List<String> naturalMaterialIds() {
        return NatureCatalog.entries().stream()
                .filter(entry -> entry.kind().equals("item") && !RelicCatalog.isLegacy(entry.id()))
                .sorted(Comparator.comparingInt(entry -> {
                    if (!entry.id().startsWith("raw_")) return 0;
                    return entry.domain().equals("steam") ? 1 : 2;
                }))
                .map(NatureCatalog.Entry::id)
                .toList();
    }

    public static List<String> relicMaterialIds() {
        return RelicCatalog.entries().stream()
                .filter(entry -> entry.kind().equals("item") && !RelicCatalog.isLegacy(entry.id()))
                .filter(entry -> entry.behavior().equals("stored_salvage") || entry.id().equals("salvaged_cloth"))
                .map(NatureCatalog.Entry::id)
                .toList();
    }

    static BuildingKey buildingSortKey(String id) {
        return new BuildingKey(buildingFamily(id), buildingStage(id), buildingShape(id), id);
    }

    private static int buildingFamily(String id) {
        if (id.contains("reinforced_concrete")) return 0;
        if (id.contains("concrete")) return 1;
        if (id.endsWith("_rebar_mesh")) return 2;
        if (id.contains("brickwork") || id.equals("brick_rubble")) return 3;
        if (id.contains("steel")) return 4;
        if (id.contains("asphalt")) return 5;
        if (id.contains("timber")) return 6;
        if (id.endsWith("_glass_pane") || id.endsWith("_glass")) return 7;
        if (id.startsWith("firebrick_")) return 8;
        if (id.startsWith("insulation_")) return 9;
        if (id.startsWith("chemical_tile_")) return 10;
        if (id.startsWith("shielding_")) return 11;
        if (id.startsWith("composite_")) return 12;
        throw new IllegalArgumentException("未分類の建築ブロック: " + id);
    }

    private static int buildingStage(String id) {
        if (id.endsWith("_rubble") || id.equals("asphalt_fragment")) return 6;
        if (id.startsWith("severely_") || id.equals("broken_rebar_mesh") || id.startsWith("section_loss_")
                || id.startsWith("remnant_") || id.startsWith("raveled_asphalt") || id.startsWith("broken_glass")) {
            return 5;
        }
        if (id.startsWith("spalled_") || id.startsWith("broken_concrete") || id.startsWith("broken_hollow_concrete")
                || id.equals("thinned_rebar_mesh") || id.startsWith("corroded_steel_") || id.startsWith("rotten_timber")) {
            return 4;
        }
        if (id.startsWith("lightly_") || id.startsWith("pitted_") || id.startsWith("perforated_")) return 3;
        if (id.startsWith("cracked_") || id.startsWith("split_timber")) return 2;
        if (id.startsWith("weathered_") || id.startsWith("rusted_") || id.equals("corroded_rebar_mesh")
                || id.startsWith("clouded_glass")) {
            return 1;
        }
        return 0;
    }

    private static int buildingShape(String id) {
        if (id.endsWith("_stairs") || id.endsWith("_glass_pane") || id.endsWith("_medium_steel_beam")) return 1;
        if (id.endsWith("_slab") || id.endsWith("_small_steel_beam")) return 2;
        if (id.endsWith("_fence") || id.contains("hollow_concrete") || id.endsWith("_board")
                || (id.endsWith("_steel_sheet") && !id.endsWith("_corrugated_steel_sheet"))) return 3;
        if (id.endsWith("_door") || id.endsWith("_corrugated_steel_sheet")) return 4;
        if (id.endsWith("_window")) return 5;
        if (id.endsWith("_pipe_casing")) return 6;
        if (id.endsWith("_cable_casing")) return 7;
        return 0;
    }

    private static int naturalGroupRank(NatureCatalog.Entry entry) {
        return switch (entry.kind()) {
            case "rock" -> 0;
            case "soil" -> 1;
            case "sediment", "falling_sediment", "sediment_layer", "mud" -> 2;
            case "coal" -> 3;
            case "ore" -> 4;
            case "ice" -> 5;
            case "natural" -> 6;
            default -> throw new IllegalArgumentException("未分類の自然ブロック: " + entry.id());
        };
    }

    record BuildingKey(int family, int stage, int shape, String id) implements Comparable<BuildingKey> {
        @Override
        public int compareTo(BuildingKey other) {
            return Comparator.comparingInt(BuildingKey::family)
                    .thenComparingInt(BuildingKey::stage)
                    .thenComparingInt(BuildingKey::shape)
                    .thenComparing(BuildingKey::id)
                    .compare(this, other);
        }
    }
}
