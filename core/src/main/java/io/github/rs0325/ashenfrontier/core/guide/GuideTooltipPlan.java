package io.github.rs0325.ashenfrontier.core.guide;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 手引きエントリからのツールチップ行・JEI/EMI情報ページ行の純粋Java生成計画。
 * Minecraftランタイムなしで重複排除・行生成を単体テストできるよう分離している。
 */
public final class GuideTooltipPlan {
    /**
     * 非Shift時の簡潔な1行手順ヒントとして既存モジュールが出している翻訳キー群。
     * Shift押下時に構造化された手引き手順へ展開する際、重複表示を避けるために取り除く。
     * 状態識別を兼ねる行（heated_substrate / soaked_soybean 等）は対象外として保持する。
     */
    public static final Set<String> SHIFT_DEDUP_TOOLTIP_KEYS = Set.of(
            "tooltip.ashen_frontier.pottery_steps",
            "tooltip.ashen_frontier.filter_assembly_dry",
            "primitive.ashen_frontier.fire_requirements",
            "agriculture.ashen_frontier.tooltip.seed_edible",
            "agriculture.ashen_frontier.tooltip.seed_nonfood",
            "agriculture.ashen_frontier.tooltip.fungus_spawn",
            "agriculture.ashen_frontier.tooltip.compost_bin",
            "agriculture.ashen_frontier.tooltip.mushroom_bed",
            "agriculture.ashen_frontier.tooltip.crop_residue",
            "agriculture.ashen_frontier.tooltip.compost",
            "agriculture.ashen_frontier.tooltip.wet_fuelwood"
    );

    public enum LineKind {
        HOLD_SHIFT, HEADER, SUMMARY, PLACEMENT, STEP, STEP_ACTION, STEP_RESULT, TROUBLE
    }

    public record FormattedLine(LineKind kind, String key, List<String> argKeys) {}

    private GuideTooltipPlan() {}

    /** Shift押下時の詳細展開と重複するため取り除くべき既存翻訳キーかを判定する。 */
    public static boolean shouldDropOnShift(String translationKey) {
        return translationKey != null && SHIFT_DEDUP_TOOLTIP_KEYS.contains(translationKey);
    }

    /** ツールチップ追加行を計算する（1行が長くなりすぎないよう各ステップを操作行と結果行の2行に分割）。 */
    public static List<FormattedLine> planTooltip(GuideEntry entry, boolean shiftDown) {
        if (entry == null) return List.of();
        if (!shiftDown) {
            return List.of(new FormattedLine(LineKind.HOLD_SHIFT, "tooltip.ashen_frontier.guide.hold_shift", List.of()));
        }
        List<FormattedLine> lines = new ArrayList<>();
        lines.add(new FormattedLine(LineKind.HEADER, "tooltip.ashen_frontier.guide.header", List.of(entry.titleKey())));
        if (entry.placementKey() != null) {
            lines.add(new FormattedLine(LineKind.PLACEMENT, "tooltip.ashen_frontier.guide.placement",
                    List.of(entry.placementKey())));
        }
        for (GuideEntry.Step step : entry.steps()) {
            lines.add(new FormattedLine(LineKind.STEP_ACTION, "tooltip.ashen_frontier.guide.step_action",
                    List.of(step.holdKey(), step.targetKey(), step.actionKey())));
            lines.add(new FormattedLine(LineKind.STEP_RESULT, "tooltip.ashen_frontier.guide.step_result",
                    List.of(step.resultKey())));
        }
        for (String troubleKey : entry.troubleshootingKeys()) {
            lines.add(new FormattedLine(LineKind.TROUBLE, "tooltip.ashen_frontier.guide.trouble",
                    List.of(troubleKey)));
        }
        return List.copyOf(lines);
    }

    /** JEI/EMI情報ページの行を計算する。 */
    public static List<FormattedLine> planRecipeViewerInfo(GuideEntry entry) {
        if (entry == null) return List.of();
        List<FormattedLine> lines = new ArrayList<>();
        lines.add(new FormattedLine(LineKind.HEADER, entry.titleKey(), List.of()));
        if (entry.summaryKey() != null) {
            lines.add(new FormattedLine(LineKind.SUMMARY, entry.summaryKey(), List.of()));
        }
        if (entry.placementKey() != null) {
            lines.add(new FormattedLine(LineKind.PLACEMENT, "tooltip.ashen_frontier.guide.placement",
                    List.of(entry.placementKey())));
        }
        for (GuideEntry.Step step : entry.steps()) {
            lines.add(new FormattedLine(LineKind.STEP, "tooltip.ashen_frontier.guide.step",
                    List.of(step.holdKey(), step.targetKey(), step.actionKey(), step.resultKey())));
        }
        for (String troubleKey : entry.troubleshootingKeys()) {
            lines.add(new FormattedLine(LineKind.TROUBLE, "tooltip.ashen_frontier.guide.trouble",
                    List.of(troubleKey)));
        }
        return List.copyOf(lines);
    }
}
