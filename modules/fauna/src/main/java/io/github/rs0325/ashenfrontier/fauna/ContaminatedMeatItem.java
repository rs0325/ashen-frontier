package io.github.rs0325.ashenfrontier.fauna;

import io.github.rs0325.ashenfrontier.core.food.FoodUse;
import io.github.rs0325.ashenfrontier.core.food.FoodUseCancel;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * 感染動物からドロップする汚染肉。FoodEvidenceを持たず、通常摂取は#125で確実に拒否される。
 */
public final class ContaminatedMeatItem extends Item {
    public ContaminatedMeatItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer server) {
            // #125の摂取拒否経路へ通し、FoodEvidence不在による拒否通知と非消費を保証する。
            FoodUse.request(server, hand, FoodUse.Action.START);
            FoodUseCancel.send(server);
        }
        return InteractionResultHolder.fail(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.ashen_frontier.contaminated_meat.inedible")
                .withStyle(ChatFormatting.RED));
        tooltip.add(Component.translatable("tooltip.ashen_frontier.contaminated_meat.contact")
                .withStyle(ChatFormatting.GRAY));
    }
}
