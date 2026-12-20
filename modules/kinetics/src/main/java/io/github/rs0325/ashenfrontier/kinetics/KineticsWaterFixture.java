package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceAccessProvider;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceDefinition;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceKey;
import io.github.rs0325.ashenfrontier.core.water.WaterSources;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * kinetics GameTest 群（#252 水車 / #253 動力ポンプ）で共有する単一の WaterSources フィクスチャ。
 * 同一テストワールド上で複数テストが別マップ定義を二重初期化する衝突を防ぐ。
 */
final class KineticsWaterFixture {
    static final WaterSourceKey.MapRef MAP = new WaterSourceKey.MapRef("kinetics_fixture", 1, "c".repeat(64));
    static final WaterSourceKey PUMP_POOL = new WaterSourceKey(MAP, WaterSourceKey.Kind.SURFACE, "pump_test_pool");
    static final WaterSourceKey ACTIVE_RIVER = new WaterSourceKey(MAP, WaterSourceKey.Kind.SURFACE, "active_river");
    static final WaterSourceKey DEPLETED_RIVER = new WaterSourceKey(MAP, WaterSourceKey.Kind.SURFACE, "depleted_river");
    static final WaterSourceKey STILL_LAKE = new WaterSourceKey(MAP, WaterSourceKey.Kind.SURFACE, "still_lake");
    static final WaterSourceKey DEPLETED_STILL_LAKE = new WaterSourceKey(MAP, WaterSourceKey.Kind.SURFACE, "depleted_still_lake");
    static final WaterSourceKey STILL_OCEAN = new WaterSourceKey(MAP, WaterSourceKey.Kind.SURFACE, "ocean");

    private static final Map<BlockPos, WaterSourceKey> SURFACE_ACCESS = new HashMap<>();
    private static boolean initialized;

    private KineticsWaterFixture() {}

    static void bind(ServerLevel level) {
        List<WaterSourceDefinition> defs = List.of(
                new WaterSourceDefinition(PUMP_POOL, AshenFrontierCore.id("raw_water"),
                        Optional.of(new WaterSourceDefinition.Stock(10_000_000L, 10_000_000L))),
                new WaterSourceDefinition(ACTIVE_RIVER, AshenFrontierCore.id("raw_water"),
                        Optional.of(new WaterSourceDefinition.Stock(10_000_000L, 5_000_000L))),
                new WaterSourceDefinition(DEPLETED_RIVER, AshenFrontierCore.id("raw_water"),
                        Optional.of(new WaterSourceDefinition.Stock(10_000_000L, 0L))),
                new WaterSourceDefinition(STILL_LAKE, AshenFrontierCore.id("raw_water"),
                        Optional.of(new WaterSourceDefinition.Stock(10_000_000L, 5_000_000L))),
                new WaterSourceDefinition(DEPLETED_STILL_LAKE, AshenFrontierCore.id("raw_water"),
                        Optional.of(new WaterSourceDefinition.Stock(10_000_000L, 0L))),
                new WaterSourceDefinition(STILL_OCEAN, AshenFrontierCore.id("polluted_seawater"),
                        Optional.empty())
        );
        WaterSourceAccessProvider provider = (lvl, pos, kind) -> kind == WaterSourceKey.Kind.SURFACE
                ? Optional.ofNullable(SURFACE_ACCESS.get(pos)).map(k -> new WaterSourceAccessProvider.Access(
                        k,
                        k.equals(STILL_OCEAN),
                        Integer.MAX_VALUE,
                        Double.POSITIVE_INFINITY,
                        k.equals(ACTIVE_RIVER) || k.equals(DEPLETED_RIVER)))
                : Optional.empty();
        var file = DimensionType.getStorageFolder(level.dimension(),
                        level.getServer().getWorldPath(LevelResource.ROOT))
                .resolve("data").resolve(WaterSources.ID + ".dat");
        if (!initialized && Files.notExists(file)) {
            WaterSources.initializeNewWorld(level, MAP, defs, provider);
        } else {
            WaterSources.bindDefinitions(level, MAP, defs, provider);
        }
        initialized = true;
    }

    static void clear() {
        SURFACE_ACCESS.clear();
    }

    static void put(BlockPos pos, WaterSourceKey key) {
        SURFACE_ACCESS.put(pos.immutable(), key);
    }

    static void remove(BlockPos pos) {
        SURFACE_ACCESS.remove(pos);
    }
}
