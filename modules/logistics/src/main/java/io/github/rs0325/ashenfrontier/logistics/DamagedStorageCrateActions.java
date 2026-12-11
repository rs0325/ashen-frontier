package io.github.rs0325.ashenfrontier.logistics;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicEquipmentEntity;
import io.github.rs0325.ashenfrontier.core.logistics.LogisticsEndpoint;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.kinetics.KineticsContent;
import io.github.rs0325.ashenfrontier.primitive.PrimitiveContent;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * 既存遺物 core:damaged_storage_crate の同ID修復および18枠・64.0 kg据置バッファ箱機能。
 * 修復条件: 研究 t1/automated_logistics ＋ timber_board×2 ＋ (乾いたcordage×2 または fastener×1)。
 * 破壊時: 修復済み状態は維持回収するが、中身はすべてワールドへドロップし持ち運び不可とする。
 */
public final class DamagedStorageCrateActions {
    static final String KEY_REPAIRED = "repaired";
    static final String KEY_BOARDS = "repair_boards";
    static final String KEY_CORDAGE = "repair_cordage";
    static final String KEY_FASTENER = "repair_fastener";
    static final String KEY_CRATE_INV = "crate_inventory";

    private static boolean registered;

    private DamagedStorageCrateActions() {}

    public static void register() {
        if (registered) return;
        registered = true;
        NeoForge.EVENT_BUS.addListener(DamagedStorageCrateActions::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(DamagedStorageCrateActions::onBreakBlock);
        LogisticsEndpoint.Registry.registerAdapter(RelicEquipmentEntity.class, DamagedStorageCrateActions::endpointFor);
    }

    public static boolean isDamagedStorageCrate(RelicEquipmentEntity entity) {
        return entity.getBlockState().is(RelicContent.block("damaged_storage_crate"));
    }

    public static boolean isRepaired(RelicEquipmentEntity entity) {
        return isDamagedStorageCrate(entity) && entity.domainData().getBoolean(KEY_REPAIRED);
    }

    private static LogisticsEndpoint endpointFor(RelicEquipmentEntity entity) {
        if (!isRepaired(entity)) return null;
        return new LogisticsEndpoint() {
            @Override
            public ItemStack insert(ServerLevel level, Direction side, ItemStack stack, boolean simulate) {
                CrateInventory inv = loadInventory(entity, level.registryAccess());
                ItemStack leftover = inv.insert(stack, simulate);
                if (!simulate && leftover.getCount() != stack.getCount()) {
                    saveInventory(entity, inv, level.registryAccess());
                    LogisticsWakeup.wakeAdjacent(level, entity.getBlockPos());
                }
                return leftover;
            }

            @Override
            public ItemStack extract(ServerLevel level, Direction side, int maxCount, boolean simulate) {
                CrateInventory inv = loadInventory(entity, level.registryAccess());
                ItemStack taken = inv.extract(maxCount, simulate);
                if (!simulate && !taken.isEmpty()) {
                    saveInventory(entity, inv, level.registryAccess());
                    LogisticsWakeup.wakeAdjacent(level, entity.getBlockPos());
                }
                return taken;
            }
        };
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        var state = event.getLevel().getBlockState(event.getPos());
        if (!state.is(RelicContent.block("damaged_storage_crate"))) return;
        if (event.getEntity() instanceof ServerPlayer player
                && event.getLevel().getBlockEntity(event.getPos()) instanceof RelicEquipmentEntity entity) {
            interact(entity, player, event.getHand());
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    /** GameTestからも直接呼べる修復・開封操作。 */
    public static void interact(RelicEquipmentEntity entity, ServerPlayer player, InteractionHand hand) {
        CompoundTag data = entity.domainData();
        if (data.getBoolean(KEY_REPAIRED)) {
            openRepairedMenu(entity, player);
            return;
        }
        if (!ResearchManager.isUnlocked(player, AshenFrontierCore.id("t1/automated_logistics"))) {
            player.sendSystemMessage(Component.translatable("logistics.ashen_frontier.research_required"));
            return;
        }

        ItemStack held = player.getItemInHand(hand);
        int boards = data.getInt(KEY_BOARDS);
        int cordage = data.getInt(KEY_CORDAGE);
        boolean fastener = data.getBoolean(KEY_FASTENER);
        boolean changed = false;

        if (held.is(KineticsContent.item("timber_board")) && boards < 2) {
            data.putInt(KEY_BOARDS, boards + 1);
            if (!player.isCreative()) held.shrink(1);
            changed = true;
        } else if (held.is(RelicContent.item("fastener")) && !fastener && cordage == 0) {
            data.putBoolean(KEY_FASTENER, true);
            if (!player.isCreative()) held.shrink(1);
            changed = true;
        } else if (held.is(PrimitiveContent.item("cordage")) && !fastener && cordage < 2) {
            boolean dry = held.getOrDefault(NatureProperties.MOISTURE.get(), 0.0) == 0.0;
            if (!dry) {
                player.sendSystemMessage(Component.translatable("logistics.ashen_frontier.storage_crate_repair_requirements"));
                return;
            }
            data.putInt(KEY_CORDAGE, cordage + 1);
            if (!player.isCreative()) held.shrink(1);
            changed = true;
        }

        int nowBoards = data.getInt(KEY_BOARDS);
        int nowCordage = data.getInt(KEY_CORDAGE);
        boolean nowFastener = data.getBoolean(KEY_FASTENER);
        if (nowBoards >= 2 && (nowCordage >= 2 || nowFastener)) {
            data.putBoolean(KEY_REPAIRED, true);
            player.sendSystemMessage(Component.translatable("logistics.ashen_frontier.storage_crate_repaired"));
        } else if (changed) {
            int bindingProgress = nowFastener ? 2 : nowCordage;
            player.sendSystemMessage(Component.translatable("logistics.ashen_frontier.storage_crate_repair_progress",
                    nowBoards, bindingProgress));
        } else {
            player.sendSystemMessage(Component.translatable("logistics.ashen_frontier.storage_crate_repair_requirements"));
        }
        entity.setChanged();
    }

    private static void openRepairedMenu(RelicEquipmentEntity entity, ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        CrateInventory initial = loadInventory(entity, level.registryAccess());
        CrateInventory[] ref = new CrateInventory[1];
        CrateInventory live = new CrateInventory(
                LogisticsMath.REPAIRED_CRATE_SLOTS,
                LogisticsMath.REPAIRED_CRATE_MAX_MASS_KG,
                () -> {
                    if (ref[0] != null) {
                        saveInventory(entity, ref[0], level.registryAccess());
                        LogisticsWakeup.wakeAdjacent(level, entity.getBlockPos());
                    }
                },
                () -> !entity.isRemoved() && level.getBlockEntity(entity.getBlockPos()) == entity
                        && entity.domainData().getBoolean(KEY_REPAIRED)
        );
        for (int i = 0; i < initial.getContainerSize(); i++) {
            live.rawItems().set(i, initial.rawItems().get(i).copy());
        }
        ref[0] = live;

        player.openMenu(new MenuProvider() {
            @Override
            public Component getDisplayName() {
                return Component.translatable("logistics.ashen_frontier.repaired_storage_crate");
            }

            @Override
            public AbstractContainerMenu createMenu(int id, Inventory playerInv, Player owner) {
                return new CrateInventory.CrateMenu(id, playerInv, live);
            }
        });
    }

    private static void onBreakBlock(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!event.getState().is(RelicContent.block("damaged_storage_crate"))) return;
        if (!(level.getBlockEntity(event.getPos()) instanceof RelicEquipmentEntity entity)) return;

        CompoundTag data = entity.domainData();
        double x = event.getPos().getX() + 0.5;
        double y = event.getPos().getY() + 0.5;
        double z = event.getPos().getZ() + 0.5;

        if (data.getBoolean(KEY_REPAIRED)) {
            // 据置大容量箱: 破壊時は中身をすべてワールドへ落とし、回収アイテムへは持ち運ばせない
            CrateInventory inv = loadInventory(entity, level.registryAccess());
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack s = inv.getItem(i);
                if (!s.isEmpty()) {
                    Containers.dropItemStack(level, x, y, z, s);
                }
            }
            data.remove(KEY_CRATE_INV);
            entity.setChanged();
            return;
        }

        if (event.getPlayer().isCreative()) return;
        int boards = data.getInt(KEY_BOARDS);
        if (boards > 0) {
            Containers.dropItemStack(level, x, y, z, new ItemStack(KineticsContent.item("timber_board"), boards));
        }
        int cordage = data.getInt(KEY_CORDAGE);
        if (cordage > 0) {
            Containers.dropItemStack(level, x, y, z, new ItemStack(PrimitiveContent.item("cordage"), cordage));
        }
        if (data.getBoolean(KEY_FASTENER)) {
            Containers.dropItemStack(level, x, y, z, new ItemStack(RelicContent.item("fastener"), 1));
        }
    }

    public static CrateInventory loadInventory(RelicEquipmentEntity entity, HolderLookup.Provider registries) {
        CrateInventory inv = new CrateInventory(
                LogisticsMath.REPAIRED_CRATE_SLOTS,
                LogisticsMath.REPAIRED_CRATE_MAX_MASS_KG,
                () -> {},
                () -> !entity.isRemoved()
        );
        CompoundTag data = entity.domainData();
        if (data.contains(KEY_CRATE_INV)) {
            ContainerHelper.loadAllItems(data.getCompound(KEY_CRATE_INV), inv.rawItems(), registries);
        }
        return inv;
    }

    public static void saveInventory(RelicEquipmentEntity entity, CrateInventory inv, HolderLookup.Provider registries) {
        CompoundTag invTag = new CompoundTag();
        ContainerHelper.saveAllItems(invTag, inv.rawItems(), registries);
        entity.domainData().put(KEY_CRATE_INV, invTag);
        entity.setChanged();
    }
}
