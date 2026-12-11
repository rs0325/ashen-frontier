package io.github.rs0325.ashenfrontier.logistics;

import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.util.Locale;

/** 木製運搬箱の中身質量・内容サマリおよび修復済み保管容器の状態をツールチップ表示する。 */
@EventBusSubscriber(modid = AshenFrontierLogistics.MOD_ID, value = Dist.CLIENT)
public final class LogisticsTooltips {
    private LogisticsTooltips() {}

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.is(LogisticsContent.item("wooden_crate"))) {
            ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
            double totalMass = 0.0;
            int stacks = 0;
            if (contents != null) {
                for (ItemStack inner : contents.nonEmptyItems()) {
                    totalMass += CrateInventory.unitMassKg(inner) * inner.getCount();
                    stacks++;
                }
            }
            event.getToolTip().add(Component.translatable(
                    "logistics.ashen_frontier.tooltip.crate_mass",
                    String.format(Locale.ROOT, "%.1f", totalMass),
                    String.format(Locale.ROOT, "%.1f", LogisticsMath.WOODEN_CRATE_MAX_MASS_KG),
                    stacks,
                    LogisticsMath.WOODEN_CRATE_SLOTS
            ).withStyle(ChatFormatting.GRAY));
            return;
        }
        if (stack.is(RelicContent.item("damaged_storage_crate"))) {
            var data = stack.get(DataComponents.BLOCK_ENTITY_DATA);
            if (data != null && data.copyTag().getCompound("domain_data").getBoolean(DamagedStorageCrateActions.KEY_REPAIRED)) {
                event.getToolTip().add(Component.translatable("logistics.ashen_frontier.tooltip.repaired_storage_crate")
                        .withStyle(ChatFormatting.GREEN));
            }
        }
    }
}
