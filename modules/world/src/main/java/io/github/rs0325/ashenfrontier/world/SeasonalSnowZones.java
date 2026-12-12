package io.github.rs0325.ashenfrontier.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import io.github.rs0325.ashenfrontier.world.structure.RuinProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 季節積雪（#178）向けの読み取り専用除外域アダプタ。
 * 地形生成ソース（FixedMapData / FixedShelter）のmanifestハッシュを変更せずに、
 * earth_002のD5徒歩路（index.jsonのwalkways）・保護域（protection.json）・シェルター地上入口をO(1)空間索引で照会する。
 */
public final class SeasonalSnowZones {
    private static final int CELL_SHIFT = 7; // 128B 格子

    private static final class Index {
        final TerrainWalkways walkways;
        final Map<Long, List<AABB>> protectionByCell;

        Index(TerrainWalkways walkways, Map<Long, List<AABB>> protectionByCell) {
            this.walkways = walkways;
            this.protectionByCell = protectionByCell;
        }

        boolean isExcluded(int x, int y, int z) {
            if (walkways != null && walkways.sample(x, z).distance() <= 4.0) return true;
            if (!protectionByCell.isEmpty()) {
                var boxes = protectionByCell.get(cellKey(x >> CELL_SHIFT, z >> CELL_SHIFT));
                if (boxes != null) {
                    double px = x + 0.5;
                    double py = y + 0.5;
                    double pz = z + 0.5;
                    for (var box : boxes) {
                        if (px >= box.minX && px < box.maxX
                                && py >= box.minY && py < box.maxY
                                && pz >= box.minZ && pz < box.maxZ) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }
    }

    private static final Index EMPTY = new Index(null, Map.of());
    private static final Map<MapVersion, Index> CACHE = new HashMap<>();

    private SeasonalSnowZones() {}

    /** ServerStartedEvent等で事前構築し、稼働中tickの読込みスパイクを防ぐ。 */
    public static synchronized void prepare(MapVersion version) {
        index(version);
    }

    private static synchronized Index index(MapVersion version) {
        if (version == null || !version.isPreview()) return EMPTY;
        return CACHE.computeIfAbsent(version, SeasonalSnowZones::load);
    }

    private static Index load(MapVersion version) {
        TerrainWalkways walkways = loadD5Walkways(version);
        Map<Long, List<AABB>> protection = loadProtection(version);
        return new Index(walkways, protection);
    }

    private static TerrainWalkways loadD5Walkways(MapVersion version) {
        String path = "/data/ashen_frontier/fixed_map/" + version.mapVersion() + "/index.json";
        try (var stream = SeasonalSnowZones.class.getResourceAsStream(path)) {
            if (stream == null) return null;
            try (var reader = new JsonReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                reader.beginObject();
                while (reader.hasNext()) {
                    String name = reader.nextName();
                    if ("walkways".equals(name)) {
                        var array = JsonParser.parseReader(reader).getAsJsonArray();
                        return new TerrainWalkways(array, 0L);
                    } else {
                        reader.skipValue();
                    }
                }
                reader.endObject();
            }
        } catch (IOException e) {
            throw new IllegalStateException("季節積雪用のD5徒歩路を読めません: " + path, e);
        }
        return null;
    }

    private static Map<Long, List<AABB>> loadProtection(MapVersion version) {
        String path = "/data/ashen_frontier/structures/" + version.mapVersion() + "/protection.json";
        try (var stream = SeasonalSnowZones.class.getResourceAsStream(path)) {
            if (stream == null) return Map.of();
            var doc = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            List<AABB> boxes = RuinProtection.read(doc);
            if (boxes.isEmpty()) return Map.of();
            var byCell = new HashMap<Long, List<AABB>>();
            for (var box : boxes) {
                int minCx = (int) Math.floor(box.minX) >> CELL_SHIFT;
                int maxCx = (int) Math.floor(box.maxX) >> CELL_SHIFT;
                int minCz = (int) Math.floor(box.minZ) >> CELL_SHIFT;
                int maxCz = (int) Math.floor(box.maxZ) >> CELL_SHIFT;
                for (int cx = minCx; cx <= maxCx; cx++) {
                    for (int cz = minCz; cz <= maxCz; cz++) {
                        byCell.computeIfAbsent(cellKey(cx, cz), ignored -> new ArrayList<>()).add(box);
                    }
                }
            }
            byCell.replaceAll((k, v) -> List.copyOf(v));
            return Map.copyOf(byCell);
        } catch (IOException e) {
            throw new IllegalStateException("季節積雪用の保護域を読めません: " + path, e);
        }
    }

    private static long cellKey(int cx, int cz) {
        return (((long) cx) << 32) ^ (cz & 0xffffffffL);
    }

    /** 保護域・徒歩路4B以内・施設入口12B以内・マップ範囲外を除外する（earth_002はD5 walkways＋protection.jsonを参照）。 */
    public static boolean isSnowExcluded(MapVersion version, FixedMapData mapData, int x, int y, int z) {
        if (!MapCoordinates.contains(x, z)) return true;
        if (mapData.isProtected(x, z) || mapData.contaminationProtected(x, z)) return true;
        return index(version).isExcluded(x, y, z);
    }

    /** 地上シェルター入口位置（earth_002のみ）。未対応版はnull。 */
    public static BlockPos surfaceEntrance(ServerLevel level) {
        if (!(level.getChunkSource().getGenerator() instanceof FixedMapChunkGenerator fixed)
                || !fixed.mapVersion().isPreview()) return null;
        var doc = FixedShelter.data();
        return doc.has("surface_entrance_xyz") ? FixedShelter.position(doc, "surface_entrance_xyz") : null;
    }
}
