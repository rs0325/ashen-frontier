package io.github.rs0325.ashenfrontier.core.guide;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link GuideTooltipPlan} の計画から Minecraft の {@link Component} 行リストを構築するフォーマッタ。
 */
public final class GuideFormatter {
    private GuideFormatter() {}

    /**
     * ツールチップへ手引きの案内行を追加する。
     * 通常時は1行の Shift 誘導のみを追加し、Shift 押下中は重複する既存の1行手順を取り除いて詳細を展開する。
     */
    public static void appendTooltip(GuideEntry entry, boolean shiftDown, List<Component> tooltip) {
        if (entry == null || tooltip == null) return;
        if (shiftDown) {
            tooltip.removeIf(GuideFormatter::isDedupTarget);
        }
        for (GuideTooltipPlan.FormattedLine line : GuideTooltipPlan.planTooltip(entry, shiftDown)) {
            tooltip.add(toComponent(line, true));
        }
    }

    /** JEI の {@code addIngredientInfo} / EMI の {@code EmiInfoRecipe} へ渡す文面行リストを生成する。 */
    public static List<Component> buildRecipeViewerInfo(GuideEntry entry) {
        List<Component> result = new ArrayList<>();
        for (GuideTooltipPlan.FormattedLine line : GuideTooltipPlan.planRecipeViewerInfo(entry)) {
            result.add(toComponent(line, false));
        }
        return result;
    }

    private static Component toComponent(GuideTooltipPlan.FormattedLine line, boolean styled) {
        Object[] args = line.argKeys().stream().map(Component::translatable).toArray();
        var comp = args.length == 0
                ? Component.translatable(line.key())
                : Component.translatable(line.key(), args);
        if (!styled) return comp;
        return switch (line.kind()) {
            case HOLD_SHIFT, HEADER -> comp.withStyle(ChatFormatting.AQUA);
            case PLACEMENT -> comp.withStyle(ChatFormatting.GREEN);
            case STEP_ACTION -> comp.withStyle(ChatFormatting.WHITE);
            case STEP, STEP_RESULT, SUMMARY -> comp.withStyle(ChatFormatting.GRAY);
            case TROUBLE -> comp.withStyle(ChatFormatting.YELLOW);
        };
    }

    private static boolean isDedupTarget(Component component) {
        return component.getContents() instanceof TranslatableContents tc
                && GuideTooltipPlan.shouldDropOnShift(tc.getKey());
    }
}
