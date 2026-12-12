package io.github.rs0325.ashenfrontier.kinetics;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.util.Locale;

/** 回転動力アイテムの定格・ベルト起点座標をツールチップ表示する。 */
@EventBusSubscriber(modid = AshenFrontierKinetics.MOD_ID, value = Dist.CLIENT)
public final class KineticsTooltips {
    private KineticsTooltips() {}

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        if (stack.is(KineticsContent.item("woven_belt"))) {
            BlockPos anchor = stack.get(KineticsProperties.BELT_ANCHOR.get());
            if (anchor != null) {
                event.getToolTip().add(Component.translatable("kinetics.ashen_frontier.tooltip.belt_anchor",
                        anchor.getX(), anchor.getY(), anchor.getZ()).withStyle(ChatFormatting.GRAY));
            }
            return;
        }
        if (DamagedSawmillHandler.isRepairedItemStack(stack)) {
            event.getToolTip().add(Component.translatable("kinetics.ashen_frontier.tooltip.repaired_sawmill")
                    .withStyle(ChatFormatting.GREEN));
            return;
        }
        if (stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof KineticBlock kb) {
            KineticPartType type = kb.partType();
            event.getToolTip().add(Component.translatable("kinetics.ashen_frontier.tooltip.rating",
                    String.format(Locale.ROOT, "%.0f", type.ratedTorqueNm()),
                    String.format(Locale.ROOT, "%.0f", type.ratedOmegaRadS())).withStyle(ChatFormatting.GRAY));
        } else if (stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof WaterwheelBlock) {
            event.getToolTip().add(Component.translatable("kinetics.ashen_frontier.tooltip.waterwheel")
                    .withStyle(ChatFormatting.GRAY));
        } else if (stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof WindmillBlock) {
            event.getToolTip().add(Component.translatable("kinetics.ashen_frontier.tooltip.windmill")
                    .withStyle(ChatFormatting.GRAY));
        } else if (stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof RotaryProcessorBlock rb) {
            var k = rb.kind();
            event.getToolTip().add(Component.translatable("kinetics.ashen_frontier.tooltip.machine",
                    String.format(Locale.ROOT, "%.1f", k.reqTorqueNm()),
                    String.format(Locale.ROOT, "%.1f", k.minOmega()),
                    String.format(Locale.ROOT, "%.1f", k.ratedOmega())).withStyle(ChatFormatting.GRAY));
        } else if (stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof MechanicalBellowsBlock) {
            event.getToolTip().add(Component.translatable("kinetics.ashen_frontier.tooltip.machine",
                    String.format(Locale.ROOT, "%.1f", RotaryMachinePhysics.BELLOWS_REQ_TORQUE_NM),
                    String.format(Locale.ROOT, "%.1f", RotaryMachinePhysics.BELLOWS_MIN_OMEGA),
                    String.format(Locale.ROOT, "%.1f", RotaryMachinePhysics.BELLOWS_RATED_OMEGA)).withStyle(ChatFormatting.GRAY));
        } else if (stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof MechanicalPumpBlock) {
            event.getToolTip().add(Component.translatable("kinetics.ashen_frontier.tooltip.pump",
                    String.format(Locale.ROOT, "%.1f", RotaryMachinePhysics.PUMP_TANK_CAPACITY_KG),
                    String.format(Locale.ROOT, "%.1f", RotaryMachinePhysics.PUMP_MIN_OMEGA),
                    String.format(Locale.ROOT, "%.1f", RotaryMachinePhysics.PUMP_RATED_OMEGA)).withStyle(ChatFormatting.GRAY));
        }
    }
}
