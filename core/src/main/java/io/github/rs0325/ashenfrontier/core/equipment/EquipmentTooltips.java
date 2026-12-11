package io.github.rs0325.ashenfrontier.core.equipment;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.MaterialData;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.util.Locale;

/** EquipmentProfile を持つ全装備（core遺物3種＋armory11種）の統一ツールチップ表示。 */
@EventBusSubscriber(modid = AshenFrontierCore.MOD_ID, value = Dist.CLIENT)
public final class EquipmentTooltips {
    private EquipmentTooltips() {}

    @SubscribeEvent
    public static void tooltip(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        var maybeProfile = EquipmentProfile.get(stack);
        if (maybeProfile.isEmpty()) return;
        var profile = maybeProfile.get();
        var lines = event.getToolTip();

        lines.add(Component.translatable("tooltip.ashen_frontier.equipment_slot",
                Component.translatable("equipment_slot.ashen_frontier." + profile.slot().getSerializedName()))
                .withStyle(ChatFormatting.GRAY));

        MaterialData.get(stack.getItem()).ifPresent(material -> lines.add(
                Component.translatable("tooltip.ashen_frontier.equipment_mass",
                        String.format(Locale.ROOT, "%.2f", material.massKg())).withStyle(ChatFormatting.GRAY)));

        var wear = stack.get(ItemProperties.WEAR);
        if (wear != null) {
            var stage = EquipmentWear.stage(wear);
            String valueText = String.format(Locale.ROOT, "%.0f", wear.value());
            String maxText = String.format(Locale.ROOT, "%.0f", wear.maximum());
            switch (stage) {
                case INTACT -> lines.add(Component.translatable("tooltip.ashen_frontier.equipment_wear",
                        valueText, maxText).withStyle(ChatFormatting.GRAY));
                case WORN -> lines.add(Component.translatable("tooltip.ashen_frontier.equipment_wear_worn",
                        valueText, maxText).withStyle(ChatFormatting.YELLOW));
                case BROKEN -> lines.add(Component.translatable("tooltip.ashen_frontier.equipment_wear_broken",
                        valueText, maxText).withStyle(ChatFormatting.RED));
            }
        }

        if (profile.thermalResistanceM2KW() > 0.0) {
            lines.add(Component.translatable("tooltip.ashen_frontier.equipment_thermal",
                    String.format(Locale.ROOT, "%.2f", profile.clo()),
                    String.format(Locale.ROOT, "%.5f", profile.thermalResistanceM2KW()))
                    .withStyle(ChatFormatting.AQUA));
        }
        if (profile.vaporPermeability() < 0.45) {
            lines.add(Component.translatable("tooltip.ashen_frontier.equipment_vapor",
                    String.format(Locale.ROOT, "%.2f", profile.vaporPermeability()))
                    .withStyle(ChatFormatting.GRAY));
        }
        if (profile.rainReduction() > 0.0) {
            lines.add(Component.translatable("tooltip.ashen_frontier.equipment_rain", percent(profile.rainReduction()))
                    .withStyle(ChatFormatting.BLUE));
        }
        if (profile.solarTransmittance() < 1.0) {
            lines.add(Component.translatable("tooltip.ashen_frontier.equipment_solar",
                    percent(1.0 - profile.solarTransmittance())).withStyle(ChatFormatting.GOLD));
        }
        if (profile.dustReduction() > 0.0) {
            lines.add(Component.translatable("tooltip.ashen_frontier.equipment_dust", percent(profile.dustReduction()))
                    .withStyle(ChatFormatting.GREEN));
        }
        if (profile.cutReduction() > 0.0) {
            lines.add(Component.translatable("tooltip.ashen_frontier.equipment_cut", percent(profile.cutReduction()))
                    .withStyle(ChatFormatting.WHITE));
        }
        if (profile.fallReduction() > 0.0) {
            lines.add(Component.translatable("tooltip.ashen_frontier.equipment_fall",
                    percent(profile.fallReduction()),
                    String.format(Locale.ROOT, "%.1f", profile.fallMaxReductionHp()))
                    .withStyle(ChatFormatting.WHITE));
        }
        if (profile.woundBarrier() > 0.0) {
            lines.add(Component.translatable("tooltip.ashen_frontier.equipment_wound_barrier",
                    percent(profile.woundBarrier())).withStyle(ChatFormatting.GREEN));
        }
        if (profile.biteReduction() > 0.0) {
            lines.add(Component.translatable("tooltip.ashen_frontier.equipment_bite",
                    percent(profile.biteReduction())).withStyle(ChatFormatting.GREEN));
        }
        if (profile.handContactReduction() > 0.0) {
            lines.add(Component.translatable("tooltip.ashen_frontier.equipment_hand_contact",
                    percent(profile.handContactReduction())).withStyle(ChatFormatting.GREEN));
        }
        if (profile.gasRadiationWarning()) {
            lines.add(Component.translatable("tooltip.ashen_frontier.equipment_gas_radiation_warning")
                    .withStyle(ChatFormatting.GOLD));
        }
    }

    private static int percent(double fraction) {
        return (int) Math.round(fraction * 100.0);
    }
}
