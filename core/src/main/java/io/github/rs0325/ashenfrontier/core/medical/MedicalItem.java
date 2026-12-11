package io.github.rs0325.ashenfrontier.core.medical;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

/** coreの医療処置イベントを使う32 tick使用アイテム（包帯・医薬品・Shift洗浄対応容器）。 */
public final class MedicalItem extends Item {
    public static final int USE_DURATION_TICKS = 32;
    private final boolean shiftOnly;
    private final UseAnim animation;

    public MedicalItem(Properties properties) {
        this(properties, false, UseAnim.BRUSH);
    }

    private MedicalItem(Properties properties, boolean shiftOnly, UseAnim animation) {
        super(properties);
        this.shiftOnly = shiftOnly;
        this.animation = animation;
    }

    public static MedicalItem shiftWashOnly(Properties properties) {
        return new MedicalItem(properties, true, UseAnim.DRINK);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (shiftOnly && !player.isShiftKeyDown()) return InteractionResultHolder.pass(stack);
        if (player instanceof ServerPlayer server && !MedicalUse.request(server, hand, MedicalUse.Action.START)) {
            return InteractionResultHolder.fail(stack);
        }
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (entity instanceof ServerPlayer player) {
            var hand = player.getUsedItemHand();
            MedicalUse.request(player, hand, MedicalUse.Action.FINISH);
            return player.getItemInHand(hand);
        }
        return stack;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int remaining) {
        if (entity instanceof ServerPlayer player) {
            MedicalUse.request(player, player.getUsedItemHand(), MedicalUse.Action.CANCEL);
        }
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) { return USE_DURATION_TICKS; }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) { return animation; }
}
