package io.github.rs0325.ashenfrontier.climate;

import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * S1季節雪層が配置したブロック座標と層数(1〜4)をチャンク単位で追跡するAttachment。
 * M2常雪・氷河G01やプレイヤー設置雪と混同せず、破壊時ドロップ抑止・融雪除去・置換減算・再ロード復元をO(1)で行う。
 */
final class SeasonalSnowChunk {
    private static final DeferredRegister<AttachmentType<?>> TYPES =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, AshenFrontierClimate.MOD_ID);

    // 1エントリを [posLong, layers] の2要素で直列化する（既存未リリースの試験形式）。
    private static final Codec<Long2ByteOpenHashMap> MAP_CODEC = Codec.LONG.listOf().xmap(
            list -> {
                var map = new Long2ByteOpenHashMap(list.size() / 2);
                map.defaultReturnValue((byte) 0);
                for (int i = 0; i + 1 < list.size(); i += 2) {
                    long pos = list.get(i);
                    int layers = (int) Math.clamp(list.get(i + 1), 1L, SeasonalSnowModel.MAX_LAYERS);
                    map.put(pos, (byte) layers);
                }
                return map;
            },
            map -> {
                var list = new ArrayList<Long>(map.size() * 2);
                var it = map.long2ByteEntrySet().fastIterator();
                while (it.hasNext()) {
                    var e = it.next();
                    list.add(e.getLongKey());
                    list.add((long) e.getByteValue());
                }
                return list;
            });

    static final Supplier<AttachmentType<Long2ByteOpenHashMap>> POSITIONS = TYPES.register(
            "seasonal_snow_positions",
            () -> AttachmentType.builder(() -> {
                var map = new Long2ByteOpenHashMap(0);
                map.defaultReturnValue((byte) 0);
                return map;
            }).serialize(MAP_CODEC).build());

    private SeasonalSnowChunk() {}

    static void register(IEventBus bus) {
        TYPES.register(bus);
    }

    static boolean isSeasonal(ServerLevel level, BlockPos pos) {
        return layers(level, pos) > 0;
    }

    static boolean isSeasonal(LevelChunk chunk, BlockPos pos) {
        return chunk.hasData(POSITIONS) && chunk.getData(POSITIONS).get(pos.asLong()) > 0;
    }

    static int layers(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return 0;
        var chunk = level.getChunkAt(pos);
        return chunk.hasData(POSITIONS) ? chunk.getData(POSITIONS).get(pos.asLong()) : 0;
    }

    static boolean hasAny(LevelChunk chunk) {
        return chunk.hasData(POSITIONS) && !chunk.getData(POSITIONS).isEmpty();
    }

    static void mark(LevelChunk chunk, BlockPos pos, int layers) {
        byte clamped = (byte) Math.clamp(layers, 1, SeasonalSnowModel.MAX_LAYERS);
        var map = chunk.getData(POSITIONS);
        if (map.put(pos.asLong(), clamped) != clamped) {
            chunk.setUnsaved(true);
        }
    }

    static int unmark(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return 0;
        return unmark(level.getChunkAt(pos), pos);
    }

    static int unmark(LevelChunk chunk, BlockPos pos) {
        if (!chunk.hasData(POSITIONS)) return 0;
        var map = chunk.getData(POSITIONS);
        byte removed = map.remove(pos.asLong());
        if (removed > 0) {
            if (map.isEmpty()) chunk.removeData(POSITIONS);
            chunk.setUnsaved(true);
        }
        return removed;
    }

    static long[] keysArray(LevelChunk chunk) {
        if (!hasAny(chunk)) return new long[0];
        return chunk.getData(POSITIONS).keySet().toLongArray();
    }

    static long estimatedBytes(LevelChunk chunk) {
        if (!hasAny(chunk)) return 0L;
        // Long2ByteOpenHashMap: key(8B) + value(1B) + load factor overhead (~18B/entry)
        return 64L + chunk.getData(POSITIONS).size() * 18L;
    }
}
