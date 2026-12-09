package io.github.rs0325.ashenfrontier.structures;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.rs0325.ashenfrontier.world.structure.FacilityManifest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Rotation;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * 合成・傾斜済みモジュラー廃墟テンプレートのプールを生成し、既存StructureConverterで48³分割・検証して出力する。
 * 半径96B以内の同一外観重複回避と採用回数減衰による決定的選択も提供する。
 */
final class ModularRuinGenerator {
    static final long DEDUP_RADIUS = 96L;
    static final int DEFAULT_POOL_SIZE = 48;

    record VariantSpec(String id, int spansX, int spansZ, int floors,
                       Double thetaXDeg, Double thetaZDeg, Double damageProbability) {}

    record Config(String partsDir, String outputDir, String mapVersion, String idPrefix,
                  Integer poolSize, Double damageProbability, Integer maxExcavationAirAboveFloor,
                  FacilityManifest.Rights rights, List<VariantSpec> variants) {}

    record PoolEntry(String id, FacilityManifest manifest, String appearanceKey, BlockPos entranceLocal,
                     BlockPos size, BlockPos sourceOffset, int skirtDepth, ModularRuinTilter.TiltAngle tilt,
                     int cellCount, int airCount, long compressedBytes) {}

    record PoolResult(List<PoolEntry> entries, long totalCells, long totalCompressedBytes) {}

    record PlacedSite(int x, int z, String appearanceKey) {}

    record PlacementChoice(PoolEntry entry, Rotation rotation) {}

    private static final int[][] SCALE_PROFILES = {
            // {spansX, spansZ, minFloors, maxFloors}
            {1, 1, 2, 9},
            {1, 2, 2, 9},
            {2, 2, 3, 10},
            {2, 3, 3, 10},
            {3, 3, 4, 12}
    };

    private ModularRuinGenerator() {}

    static PoolResult generate(Path configFile, HolderLookup.Provider registries) throws IOException {
        Config config;
        try (var reader = Files.newBufferedReader(configFile)) {
            config = StructureConverter.JSON.fromJson(reader, Config.class);
        }
        var root = configFile.toAbsolutePath().getParent();
        Path partsDir = root.resolve(config.partsDir()).normalize();
        Path outputDir = root.resolve(config.outputDir()).normalize();
        return generatePool(partsDir, outputDir, config, registries);
    }

    static PoolResult generatePool(Path partsDir, Path outputDir, Config config,
                                   HolderLookup.Provider registries) throws IOException {
        if (Files.exists(outputDir)) {
            throw new IllegalArgumentException("出力先は未作成にしてください: " + outputDir);
        }
        var parts = ModularRuinParts.load(partsDir);
        parts.requireEssentials();

        String mapVersion = (config.mapVersion() == null || config.mapVersion().isBlank())
                ? "modular_pool" : config.mapVersion();
        String idPrefix = (config.idPrefix() == null || config.idPrefix().isBlank())
                ? "ashen_frontier_world:ruins/modular" : config.idPrefix();
        double defaultDamageProb = config.damageProbability() == null ? 0.18 : config.damageProbability();
        if (!Double.isFinite(defaultDamageProb) || defaultDamageProb < 0.0 || defaultDamageProb > 1.0) {
            throw new IllegalArgumentException("damageProbabilityは0..1です: " + defaultDamageProb);
        }
        int airMargin = config.maxExcavationAirAboveFloor() == null ? 3 : config.maxExcavationAirAboveFloor();
        if (airMargin < 0) {
            throw new IllegalArgumentException("maxExcavationAirAboveFloorは0以上です: " + airMargin);
        }
        int poolSize = config.poolSize() == null ? DEFAULT_POOL_SIZE : config.poolSize();
        if (poolSize <= 0) {
            throw new IllegalArgumentException("poolSizeは1以上です: " + poolSize);
        }
        var rights = config.rights() != null ? config.rights()
                : new FacilityManifest.Rights("Ashen Frontier", "modular-parts", "MIT", true, true, "", null, null);

        List<VariantSpec> specs = (config.variants() != null && !config.variants().isEmpty())
                ? config.variants()
                : defaultVariantSpecs(poolSize, defaultDamageProb);

        Files.createDirectories(outputDir.resolve("inputs"));
        var partUsage = new HashMap<String, Integer>();
        var entries = new ArrayList<PoolEntry>();
        var manifests = new ArrayList<FacilityManifest>();
        var reportRows = new JsonArray();
        long totalCells = 0L;
        long totalCompressed = 0L;

        for (var v : specs) {
            if (v.id() == null || !v.id().matches("[a-z0-9_-]+")) {
                throw new IllegalArgumentException("バリアントIDは英小文字・数字・_・-です: " + v.id());
            }
            if ((v.thetaXDeg() == null) != (v.thetaZDeg() == null)) {
                throw new IllegalArgumentException("thetaXDegとthetaZDegは両方指定または両方省略してください: " + v.id());
            }
            double dmgProb = v.damageProbability() != null ? v.damageProbability() : defaultDamageProb;
            var spec = new ModularRuinAssembler.Spec(v.id(), v.spansX(), v.spansZ(), v.floors(), dmgProb);
            var assembled = ModularRuinAssembler.assemble(parts, spec, partUsage);
            var tilt = (v.thetaXDeg() != null)
                    ? new ModularRuinTilter.TiltAngle(v.thetaXDeg(), v.thetaZDeg())
                    : ModularRuinTilter.selectTilt(v.id());
            if (tilt.totalDeg() > ModularRuinTilter.MAX_PRODUCTION_TILT_DEG + 1e-9) {
                throw new IllegalArgumentException("傾斜角は最大30°以内です: " + v.id() + " (" + tilt.totalDeg() + "°)");
            }
            var tilted = ModularRuinTilter.tilt(assembled, tilt, true);
            int maxExcavationY = tilted.entranceLocal() != null
                    ? tilted.entranceLocal().getY() + airMargin
                    : tilted.skirtDepth() + airMargin;
            var sparse = ModularRuinTilter.sparsifyUpperAir(tilted, maxExcavationY);

            var cells = ModularRuinTilter.orderedCells(sparse.cells());
            int airCount = 0;
            var allowed = new TreeSet<String>();
            for (var cell : cells) {
                if (cell.state().isAir()) airCount++;
                allowed.add(BuiltInRegistries.BLOCK.getKey(cell.state().getBlock()).toString());
            }

            Path rawNbt = outputDir.resolve("inputs/" + v.id() + ".nbt");
            NbtIo.writeCompressed(StructureConverter.templateTag(sparse.size(), cells), rawNbt);

            Path convertedDir = outputDir.resolve("converted/" + v.id());
            String fullId = idPrefix + "/" + v.id();
            var convConfig = new StructureConverter.Config("nbt", rawNbt.toAbsolutePath().toString(),
                    convertedDir.toAbsolutePath().toString(), "minecraft:overworld", null,
                    mapVersion, fullId, new int[]{0, 0, 0}, "NONE", "NONE",
                    rights, Map.of(), allowed, List.of(), List.of(), List.of());
            Path convConfigFile = outputDir.resolve("inputs/" + v.id() + ".json");
            Files.writeString(convConfigFile, StructureConverter.JSON.toJson(convConfig));
            var manifest = new StructureConverter(registries).convert(convConfigFile);
            manifests.add(manifest);

            long compressedBytes = 0L;
            for (var piece : manifest.pieces()) {
                var rl = ResourceLocation.parse(piece.template());
                Path piecePath = convertedDir.resolve("data/" + rl.getNamespace() + "/structure/" + rl.getPath() + ".nbt");
                compressedBytes += Files.size(piecePath);
            }

            totalCells += cells.size();
            totalCompressed += compressedBytes;
            var entry = new PoolEntry(v.id(), manifest, assembled.appearanceKey(), sparse.entranceLocal(),
                    sparse.size(), sparse.sourceOffset(), sparse.skirtDepth(), tilt, cells.size(), airCount, compressedBytes);
            entries.add(entry);

            var row = new JsonObject();
            row.addProperty("id", v.id());
            row.addProperty("facility_id", manifest.id());
            row.addProperty("spans_x", v.spansX());
            row.addProperty("spans_z", v.spansZ());
            row.addProperty("floors", v.floors());
            row.addProperty("theta_x_deg", tilt.thetaXDeg());
            row.addProperty("theta_z_deg", tilt.thetaZDeg());
            row.addProperty("appearance_key", assembled.appearanceKey());
            row.add("size_xyz", StructureConverter.JSON.toJsonTree(
                    new int[]{sparse.size().getX(), sparse.size().getY(), sparse.size().getZ()}));
            row.add("source_offset_xyz", StructureConverter.JSON.toJsonTree(
                    new int[]{sparse.sourceOffset().getX(), sparse.sourceOffset().getY(), sparse.sourceOffset().getZ()}));
            row.addProperty("skirt_depth", sparse.skirtDepth());
            if (sparse.entranceLocal() != null) {
                row.add("entrance_local_xyz", StructureConverter.JSON.toJsonTree(
                        new int[]{sparse.entranceLocal().getX(), sparse.entranceLocal().getY(), sparse.entranceLocal().getZ()}));
            }
            row.addProperty("pieces", manifest.pieces().size());
            row.addProperty("cells", cells.size());
            row.addProperty("air_cells", airCount);
            row.addProperty("compressed_bytes", compressedBytes);
            reportRows.add(row);
        }

        Files.writeString(outputDir.resolve("pool-manifests.json"), StructureConverter.JSON.toJson(manifests) + "\n");
        var report = new JsonObject();
        report.addProperty("pool_size", entries.size());
        report.addProperty("total_cells", totalCells);
        report.addProperty("total_compressed_bytes", totalCompressed);
        report.add("variants", reportRows);
        Files.writeString(outputDir.resolve("pool-report.json"), StructureConverter.JSON.toJson(report) + "\n");

        return new PoolResult(List.copyOf(entries), totalCells, totalCompressed);
    }

    static List<VariantSpec> defaultVariantSpecs(int poolSize, double damageProbability) {
        var specs = new ArrayList<VariantSpec>(poolSize);
        for (int i = 0; i < poolSize; i++) {
            String id = String.format(Locale.ROOT, "pool_%03d", i);
            int[] profile = SCALE_PROFILES[i % SCALE_PROFILES.length];
            int minF = profile[2], maxF = profile[3];
            int floors = minF + (int) Math.floor(ModularRuinParts.hashUnit(id, "floors") * (maxF - minF + 1));
            floors = Math.min(maxF, floors);
            specs.add(new VariantSpec(id, profile[0], profile[1], floors, null, null, damageProbability));
        }
        return specs;
    }

    /**
     * 半径96B以内の同一外観重複を回避しつつ、候補ID昇順＋採用回数減衰でプールから1棟と4方向回転を選ぶ。
     */
    static PlacementChoice selectForPlacement(List<PoolEntry> pool, String buildingId, int x, int z,
                                              List<PlacedSite> priorPlacements,
                                              Map<String, Integer> templateUsage) {
        if (pool.isEmpty()) throw new IllegalArgumentException("テンプレートプールが空です");
        var sorted = new ArrayList<>(pool);
        sorted.sort(Comparator.comparing(PoolEntry::id));

        long radiusSq = DEDUP_RADIUS * DEDUP_RADIUS;
        var eligible = new ArrayList<PoolEntry>();
        for (var entry : sorted) {
            boolean duplicateNearby = false;
            for (var prior : priorPlacements) {
                if (!prior.appearanceKey().equals(entry.appearanceKey())) continue;
                long dx = (long) x - prior.x();
                long dz = (long) z - prior.z();
                if (dx * dx + dz * dz <= radiusSq) {
                    duplicateNearby = true;
                    break;
                }
            }
            if (!duplicateNearby) eligible.add(entry);
        }

        if (eligible.isEmpty()) {
            // 全候補が96B以内にある小規模プールでは、直近同一外観までの最小距離が最大の候補へフォールバック
            long bestMinDist = -1L;
            for (var entry : sorted) {
                long minDist = Long.MAX_VALUE;
                for (var prior : priorPlacements) {
                    if (!prior.appearanceKey().equals(entry.appearanceKey())) continue;
                    long dx = (long) x - prior.x();
                    long dz = (long) z - prior.z();
                    minDist = Math.min(minDist, dx * dx + dz * dz);
                }
                if (minDist > bestMinDist) {
                    bestMinDist = minDist;
                    eligible.clear();
                    eligible.add(entry);
                } else if (minDist == bestMinDist) {
                    eligible.add(entry);
                }
            }
        }

        var chosen = ModularRuinParts.selectWeighted(eligible, PoolEntry::id, templateUsage, buildingId, "pool/select");
        if (templateUsage != null) templateUsage.merge(chosen.id(), 1, Integer::sum);
        var rotations = Rotation.values();
        int rotIdx = Math.min(rotations.length - 1,
                (int) Math.floor(ModularRuinParts.hashUnit(buildingId, "pool/rotation") * rotations.length));
        return new PlacementChoice(chosen, rotations[rotIdx]);
    }
}
