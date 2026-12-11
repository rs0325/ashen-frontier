package io.github.rs0325.ashenfrontier.core.equipment;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** サーバーからクライアントへ手部位（HANDS）装備スタックを同期するパケット。 */
public record HandEquipmentSync(ItemStack stack) implements CustomPacketPayload {
    public static final Type<HandEquipmentSync> TYPE = new Type<>(AshenFrontierCore.id("hand_equipment_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, HandEquipmentSync> STREAM_CODEC = StreamCodec.composite(
            ItemStack.OPTIONAL_STREAM_CODEC, HandEquipmentSync::stack, HandEquipmentSync::new);

    public HandEquipmentSync {
        stack = stack.copy();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, STREAM_CODEC, HandEquipmentSync::handle);
    }

    private static void handle(HandEquipmentSync packet, IPayloadContext context) {
        context.enqueueWork(() -> context.player().setData(HandEquipment.ATTACHMENT.get(), packet.stack().copy()));
    }
}
