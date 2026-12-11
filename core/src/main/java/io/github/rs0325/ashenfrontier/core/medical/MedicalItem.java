package io.github.rs0325.ashenfrontier.core.medical;

import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodUseCancel;
import io.github.rs0325.ashenfrontier.core.recipe.WaterMass;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

import java.util.Set;

/** coreの医療処置イベントを使う32 tick使用アイテム（包帯・医薬品・Shift洗浄対応容器）。 */
public final class MedicalItem extends Item {
    public static final int USE_DURATION_TICKS = 32;
    private static final long WASH_WATER_MG = 250_000L;
    private static final Set<String> CLEAN_WATER_QUALITIES = Set.of("clean_water", "pure_water", "ultrapure_water");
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

    /** 飲水と独立したShift洗浄のクライアント側事前判定。EVIDENCEのない煮沸済み清浄水も通す。 */
    public static boolean canClientStartWash(ItemStack stack) {
        if (stack.isEmpty()) return false;
        double mass = stack.getOrDefault(RelicProperties.CONTENT_MASS, 0.0);
        if (!Double.isFinite(mass) || WaterMass.fromKg(mass) < WASH_WATER_MG) return false;
        var qualityId = stack.get(NatureProperties.QUALITY);
        if (qualityId == null || !qualityId.getNamespace().equals("ashen_frontier")
                || !CLEAN_WATER_QUALITIES.contains(qualityId.getPath())) return false;
        if (Boolean.TRUE.equals(stack.get(NatureProperties.CONCENTRATED_RESIDUE))) return false;
        var evidence = stack.get(FoodProperties.EVIDENCE);
        if (evidence != null && (evidence.profile().equals("concentrated_residue")
                || evidence.origin().state() == FoodOrigin.State.INVALIDATED)) return false;
        var cont = stack.get(ItemProperties.CONTAMINATION);
        return cont == null || cont.amounts().values().stream().noneMatch(v -> v > 0);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (player.isUsingItem()) return InteractionResultHolder.pass(stack);
        if (shiftOnly && !player.isShiftKeyDown()) return InteractionResultHolder.pass(stack);
        if (player instanceof ServerPlayer server) {
            if (!MedicalUse.request(server, hand, MedicalUse.Action.START)) {
                FoodUseCancel.send(server);
                return InteractionResultHolder.fail(stack);
            }
            server.startUsingItem(hand);
            return InteractionResultHolder.consume(stack);
        }
        if (shiftOnly && !canClientStartWash(stack)) return InteractionResultHolder.fail(stack);
        player.startUsingItem(hand);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        if (entity instanceof ServerPlayer player) {
            var hand = player.getUsedItemHand();
            MedicalUse.post(player, hand, MedicalUse.Action.FINISH);
            return player.getItemInHand(hand);
        }
        return stack;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int remaining) {
        if (entity instanceof ServerPlayer player) {
            MedicalUse.post(player, player.getUsedItemHand(), MedicalUse.Action.CANCEL);
        }
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) { return USE_DURATION_TICKS; }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) { return animation; }
}
