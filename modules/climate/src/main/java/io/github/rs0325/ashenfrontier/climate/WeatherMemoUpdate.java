package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * 個人端末「状態」タブの気象観測メモ同期パケット。
 * 観測器操作・ログイン・リスポーン時のみ本人へ送信し、未測定の精密数値は含めない。
 */
public record WeatherMemoUpdate(
        boolean hasWind, long windTick, int windCompassIndex, int windAngleDeg, int windClassIndex,
        boolean hasRain, long rainFromTick, long rainToTick, double rainMm, boolean rainContaminated,
        int weatherEvents
) implements CustomPacketPayload {
    public static final Type<WeatherMemoUpdate> TYPE = new Type<>(AshenFrontierCore.id("weather_memo"));
    public static final StreamCodec<RegistryFriendlyByteBuf, WeatherMemoUpdate> CODEC = StreamCodec.of(
            (buf, v) -> {
                buf.writeBoolean(v.hasWind);
                buf.writeVarLong(Math.max(0L, v.windTick));
                buf.writeByte(v.windCompassIndex & 15);
                buf.writeVarInt(Math.floorMod(v.windAngleDeg, 360));
                buf.writeByte(Math.clamp(v.windClassIndex, 0, 4));
                buf.writeBoolean(v.hasRain);
                buf.writeVarLong(Math.max(0L, v.rainFromTick));
                buf.writeVarLong(Math.max(0L, v.rainToTick));
                buf.writeDouble(Math.max(0.0, v.rainMm));
                buf.writeBoolean(v.rainContaminated);
                buf.writeVarInt(v.weatherEvents);
            },
            buf -> new WeatherMemoUpdate(
                    buf.readBoolean(), buf.readVarLong(), buf.readUnsignedByte() & 15,
                    Math.floorMod(buf.readVarInt(), 360), Math.clamp(buf.readUnsignedByte(), 0, 4),
                    buf.readBoolean(), buf.readVarLong(), buf.readVarLong(),
                    Math.max(0.0, buf.readDouble()), buf.readBoolean(), buf.readVarInt()));

    private static final WeatherMemoUpdate EMPTY = new WeatherMemoUpdate(
            false, 0L, 0, 0, 0, false, 0L, 0L, 0.0, false, 0);
    private static WeatherMemoUpdate client = EMPTY;

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, CODEC, (packet, context) ->
                context.enqueueWork(() -> client = packet));
    }

    public static WeatherMemoUpdate client() {
        return client;
    }

    public static void clearClient() {
        client = EMPTY;
    }

    static void send(ServerPlayer player, WeatherMemoData data) {
        if (player instanceof net.neoforged.neoforge.common.util.FakePlayer) return;
        if (player.connection != null && player.connection.hasChannel(TYPE)) {
            PacketDistributor.sendToPlayer(player, data.toPayload());
        }
    }
}
