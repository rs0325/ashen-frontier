package io.github.rs0325.ashenfrontier.core.food;

import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.medical.MedicalItem;
import io.github.rs0325.ashenfrontier.core.medical.MedicalUse;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

/** バニラの満腹度を加えず、coreの摂取受付を使う既存食品・密封水容器。 */
public final class IntakeItem extends Item {
    private final boolean water;
    public IntakeItem(Properties properties, boolean water) { super(properties); this.water = water; }
    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (player.isUsingItem()) return InteractionResultHolder.pass(stack);
        if (water && player.isShiftKeyDown()) {
            if (player instanceof ServerPlayer server) {
                if (!MedicalUse.request(server, hand, MedicalUse.Action.START)) {
                    FoodUseCancel.send(server);
                    return InteractionResultHolder.fail(stack);
                }
                server.startUsingItem(hand);
                return InteractionResultHolder.consume(stack);
            }
            if (!MedicalItem.canClientStartWash(stack)) return InteractionResultHolder.fail(stack);
            player.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }
        if (player instanceof ServerPlayer server) {
            if (!FoodUse.request(server, hand, FoodUse.Action.START)) {
                FoodUseCancel.send(server);
                return InteractionResultHolder.fail(stack);
            }
            server.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }
        if (!canClientStart(player, stack)) return InteractionResultHolder.fail(stack);
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }
    boolean canClientStart(Player player, ItemStack stack) {
        if (water) {
            if (stack.getOrDefault(RelicProperties.CONTENT_MASS, 0.0) <= 0) return false;
        } else if (!player.getFoodData().needsFood()) {
            return false;
        }
        var evidence = stack.get(FoodProperties.EVIDENCE);
        if (evidence == null || evidence.origin().state() != FoodOrigin.State.CONFIRMED) return false;
        return water || !IntakeRules.isRawFoodProfile(evidence.profile());
    }
    @Override public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (entity instanceof ServerPlayer player) {
            var hand = player.getUsedItemHand();
            if (!water || !MedicalUse.post(player, hand, MedicalUse.Action.FINISH).handled()) {
                FoodUse.request(player, hand, FoodUse.Action.FINISH);
            }
            return player.getItemInHand(hand);
        }
        return stack;
    }
    @Override public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int remaining) {
        if (entity instanceof ServerPlayer player) {
            var hand = player.getUsedItemHand();
            if (!water || !MedicalUse.post(player, hand, MedicalUse.Action.CANCEL).handled()) {
                FoodUse.request(player, hand, FoodUse.Action.CANCEL);
            }
        }
    }
    @Override public int getUseDuration(ItemStack stack, LivingEntity entity) { return 32; }
    @Override public void inventoryTick(ItemStack stack, Level level, net.minecraft.world.entity.Entity entity, int slot, boolean selected) {
        if(!water&&entity instanceof ServerPlayer player)
            FoodStorage.observe(player.serverLevel(),player.getUUID(),player.blockPosition(),stack);
    }
    @Override public UseAnim getUseAnimation(ItemStack stack) { return water ? UseAnim.DRINK : UseAnim.EAT; }
    @Override public boolean onEntityItemUpdate(ItemStack stack, net.minecraft.world.entity.item.ItemEntity entity) {
        if(!water&&entity.level() instanceof net.minecraft.server.level.ServerLevel level)
            FoodStorage.observe(level,entity.getUUID(),entity.blockPosition(),stack);
        return false;
    }
}
