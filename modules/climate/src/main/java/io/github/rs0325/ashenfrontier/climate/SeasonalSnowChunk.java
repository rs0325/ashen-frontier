package io.github.rs0325.ashenfrontier.climate;

import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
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
 * S1季節雪層が配置したブロック座標をチャンク単位で追跡するAttachment。
 * M2常雪・氷河G01やプレイヤー設置雪と混同せず、破壊時ドロップ抑止・融雪除去・再ロード復元をO(1)で行う。
 */
final class SeasonalSnowChunk {
    private static final DeferredRegister<AttachmentType<?>> TYPES =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, AshenFrontierClimate.MOD_ID);

    private static final Codec<LongOpenHashSet> SET_CODEC = Codec.LONG.listOf().xmap(
            list -> {
                var set = new LongOpenHashSet(list.size());
                for (long pos : list) set.add(pos);
                return set;
            },
            set -> {
                var list = new ArrayList<Long>(set.size());
                var it = set.iterator();
                while (it.hasNext()) list.add(it.nextLong());
                return list;
            });

    static final Supplier<AttachmentType<LongOpenHashSet>> POSITIONS = TYPES.register(
            "seasonal_snow_positions",
            () -> AttachmentType.builder(() -> new LongOpenHashSet(0)).serialize(SET_CODEC).build());

    private SeasonalSnowChunk() {}

    static void register(IEventBus bus) {
        TYPES.register(bus);
    }

    static boolean isSeasonal(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return false;
        return isSeasonal(level.getChunkAt(pos), pos);
    }

    static boolean isSeasonal(LevelChunk chunk, BlockPos pos) {
        return chunk.hasData(POSITIONS) && chunk.getData(POSITIONS).contains(pos.asLong());
    }

    static boolean hasAny(LevelChunk chunk) {
        return chunk.hasData(POSITIONS) && !chunk.getData(POSITIONS).isEmpty();
    }

    static void mark(LevelChunk chunk, BlockPos pos) {
        var set = chunk.getData(POSITIONS);
        if (set.add(pos.asLong())) {
            chunk.setUnsaved(true);
        }
    }

    static boolean unmark(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return false;
        return unmark(level.getChunkAt(pos), pos);
    }

    static boolean unmark(LevelChunk chunk, BlockPos pos) {
        if (!chunk.hasData(POSITIONS)) return false;
        var set = chunk.getData(POSITIONS);
        boolean removed = set.remove(pos.asLong());
        if (removed) {
            if (set.isEmpty()) chunk.removeData(POSITIONS);
            chunk.setUnsaved(true);
        }
        return removed;
    }

    static List<BlockPos> snapshot(LevelChunk chunk) {
        if (!hasAny(chunk)) return List.of();
        var set = chunk.getData(POSITIONS);
        var list = new ArrayList<BlockPos>(set.size());
        var it = set.iterator();
        while (it.hasNext()) list.add(BlockPos.of(it.nextLong()));
        return list;
    }

    static long estimatedBytes(LevelChunk chunk) {
        if (!hasAny(chunk)) return 0L;
        // LongOpenHashSet: key array (~8B * capacity, ~16B/entry) + overhead
        return 64L + chunk.getData(POSITIONS).size() * 16L;
    }
}
