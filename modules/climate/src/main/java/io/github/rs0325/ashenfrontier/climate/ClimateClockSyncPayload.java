package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.time.DayLengthHistory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * サーバーの ClimateClock（日長履歴）をクライアントへ同期する低頻度パケット。
 * ログイン・リスポーン・次元移動・日長変更時のみ送信する。
 */
public record ClimateClockSyncPayload(List<DayLengthHistory.Change> changes) implements CustomPacketPayload {
    public static final Type<ClimateClockSyncPayload> TYPE = new Type<>(AshenFrontierCore.id("climate_clock"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ClimateClockSyncPayload> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeVarInt(value.changes.size());
                for (var change : value.changes) {
                    buf.writeVarLong(change.tick());
                    buf.writeVarLong(change.ticksPerDay());
                }
            },
            buf -> {
                int count = buf.readVarInt();
                if (count < 1 || count > 4096) {
                    throw new IllegalArgumentException("気候時計の同期履歴数が不正です");
                }
                List<DayLengthHistory.Change> list = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    list.add(new DayLengthHistory.Change(buf.readVarLong(), buf.readVarLong()));
                }
                return new ClimateClockSyncPayload(List.copyOf(list));
            });

    public ClimateClockSyncPayload {
        changes = List.copyOf(changes);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE, CODEC, (packet, context) ->
                context.enqueueWork(() -> ClimateClientClock.accept(packet.changes)));
    }

    static void send(ServerPlayer player) {
        if (player instanceof net.neoforged.neoforge.common.util.FakePlayer) return;
        ServerLevel overworld = player.server.overworld();
        if (ClimateQuery.mapVersion(overworld).isEmpty()) return;
        if (player.connection != null && player.connection.hasChannel(TYPE)) {
            PacketDistributor.sendToPlayer(player, new ClimateClockSyncPayload(ClimateClock.get(overworld).history().changes()));
        }
    }

    static void sendAll(ServerLevel overworld) {
        if (ClimateQuery.mapVersion(overworld).isEmpty()) return;
        var payload = new ClimateClockSyncPayload(ClimateClock.get(overworld).history().changes());
        for (ServerPlayer player : overworld.getServer().getPlayerList().getPlayers()) {
            if (player instanceof net.neoforged.neoforge.common.util.FakePlayer) continue;
            if (player.connection != null && player.connection.hasChannel(TYPE)) {
                PacketDistributor.sendToPlayer(player, payload);
            }
        }
    }
}
