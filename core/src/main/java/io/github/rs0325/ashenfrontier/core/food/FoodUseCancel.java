package io.github.rs0325.ashenfrontier.core.food;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.medical.MedicalItem;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** サーバーがIntakeItemの摂取開始を拒否したとき、クライアントの使用状態を確実に解除する通知。 */
public record FoodUseCancel() implements CustomPacketPayload {
    public static final FoodUseCancel INSTANCE = new FoodUseCancel();
    public static final Type<FoodUseCancel> TYPE = new Type<>(AshenFrontierCore.id("food_use_cancel"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FoodUseCancel> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, STREAM_CODEC, FoodUseCancel::handle);
    }

    public static void send(ServerPlayer player) {
        if (player.connection != null && player.connection.hasChannel(TYPE)) {
            PacketDistributor.sendToPlayer(player, INSTANCE);
        }
    }

    private static void handle(FoodUseCancel packet, IPayloadContext context) {
        context.enqueueWork(() -> {
            var player = context.player();
            if (player != null && player.isUsingItem()
                    && (player.getUseItem().getItem() instanceof IntakeItem || player.getUseItem().getItem() instanceof MedicalItem)) {
                player.stopUsingItem();
            }
        });
    }
}
