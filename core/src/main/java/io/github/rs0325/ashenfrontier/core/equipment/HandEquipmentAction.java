package io.github.rs0325.ashenfrontier.core.equipment;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 個人端末「装備」タブから手部位（HANDS）スロットの装着・交換・取り外しを要求するサーバー権威パケット。
 * {@code inventorySlot == UNEQUIP_SLOT} で取り外し、通常インベントリ（0..35）またはオフハンド（40）で装着・交換を行う。
 */
public record HandEquipmentAction(int inventorySlot) implements CustomPacketPayload {
    public static final int UNEQUIP_SLOT = -1;

    public static final Type<HandEquipmentAction> TYPE = new Type<>(AshenFrontierCore.id("hand_equipment_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, HandEquipmentAction> STREAM_CODEC =
            StreamCodec.of((buf, action) -> buf.writeVarInt(action.inventorySlot()),
                    buf -> new HandEquipmentAction(buf.readVarInt()));

    public enum ActionResult {
        EQUIPPED,
        SWAPPED,
        UNEQUIPPED,
        REJECTED_FULL,
        REJECTED_INVALID
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(TYPE, STREAM_CODEC, HandEquipmentAction::handle);
    }

    private static void handle(HandEquipmentAction action, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                apply(player, action.inventorySlot());
            }
        });
    }

    /** サーバー側でHANDSスロットの装着・交換・取り外しを検証・適用する。 */
    public static ActionResult apply(ServerPlayer player, int inventorySlot) {
        if (player.isRemoved() || !player.isAlive() || player.isSpectator()
                || player.containerMenu != player.inventoryMenu) {
            return ActionResult.REJECTED_INVALID;
        }
        Inventory inventory = player.getInventory();
        if (inventorySlot == UNEQUIP_SLOT) {
            ItemStack worn = HandEquipment.get(player);
            if (worn.isEmpty()) {
                return ActionResult.REJECTED_INVALID;
            }
            int freeSlot = inventory.getFreeSlot();
            if (freeSlot < 0) {
                player.displayClientMessage(Component.translatable("terminal.ashen_frontier.equipment.hand_full"), false);
                return ActionResult.REJECTED_FULL;
            }
            inventory.setItem(freeSlot, worn);
            inventory.setChanged();
            HandEquipment.clear(player);
            player.inventoryMenu.broadcastChanges();
            playEquipSound(player);
            return ActionResult.UNEQUIPPED;
        }
        if (inventorySlot < 0 || (inventorySlot >= inventory.items.size() && inventorySlot != Inventory.SLOT_OFFHAND)) {
            return ActionResult.REJECTED_INVALID;
        }
        ItemStack candidate = inventory.getItem(inventorySlot);
        if (candidate.isEmpty()
                || EquipmentProfile.get(candidate).filter(p -> p.slot() == EquipmentProfile.Slot.HANDS).isEmpty()) {
            return ActionResult.REJECTED_INVALID;
        }
        ItemStack previous = HandEquipment.get(player);
        int freeSlot = -1;
        if (candidate.getCount() > 1 && !previous.isEmpty()) {
            freeSlot = inventory.getFreeSlot();
            if (freeSlot < 0) {
                player.displayClientMessage(Component.translatable("terminal.ashen_frontier.equipment.hand_full"), false);
                return ActionResult.REJECTED_FULL;
            }
        }
        ItemStack toEquip = candidate.copyWithCount(1);
        if (candidate.getCount() == 1) {
            inventory.setItem(inventorySlot, previous);
        } else {
            candidate.shrink(1);
            if (!previous.isEmpty()) {
                inventory.setItem(freeSlot, previous);
            }
        }
        inventory.setChanged();
        HandEquipment.set(player, toEquip);
        player.inventoryMenu.broadcastChanges();
        playEquipSound(player);
        return previous.isEmpty() ? ActionResult.EQUIPPED : ActionResult.SWAPPED;
    }

    private static void playEquipSound(ServerPlayer player) {
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1.0f, 1.0f);
    }
}
