package io.github.rs0325.ashenfrontier.world;

import com.mojang.serialization.MapCodec;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.SoilContamination;
import io.github.rs0325.ashenfrontier.core.food.SoilBedQuery;
import io.github.rs0325.ashenfrontier.core.world.WorldRegionQuery;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import io.github.rs0325.ashenfrontier.world.structure.LootMarkerProcessor;
import java.io.IOException;
import java.nio.file.Files;

@Mod(AshenFrontierWorld.MOD_ID)
public final class AshenFrontierWorld {
    public static final String MOD_ID = "ashen_frontier_world";
    private static final DeferredRegister<MapCodec<? extends ChunkGenerator>> GENERATORS =
            DeferredRegister.create(Registries.CHUNK_GENERATOR, AshenFrontierCore.NAMESPACE);
    private static final DeferredRegister<MapCodec<? extends BiomeSource>> BIOME_SOURCES =
            DeferredRegister.create(Registries.BIOME_SOURCE, AshenFrontierCore.NAMESPACE);

    public AshenFrontierWorld(IEventBus bus, ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, MapClientConfig.SPEC);
        bus.addListener(MapTeleportRequest::register);
        LootMarkerProcessor.register(bus);
        GENERATORS.register("fixed_map", () -> FixedMapChunkGenerator.CODEC);
        BIOME_SOURCES.register("fixed_map", () -> FixedMapBiomeSource.CODEC);
        GENERATORS.register(bus);
        BIOME_SOURCES.register(bus);
        BiomeAtmosphere.register(bus);
        BlockContamination.register(bus);
        BlockWaterIce.register(bus);
        io.github.rs0325.ashenfrontier.core.shelter.Shelter.locations(FixedShelter::location);
        WorldRegionQuery.register(new WorldRegionQuery.Provider() {
            @Override
            public int regionId(ServerLevel level, BlockPos pos) {
                if (!(level.getChunkSource().getGenerator() instanceof FixedMapChunkGenerator fixed)) return 0;
                return FixedMapData.require(fixed.mapVersion()).region(pos.getX(), pos.getZ());
            }

            @Override
            public boolean isProtectedSafeZone(ServerLevel level, BlockPos pos) {
                if (!(level.getChunkSource().getGenerator() instanceof FixedMapChunkGenerator)) return true;
                return FixedShelter.isProtectedSafeZone(level, pos);
            }

            @Override
            public double walkwayDistance(ServerLevel level, BlockPos pos) {
                if (!(level.getChunkSource().getGenerator() instanceof FixedMapChunkGenerator fixed)) return 0.0;
                return FixedMapData.require(fixed.mapVersion()).walkways().sample(pos.getX(), pos.getZ()).distance();
            }
        });
        NeoForge.EVENT_BUS.addListener(AshenFrontierWorld::beforeStart);
        NeoForge.EVENT_BUS.addListener(AshenFrontierWorld::loadLevel);
        NeoForge.EVENT_BUS.addListener(AshenFrontierWorld::createSpawn);
        NeoForge.EVENT_BUS.addListener(AshenFrontierWorld::starting);
        NeoForge.EVENT_BUS.addListener((SoilBedQuery event) -> event.provide(
                ShelterSoil.origin(event.level, event.pos),
                BlockContamination.get(event.level, event.pos).map(SoilContamination::stages).orElse(null)));
        NeoForge.EVENT_BUS.addListener((SoilBedQuery.Invalidate event) ->
                ShelterSoil.invalidate(event.level, event.pos));
    }

    private static void beforeStart(ServerAboutToStartEvent event) {
        var server = event.getServer();
        var stems = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM);
        if (!(stems.get(LevelStem.OVERWORLD).generator() instanceof FixedMapChunkGenerator generator)) return;
        BundledMaps.require(generator.mapVersion());
        var shelterPath=server.getWorldPath(LevelResource.ROOT).resolve("data/"+ShelterSoil.ID+".dat");
        if(Files.exists(shelterPath))try {
            ShelterSoil.load(NbtIo.readCompressed(shelterPath,NbtAccounter.unlimitedHeap()).getCompound("data"),server.registryAccess());
        } catch(IOException|RuntimeException e) {throw new IllegalStateException("共有物資と栽培床の発行記録を読めません",e);}
        var path = server.getWorldPath(LevelResource.ROOT).resolve("data/" + MapSavedData.ID + ".dat");
        if (!Files.exists(path)) return;
        // 標準SavedData読込みは破損時に新規作成へ進むため、その前に照合する。
        try {
            var tag = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
            MapSavedData.requireMatch(MapSavedData.decode(tag.getCompound("data")), generator.mapVersion());
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("固定マップ版 " + generator.mapVersion().mapVersion() + ": 保存済み照合記録を読めません", e);
        }
    }

    private static void loadLevel(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD
                || !(level.getChunkSource().getGenerator() instanceof FixedMapChunkGenerator generator)) return;
        MapSavedData.verify(level, generator.mapVersion());
    }

    private static void starting(ServerStartingEvent event) {
        var level = event.getServer().overworld();
        configureFixedMap(level, level.getChunkSource().getGenerator());
        if (level.getChunkSource().getGenerator() instanceof FixedMapChunkGenerator fixed)
            DynamicWaterSources.connect(level, fixed);
        FixedShelter.initialize(level);
    }

    private static void createSpawn(LevelEvent.CreateSpawnPosition event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !(level.getChunkSource().getGenerator() instanceof FixedMapChunkGenerator fixed)
                || !fixed.mapVersion().mapVersion().equals("earth_002")) return;
        DynamicWaterSources.newWorld(level);
        level.setDefaultSpawnPos(initialSpawn(fixed), 0);
        event.setCanceled(true);
    }

    static BlockPos initialSpawn(FixedMapChunkGenerator generator) {
        if (!generator.mapVersion().mapVersion().equals("earth_002")) return new BlockPos(-8500, 100, -8192);
        return FixedShelter.spawn();
    }

    static void configureFixedMap(ServerLevel level, ChunkGenerator generator) {
        if (!(generator instanceof FixedMapChunkGenerator fixed)) return;
        if (fixed.mapVersion().isPreview()) level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_SPAWN_RADIUS).set(0,level.getServer());
        level.getWorldBorder().setCenter(0, 0);
        level.getWorldBorder().setSize(MapCoordinates.MAX - MapCoordinates.MIN);
        var spawn = level.getLevelData().getSpawnPos();
        if (!MapCoordinates.contains(spawn.getX(), spawn.getZ())) {
            level.setDefaultSpawnPos(initialSpawn(fixed), 0);
        }
    }
}
