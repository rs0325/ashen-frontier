package io.github.rs0325.ashenfrontier.core.guide;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * 手引き登録アイテムのツールチップ末尾へ Shift 展開案内を追加するクライアント専用リスナー。
 * {@link EventPriority#LOW} で実行し、各モジュールの既存ツールチップより後ろで重複整理と展開を行う。
 */
@EventBusSubscriber(modid = AshenFrontierCore.MOD_ID, value = Dist.CLIENT)
public final class GuideTooltips {
    private GuideTooltips() {}

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onItemTooltip(ItemTooltipEvent event) {
        GuideEntry entry = GuideRegistry.findByItem(event.getItemStack().getItem());
        if (entry == null) return;
        GuideFormatter.appendTooltip(entry, Screen.hasShiftDown(), event.getToolTip());
    }
}
