package io.github.rs0325.ashenfrontier.core.catalog;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** 遺物の登録・制作・配置用カタログ。列と単位はNatureCatalog.Entryと共通。 */
public final class RelicCatalog {
    private static final List<NatureCatalog.Entry> ENTRIES = load();
    private static final Set<String> LEGACY_WALLS = ENTRIES.stream()
            .filter(entry -> entry.id().endsWith("_wall") && !entry.id().equals(entry.recovery()))
            .map(NatureCatalog.Entry::id).collect(Collectors.toUnmodifiableSet());

    private RelicCatalog() {}

    public static List<NatureCatalog.Entry> entries() { return ENTRIES; }

    /** 旧保存用に登録を維持し、新しい一覧・制作から除く壁IDかを返す。名前空間なしのIDを渡す。 */
    public static boolean isLegacyWall(String id) { return LEGACY_WALLS.contains(id); }

    /** 新しい一覧・制作から除く旧ID。登録・回収・保存用のentries/requireからは除かない。 */
    public static boolean isLegacy(String id) {
        return isLegacyWall(id) || switch (id) {
            case "exposed_rebar", "corroded_exposed_rebar", "spalled_reinforced_concrete",
                    "severely_spalled_reinforced_concrete", "clear_glass_window", "clouded_glass_window",
                    "cracked_glass_window", "broken_glass_window", "dead_tree", "fallen_log" -> true;
            default -> false;
        };
    }

    /** 同じ劣化段階の鉄骨・鋼板・波板および階段・ハーフに共通の材質画像IDを返す。登録IDは変更しない。 */
    public static String textureId(String id) {
        String base = id.replaceFirst("_(stairs|slab)$", "");
        if (!base.equals(id)) {
            if (ENTRIES.stream().anyMatch(entry -> entry.id().equals(base + "_mesh"))) return base + "_mesh";
            if (ENTRIES.stream().anyMatch(entry -> entry.id().equals(base))) return base;
        }
        return switch (id) {
            case "coated_steel_sheet", "coated_corrugated_steel_sheet",
                    "intact_medium_steel_beam", "intact_small_steel_beam" -> "intact_steel_beam";
            case "rusted_steel_sheet", "rusted_corrugated_steel_sheet",
                    "weathered_medium_steel_beam", "weathered_small_steel_beam" -> "weathered_steel_beam";
            case "perforated_steel_sheet", "perforated_corrugated_steel_sheet",
                    "pitted_medium_steel_beam", "pitted_small_steel_beam" -> "pitted_steel_beam";
            case "remnant_steel_sheet", "remnant_corrugated_steel_sheet",
                    "section_loss_medium_steel_beam", "section_loss_small_steel_beam" -> "section_loss_steel_beam";
            case "clear_glass", "clouded_glass", "cracked_glass", "broken_glass" -> id + "_pane";
            default -> id;
        };
    }

    /** 未登録IDは制作エラーとして停止する。 */
    public static NatureCatalog.Entry require(String id) {
        return ENTRIES.stream().filter(entry -> entry.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未登録の遺物: " + id));
    }

    private static List<NatureCatalog.Entry> load() {
        try (var reader = new InputStreamReader(RelicCatalog.class.getResourceAsStream("/catalog/relics.json"),
                StandardCharsets.UTF_8)) {
            return List.copyOf(new Gson().fromJson(reader, Document.class).entries());
        } catch (IOException exception) {
            throw new IllegalStateException("遺物カタログを読めません", exception);
        }
    }

    private record Document(List<NatureCatalog.Entry> entries) {}
}
