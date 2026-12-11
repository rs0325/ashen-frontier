package io.github.rs0325.ashenfrontier.fauna;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.medical.InfectionContactEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShearsItem;
import net.minecraft.world.item.TieredItem;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;

import java.util.Set;

/**
 * 汚染肉の拾得・素手接触を#127の単発感染抽選へ接続する。
 * スタック拾得イベント1回につき1回のみ通知する。
 */
public final class ContaminatedMeatEvents {
    private static final Set<String> ASHEN_TOOL_IDS = Set.of(
            "chopper",
            "biface",
            "stone_flake",
            "hafted_axe",
            "stone_adze",
            "digging_stick",
            "stone_hammer",
            "simple_wrench"
    );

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

    /** 素手・非工具（衣類やろ過布等のWEAR付き非工具を含む）と工具保持を区別する。 */
    public static boolean isTool(ItemStack stack) {
        if (stack.isEmpty()) return false;
        var item = stack.getItem();
        if (item instanceof TieredItem || item instanceof DiggerItem || item instanceof ShearsItem) {
            return true;
        }
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
        return AshenFrontierCore.NAMESPACE.equals(key.getNamespace()) && ASHEN_TOOL_IDS.contains(key.getPath());
    }
}
