package io.github.rs0325.ashenfrontier.logistics;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.logistics.LogisticsEndpoint;
import io.github.rs0325.ashenfrontier.core.logistics.PortableItemContents;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.kinetics.KineticsContent;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNode;
import io.github.rs0325.ashenfrontier.primitive.KnappingSurfaceEntity;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 初期搬送モジュールの研究条件・アダプタ・携帯放射線透過フック・チャンク境界通知の登録。 */
public final class LogisticsActions {
    private static final Set<String> CRAFTING_CONDITIONS = Set.of("wooden_chute", "woven_belt");
    private static boolean registered;

    private LogisticsActions() {}

    public static void register() {
        if (registered) return;
        registered = true;

        VanillaStorageAdapters.register();
        DamagedStorageCrateActions.register();
        LogisticsEndpoint.Registry.registerChangeListener(LogisticsWakeup::wakeAdjacent);

        // コンベアをKineticNodeアダプタとして登録（軸接続ブロックのみを動力網ノード化）
        KineticNode.Registry.registerAdapter(BeltConveyorBlockEntity.class, BeltConveyorBlockEntity::kineticAdapter);

        // 木製運搬箱の中身を携帯放射線源監視へ透過公開（木箱による遮蔽抜け穴を防ぐ）
        PortableItemContents.register(
                stack -> stack.is(LogisticsContent.item("wooden_crate")),
                stack -> {
                    ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
                    if (contents == null) return List.of();
                    List<ItemStack> result = new ArrayList<>();
                    contents.nonEmptyItems().forEach(result::add);
                    return result;
                }
        );

        // 研究 t1/automated_logistics の条件（wooden_chute ＋ woven_belt 製造実績）
        ResearchManager.registerConditionType(AshenFrontierCore.id("logistics_crafting"),
                (player, id) -> CRAFTING_CONDITIONS.contains(id));

        NeoForge.EVENT_BUS.addListener((PlayerEvent.ItemCraftedEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                reportCrafted(player, event.getCrafting());
            }
        });
        KnappingSurfaceEntity.addFinishListener(LogisticsActions::reportCrafted);

        // チャンク境界跨ぎのベルト整合・スリープ設備の再起床
        NeoForge.EVENT_BUS.addListener((ChunkEvent.Unload event) -> {
            if (event.getLevel() instanceof ServerLevel serverLevel) {
                BeltConveyorBlockEntity.onChunkUnload(serverLevel, event.getChunk().getPos());
            }
        });
        NeoForge.EVENT_BUS.addListener((ChunkEvent.Load event) -> {
            if (event.getLevel() instanceof ServerLevel serverLevel) {
                BeltConveyorBlockEntity.onChunkLoad(serverLevel, event.getChunk().getPos());
                LogisticsWakeup.wakeBorderChutesAndSorters(serverLevel, event.getChunk().getPos());
            }
        });
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel() instanceof ServerLevel serverLevel) {
                BeltConveyorBlockEntity.onLevelUnload(serverLevel);
                LogisticsWakeup.onLevelUnload(serverLevel);
            }
        });
    }

    /** 木槌のWEAR残量を確認して1摩耗させる（摩耗上限時は拒否してfalse）。 */
    static boolean consumeMallet(ServerPlayer player, ItemStack mallet) {
        var wear = mallet.get(ItemProperties.WEAR);
        if (wear != null && wear.value() + 1.0 > wear.maximum()) {
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.mallet_worn"), true);
            return false;
        }
        if (!player.isCreative() && wear != null) {
            mallet.set(ItemProperties.WEAR, ItemProperties.Wear.of(wear.value() + 1.0, wear.maximum()));
        }
        return true;
    }

    private static void reportCrafted(ServerPlayer player, ItemStack stack) {
        if (stack.is(LogisticsContent.item("wooden_chute"))) {
            ResearchManager.report(player, AshenFrontierCore.id("logistics_crafting"), "wooden_chute");
        } else if (stack.is(KineticsContent.item("woven_belt"))) {
            ResearchManager.report(player, AshenFrontierCore.id("logistics_crafting"), "woven_belt");
        }
    }
}
