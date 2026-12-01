package io.github.rs0325.ashenfrontier.world;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import io.github.rs0325.ashenfrontier.world.structure.FacilityPlacement;
import java.util.List;
import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/** 配置図と版固定の細部から地形を生成する。バニラの構造物・装飾は生成しない。 */
public final class FixedMapChunkGenerator extends ChunkGenerator {
    public static final MapCodec<FixedMapChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            FixedMapBiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> (FixedMapBiomeSource) g.biomeSource),
            MapVersion.CODEC.fieldOf("map").forGetter(FixedMapChunkGenerator::mapVersion),
            Codec.intRange(0, 2).optionalFieldOf("ruin_density", 0).forGetter(FixedMapChunkGenerator::ruinDensity)
    ).apply(i, FixedMapChunkGenerator::new));
    private final MapVersion mapVersion;
    private final FixedTerrain terrain;
    private final int ruinDensity;
    private volatile FacilityPlacement facilities;

    /** 同梱版との一致を検証する。不足・不一致なら生成開始前に例外で停止する。 */
    public FixedMapChunkGenerator(FixedMapBiomeSource biomeSource, MapVersion mapVersion) {
        this(biomeSource, mapVersion, 2);
    }

    /** 0=なし、1=半分、2=標準。旧Codecに欄がない場合は0として旧未生成部を維持する。 */
    public FixedMapChunkGenerator(FixedMapBiomeSource biomeSource, MapVersion mapVersion, int ruinDensity) {
        super(biomeSource);
        if (ruinDensity < 0 || ruinDensity > 2) throw new IllegalArgumentException("一般棟密度は0/1/2です");
        this.ruinDensity = ruinDensity;
        BundledMaps.require(mapVersion);
        if (!biomeSource.mapVersion().equals(mapVersion)) throw new IllegalStateException("地形とバイオームの版が一致しません");
        this.mapVersion = mapVersion;
        this.terrain = new FixedTerrain(mapVersion);
    }

    /** このワールドが選択した不変の版。最新同梱版への自動更新はしない。 */
    public MapVersion mapVersion() { return mapVersion; }
    public int ruinDensity() { return ruinDensity; }

    /** E/Fの配置判定にも使う不変サンプラー。生成済みチャンクの変更は反映しない。 */
    public FixedTerrain terrain() { return terrain; }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() { return CODEC; }

    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> lookup, RandomState random, long seed) {
        return ChunkGeneratorStructureState.createForFlat(random, seed, biomeSource, Stream.<Holder<StructureSet>>empty());
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Blender blender, RandomState random, StructureManager structures, ChunkAccess chunk) {
        if (!MapCoordinates.contains(chunk.getPos().getMinBlockX(), chunk.getPos().getMinBlockZ())) {
            return CompletableFuture.completedFuture(chunk);
        }
        int minY=Math.max(-128,chunk.getMinBuildHeight());
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int blockX = chunk.getPos().getMinBlockX() + x;
                int blockZ = chunk.getPos().getMinBlockZ() + z;
                var column = terrain.column(blockX, blockZ);
                int top=Math.min(column.topY(),chunk.getMaxBuildHeight()-1);
                // NOISE段階は照明初期化前。高さマップは全列を書いた後にまとめて作る。
                for(int base=minY;base<=top;base+=16) {
                    var section=chunk.getSection(chunk.getSectionIndex(base));
                    for(int y=base;y<=Math.min(base+15,top);y++) {
                        section.setBlockState(x,y&15,z,column.state(y));
                    }
                }
            }
        }
        terrain.underground().placeEquipment(chunk);
        Heightmap.primeHeightmaps(chunk, EnumSet.of(Heightmap.Types.OCEAN_FLOOR_WG, Heightmap.Types.WORLD_SURFACE_WG));
        return CompletableFuture.completedFuture(chunk);
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        var column = terrain.column(x, z);
        for (int y = Math.min(column.topY(), level.getMaxBuildHeight() - 1); y >= level.getMinBuildHeight(); y--) {
            if (type.isOpaque().test(column.state(y))) return y + 1;
        }
        return level.getMinBuildHeight();
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        BlockState[] states = new BlockState[level.getHeight()];
        var column = terrain.column(x, z);
        for (int i = 0; i < states.length; i++) states[i] = column.state(level.getMinBuildHeight() + i);
        return new NoiseColumn(level.getMinBuildHeight(), states);
    }

    @Override
    public void buildSurface(WorldGenRegion level, StructureManager structures, RandomState random, ChunkAccess chunk) {}
    @Override
    public void applyCarvers(WorldGenRegion level, long seed, RandomState random, BiomeManager biomes,
                             StructureManager structures, ChunkAccess chunk, GenerationStep.Carving step) {}
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
        if (facilities == null) {
            synchronized (this) {
                if (facilities == null) facilities = FacilityPlacement.load(level, mapVersion.mapVersion(), ruinDensity);
            }
        }
        facilities.placeChunk(level, chunk);
    }
    @Override
    public void spawnOriginalMobs(WorldGenRegion level) {}
    @Override
    public int getMinY() { return -128; }
    @Override
    public int getGenDepth() { return 704; }
    @Override
    public int getSeaLevel() { return MapCoordinates.SEA_LEVEL; }
    @Override
    public void addDebugScreenInfo(List<String> info, RandomState random, BlockPos pos) {
        info.add("Fixed map: " + mapVersion.mapVersion());
    }
}
