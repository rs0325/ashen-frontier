package io.github.rs0325.ashenfrontier.fauna;

import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.medical.InfectionContactEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TieredItem;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;

/**
 * 汚染肉の拾得・素手接触を#127の単発感染抽選へ接続する。
 * スタック拾得イベント1回につき1回のみ通知する。
 */
public final class ContaminatedMeatEvents {
    private ContaminatedMeatEvents() {}

    public static void onPickup(ItemEntityPickupEvent.Post event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        if (player.isCreative() || player.isSpectator()) return;
        ItemStack original = event.getOriginalStack();
        ItemStack current = event.getCurrentStack();
        int pickedCount = original.getCount() - current.getCount();
        if (pickedCount <= 0 || !original.is(FaunaContent.CONTAMINATED_MEAT.get())) return;
        boolean usingTool = isTool(player.getMainHandItem());
        InfectionContactEvent.contaminatedMeatContact(player, usingTool, 0.0);
    }

    /** 素手・非工具と工具保持を区別する。 */
    public static boolean isTool(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return stack.has(ItemProperties.WEAR.get()) || stack.getItem() instanceof TieredItem;
    }
}
