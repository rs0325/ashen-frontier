package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.climate.room.RoomAir;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.world.BlockWaterIce;
import io.github.rs0325.ashenfrontier.world.FixedMapData;
import io.github.rs0325.ashenfrontier.world.MapCoordinates;
import io.github.rs0325.ashenfrontier.world.MapVersion;
import io.github.rs0325.ashenfrontier.world.SeasonalSnowZones;
import io.github.rs0325.ashenfrontier.world.ShelterSoil;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * ロード中チャンクの適格地表へバニラ雪層（1〜4層）を有界キュー（上限128列/tick）で反映する。
 * 未ロードチャンクを強制読込せず、屋内・入口・歩行床・保護域・農地・採水面・水際・M2常雪を除外する。
 */
final class SeasonalSnowSurface {
    private static final long NO_CHUNK = Long.MIN_VALUE;
    private static final int SHELTER_ENTRANCE_RADIUS = 12;

    private final Int2ObjectOpenHashMap<LongOpenHashSet> loadedByCell = new Int2ObjectOpenHashMap<>();
    private final LongLinkedOpenHashSet dirtyChunks = new LongLinkedOpenHashSet();
    private long activeChunk = NO_CHUNK;
    private int columnCursor;

    void onChunkLoad(LevelChunk chunk, SeasonalSnowStore store) {
        ChunkPos pos = chunk.getPos();
        int centerX = pos.getMinBlockX() + 8;
        int centerZ = pos.getMinBlockZ() + 8;
        if (!MapCoordinates.contains(centerX, centerZ)) return;
        int cell = SeasonalSnowModel.cellIndex(centerX, centerZ);
        long key = pos.toLong();
        loadedByCell.computeIfAbsent(cell, ignored -> new LongOpenHashSet()).add(key);
        if (store.totalSwe(cell) >= SeasonalSnowModel.LAYER_KG_M2 || SeasonalSnowChunk.hasAny(chunk)) {
            dirtyChunks.add(key);
        }
    }

    void onChunkUnload(ChunkPos pos) {
        int centerX = pos.getMinBlockX() + 8;
        int centerZ = pos.getMinBlockZ() + 8;
        if (!MapCoordinates.contains(centerX, centerZ)) return;
        int cell = SeasonalSnowModel.cellIndex(centerX, centerZ);
        long key = pos.toLong();
        var set = loadedByCell.get(cell);
        if (set != null) {
            set.remove(key);
            if (set.isEmpty()) loadedByCell.remove(cell);
        }
        dirtyChunks.remove(key);
        if (activeChunk == key) {
            activeChunk = NO_CHUNK;
            columnCursor = 0;
        }
    }

    void enqueueCell(int cell) {
        var set = loadedByCell.get(cell);
        if (set == null || set.isEmpty()) return;
        var it = set.iterator();
        while (it.hasNext()) {
            dirtyChunks.add(it.nextLong());
        }
    }

    void enqueueChunk(ChunkPos pos) {
        int centerX = pos.getMinBlockX() + 8;
        int centerZ = pos.getMinBlockZ() + 8;
        if (!MapCoordinates.contains(centerX, centerZ)) return;
        int cell = SeasonalSnowModel.cellIndex(centerX, centerZ);
        long key = pos.toLong();
        loadedByCell.computeIfAbsent(cell, ignored -> new LongOpenHashSet()).add(key);
        dirtyChunks.add(key);
    }

    boolean hasPendingWork() {
        return activeChunk != NO_CHUNK || !dirtyChunks.isEmpty();
    }

    long estimatedMemoryBytes(ServerLevel level) {
        long bytes = 128L + dirtyChunks.size() * 16L;
        for (var set : loadedByCell.values()) {
            bytes += 64L + set.size() * 16L;
            var it = set.iterator();
            while (it.hasNext()) {
                long key = it.nextLong();
                int cx = ChunkPos.getX(key);
                int cz = ChunkPos.getZ(key);
                if (level.hasChunk(cx, cz)) {
                    bytes += SeasonalSnowChunk.estimatedBytes(level.getChunk(cx, cz));
                }
            }
        }
        return bytes;
    }

    /** 最大maxColumns列・deadlineNanos以内でロード中チャンクの地表雪層を更新する。 */
    int processQueue(ServerLevel level, SeasonalSnowStore store, int maxColumns, long deadlineNanos) {
        if (maxColumns <= 0 || !hasPendingWork()) return 0;
        var version = ClimateQuery.mapVersion(level).orElse(null);
        var mapData = version == null ? null : FixedMapData.require(version);
        var shelterEntrance = SeasonalSnowZones.surfaceEntrance(level);
        var rooms = RoomAir.get(level);
        var fertileSoil = NatureContent.block("fertile_soil");
        var mutableSnow = new BlockPos.MutableBlockPos();
        var mutableSupport = new BlockPos.MutableBlockPos();
        var scratch = new BlockPos.MutableBlockPos();
        int processed = 0;

        while (processed < maxColumns && System.nanoTime() < deadlineNanos) {
            if (activeChunk == NO_CHUNK) {
                if (dirtyChunks.isEmpty()) break;
                activeChunk = dirtyChunks.removeFirstLong();
                columnCursor = 0;
            }
            int chunkX = ChunkPos.getX(activeChunk);
            int chunkZ = ChunkPos.getZ(activeChunk);
            if (!level.hasChunk(chunkX, chunkZ)) {
                activeChunk = NO_CHUNK;
                columnCursor = 0;
                continue;
            }
            LevelChunk chunk = level.getChunk(chunkX, chunkZ);
            int minX = chunk.getPos().getMinBlockX();
            int minZ = chunk.getPos().getMinBlockZ();
            while (columnCursor < 256 && processed < maxColumns && System.nanoTime() < deadlineNanos) {
                int lx = columnCursor & 15;
                int lz = (columnCursor >> 4) & 15;
                columnCursor++;
                processed++;
                updateColumn(level, chunk, store, version, mapData, shelterEntrance, rooms, fertileSoil,
                        minX + lx, minZ + lz, lx, lz, mutableSnow, mutableSupport, scratch);
            }
            if (columnCursor >= 256) {
                cleanupStaleTracked(level, chunk, store, scratch);
                activeChunk = NO_CHUNK;
                columnCursor = 0;
            }
        }
        return processed;
    }

    private static void updateColumn(ServerLevel level, LevelChunk chunk, SeasonalSnowStore store,
                                     MapVersion version, FixedMapData mapData, BlockPos shelterEntrance,
                                     RoomAir rooms, Block fertileSoil,
                                     int x, int z, int lx, int lz,
                                     BlockPos.MutableBlockPos snowPos, BlockPos.MutableBlockPos supportPos,
                                     BlockPos.MutableBlockPos scratch) {
        if (!MapCoordinates.contains(x, z)) return;
        double effectiveSwe = store.effectiveColumnSwe(x, z);
        int targetLayers = SeasonalSnowModel.layersForSwe(effectiveSwe);
        if (targetLayers == 0 && !SeasonalSnowChunk.hasAny(chunk)) return;

        int surfaceTop = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz);
        if (surfaceTop < level.getMinBuildHeight()) return;
        BlockState topState = chunk.getBlockState(supportPos.set(x, surfaceTop, z));
        int snowY;
        int supportY;
        BlockState snowState;
        BlockState supportState;
        if (topState.is(Blocks.SNOW)) {
            snowY = surfaceTop;
            supportY = surfaceTop - 1;
            snowPos.set(x, snowY, z);
            if (!SeasonalSnowChunk.isSeasonal(chunk, snowPos)) {
                // M2常雪またはプレイヤー設置雪には干渉しない。
                return;
            }
            if (supportY < level.getMinBuildHeight()) return;
            snowState = topState;
            supportState = chunk.getBlockState(supportPos.set(x, supportY, z));
        } else {
            supportY = surfaceTop;
            snowY = surfaceTop + 1;
            if (snowY >= level.getMaxBuildHeight()) return;
            supportPos.set(x, supportY, z);
            snowPos.set(x, snowY, z);
            supportState = topState;
            snowState = chunk.getBlockState(snowPos);
        }

        if (targetLayers == 0) {
            if (SeasonalSnowChunk.isSeasonal(chunk, snowPos)) {
                SeasonalSnowChunk.unmark(chunk, snowPos);
                if (snowState.is(Blocks.SNOW)) {
                    setSnowBlock(level, snowPos, supportPos, Blocks.AIR.defaultBlockState(), supportState);
                }
            }
            return;
        }

        if (!isEligibleColumn(level, chunk, version, mapData, shelterEntrance, rooms, fertileSoil,
                x, z, snowPos, supportPos, snowState, supportState, scratch)) {
            if (SeasonalSnowChunk.isSeasonal(chunk, snowPos)) {
                SeasonalSnowChunk.unmark(chunk, snowPos);
                if (snowState.is(Blocks.SNOW)) {
                    setSnowBlock(level, snowPos, supportPos, Blocks.AIR.defaultBlockState(), supportState);
                }
            }
            return;
        }

        if (snowState.is(Blocks.SNOW) && snowState.getValue(SnowLayerBlock.LAYERS) == targetLayers) {
            SeasonalSnowChunk.mark(chunk, snowPos, targetLayers);
            return;
        }
        SeasonalSnowChunk.mark(chunk, snowPos, targetLayers);
        setSnowBlock(level, snowPos, supportPos,
                Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, targetLayers), supportState);
    }

    /** 隣接未ロードチャンクの同期生成を避けつつ、直下の草/ポドゾル/菌糸のSNOWY状態を直接更新する。 */
    private static void setSnowBlock(ServerLevel level, BlockPos snowPos, BlockPos supportPos,
                                     BlockState newSnowState, BlockState supportState) {
        level.setBlock(snowPos, newSnowState, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        if (supportState.hasProperty(SnowyDirtBlock.SNOWY)) {
            boolean snowy = newSnowState.is(Blocks.SNOW);
            if (supportState.getValue(SnowyDirtBlock.SNOWY) != snowy) {
                level.setBlock(supportPos, supportState.setValue(SnowyDirtBlock.SNOWY, snowy),
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
    }

    /** 屋根が後から増設された等で旧S1雪層が屋内化・消失した場合の残留追跡を回収する。 */
    private static void cleanupStaleTracked(ServerLevel level, LevelChunk chunk, SeasonalSnowStore store,
                                            BlockPos.MutableBlockPos scratch) {
        if (!SeasonalSnowChunk.hasAny(chunk)) return;
        int minY = level.getMinBuildHeight();
        for (long packed : SeasonalSnowChunk.keysArray(chunk)) {
            int x = BlockPos.getX(packed);
            int y = BlockPos.getY(packed);
            int z = BlockPos.getZ(packed);
            int topY = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
            int targetLayers = SeasonalSnowModel.layersForSwe(store.effectiveColumnSwe(x, z));
            if (y >= topY && targetLayers > 0) {
                if (chunk.getBlockState(scratch.set(x, y, z)).is(Blocks.SNOW)) continue;
                SeasonalSnowChunk.unmark(chunk, scratch);
                continue;
            }
            scratch.set(x, y, z);
            BlockState state = chunk.getBlockState(scratch);
            SeasonalSnowChunk.unmark(chunk, scratch);
            if (state.is(Blocks.SNOW)) {
                BlockPos snowPos = scratch.immutable();
                BlockPos below = snowPos.below();
                BlockState belowState = below.getY() >= minY
                        ? chunk.getBlockState(below)
                        : Blocks.AIR.defaultBlockState();
                setSnowBlock(level, snowPos, below, Blocks.AIR.defaultBlockState(), belowState);
            }
        }
    }

    static boolean isEligibleColumn(ServerLevel level, LevelChunk chunk, MapVersion version, FixedMapData mapData,
                                    BlockPos shelterEntrance, RoomAir rooms, Block fertileSoil,
                                    int x, int z, BlockPos snowPos, BlockPos supportPos,
                                    BlockState snowState, BlockState supportState,
                                    BlockPos.MutableBlockPos scratch) {
        if (!snowState.isAir() && !snowState.is(Blocks.SNOW)) return false;
        if (!snowState.getFluidState().isEmpty() || !supportState.getFluidState().isEmpty()) return false;
        if (isPermanentSnowOrIce(supportState)) return false;
        if (supportState.getBlock() instanceof FarmBlock || supportState.is(fertileSoil)) return false;
        if (supportState.is(Blocks.DIRT_PATH) || supportState.getBlock() instanceof TrapDoorBlock) return false;
        if (chunk.getBlockEntity(supportPos) != null) return false;
        if (ShelterSoil.origin(level, supportPos) != null) return false;
        if (!Blocks.SNOW.defaultBlockState().canSurvive(level, snowPos)) return false;
        if (level.getBrightness(LightLayer.BLOCK, snowPos) >= 12) return false;

        if (mapData != null) {
            if (SeasonalSnowZones.isSnowExcluded(version, mapData, x, snowPos.getY(), z)) return false;
            if (mapData.waterSurface(x, z) != Integer.MIN_VALUE) return false;
            if (mapData.waterSurface(x + 1, z) != Integer.MIN_VALUE
                    || mapData.waterSurface(x - 1, z) != Integer.MIN_VALUE
                    || mapData.waterSurface(x, z + 1) != Integer.MIN_VALUE
                    || mapData.waterSurface(x, z - 1) != Integer.MIN_VALUE) {
                return false;
            }
        }
        if (shelterEntrance != null) {
            long dx = (long) x - shelterEntrance.getX();
            long dz = (long) z - shelterEntrance.getZ();
            if (dx * dx + dz * dz <= (long) SHELTER_ENTRANCE_RADIUS * SHELTER_ENTRANCE_RADIUS) {
                return false;
            }
        }

        // 隣接水際・入口ブロックの除外（未ロードチャンクは強制読込しない）
        int snowY = snowPos.getY();
        int supportY = supportPos.getY();
        for (var dir : Direction.Plane.HORIZONTAL) {
            int nx = x + dir.getStepX();
            int nz = z + dir.getStepZ();
            if (!level.hasChunk(nx >> 4, nz >> 4)) continue;
            BlockState adjSnowState = level.getBlockState(scratch.set(nx, snowY, nz));
            if (!adjSnowState.getFluidState().isEmpty() || isEntranceBlock(adjSnowState)) return false;
            if (!level.getBlockState(scratch.set(nx, supportY, nz)).getFluidState().isEmpty()) return false;
        }

        if (rooms.isConfirmedIndoor(snowPos)) return false;

        // 屋根上判定：支持ブロック直下が空間なら、確定済みINDOORの屋根上のみ許可する。
        if (supportY > level.getMinBuildHeight()) {
            scratch.set(x, supportY - 1, z);
            BlockState belowState = chunk.getBlockState(scratch);
            if (belowState.isAir() || belowState.getCollisionShape(level, scratch).isEmpty()) {
                return rooms.isConfirmedIndoor(scratch);
            }
        }
        return true;
    }

    private static boolean isPermanentSnowOrIce(BlockState state) {
        return state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.POWDER_SNOW)
                || state.is(Blocks.ICE) || state.is(Blocks.PACKED_ICE) || state.is(Blocks.BLUE_ICE)
                || BlockWaterIce.isIce(state);
    }

    private static boolean isEntranceBlock(BlockState state) {
        var block = state.getBlock();
        return block instanceof DoorBlock || block instanceof TrapDoorBlock
                || block instanceof FenceGateBlock || block instanceof LadderBlock;
    }
}
