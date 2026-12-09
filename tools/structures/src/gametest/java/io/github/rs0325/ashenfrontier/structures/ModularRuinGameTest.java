package io.github.rs0325.ashenfrontier.structures;

import com.google.gson.Gson;
import io.github.rs0325.ashenfrontier.core.catalog.RuinPaneBlock;
import io.github.rs0325.ashenfrontier.world.AshenFrontierWorld;
import io.github.rs0325.ashenfrontier.world.structure.FacilityManifest;
import io.github.rs0325.ashenfrontier.world.structure.FacilityPlacement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static io.github.rs0325.ashenfrontier.structures.StructureGameTests.at;
import static io.github.rs0325.ashenfrontier.structures.StructureGameTests.bounded;
import static io.github.rs0325.ashenfrontier.structures.StructureGameTests.chunk;

@GameTestHolder(AshenFrontierWorld.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ModularRuinGameTest {

    @GameTest(template = "empty", templateNamespace = AshenFrontierWorld.MOD_ID, timeoutTicks = 1200)
    public static void modularTiltedBuildingPlacesDeterministicallyAcrossChunksAndPassesEntrance(GameTestHelper helper)
            throws Exception {
        Files.createDirectories(Path.of("build"));
        var dir = Files.createTempDirectory(Path.of("build"), "modular-ruin-gametest-");
        try {
        var partsRoot = dir.resolve("parts-root");
        writeMinimalParts(partsRoot);

        // 2x2スパン(31x31) x 10階(52B高) を 12°/6° 傾斜 → 48³分割で複数断片かつ複数チャンク跨ぎ
        var outDir = dir.resolve("pool");
        var config = new ModularRuinGenerator.Config(partsRoot.toString(), outDir.toString(),
                "modular_gametest", "ashen_frontier_world:modular_gametest", 1, 0.0, 2,
                new FacilityManifest.Rights("Ashen Frontier", "self", "MIT", true, true, "", null, null),
                List.of(new ModularRuinGenerator.VariantSpec("tilted_tower", 2, 2, 10, 12.0, 6.0, 0.0)));
        var pool = ModularRuinGenerator.generatePool(partsRoot, outDir, config, helper.getLevel().registryAccess());
        var entry = pool.entries().getFirst();
        var baseManifest = entry.manifest();
        helper.assertTrue(baseManifest.pieces().size() >= 2,
                "48B超の傾斜モジュラー棟は複数断片へ分割される: " + baseManifest.pieces().size());

        // 生成された断片NBTをサーバーのStructureManagerへ読み込み、期待セルを復元
        var expectedCells = new HashMap<BlockPos, BlockState>();
        for (var piece : baseManifest.pieces()) {
            var id = ResourceLocation.parse(piece.template());
            var nbtPath = outDir.resolve("converted/tilted_tower/data/" + id.getNamespace() + "/structure/" + id.getPath() + ".nbt");
            var model = StructureInput.vanilla(nbtPath);
            var offset = FacilityManifest.pos(piece.offset());
            for (var cell : model.cells()) {
                expectedCells.put(cell.pos().offset(offset), cell.state());
            }
            var template = helper.getLevel().getStructureManager().getOrCreate(id);
            template.load(BuiltInRegistries.BLOCK.asLookup(), NbtIo.readCompressed(nbtPath, NbtAccounter.unlimitedHeap()));
        }

        var origin = helper.absolutePos(new BlockPos(96, 2, 96));
        // 正順・逆順・複数回転での実チャンク生成と完全一致
        for (var rotation : List.of(Rotation.NONE, Rotation.CLOCKWISE_90)) {
            var manifest = at(baseManifest, origin, rotation, Mirror.NONE);
            var chunks = manifest.chunks().keySet().stream()
                    .map(k -> k.split(","))
                    .map(p -> new ChunkPos(Integer.parseInt(p[0]), Integer.parseInt(p[1])))
                    .toList();
            helper.assertTrue(chunks.size() >= 4, "複数チャンクを跨ぐ配置: " + chunks.size());

            // 初期盤面を金ブロックで初期化 → 正順配置
            for (var local : expectedCells.keySet()) {
                helper.getLevel().setBlock(manifest.transform(local), Blocks.GOLD_BLOCK.defaultBlockState(),
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
            var placementForward = new FacilityPlacement(List.of(manifest));
            for (var cpos : chunks) {
                placementForward.placeChunk(bounded(helper, cpos), chunk(helper, cpos));
            }
            var forwardSnap = captureWorld(helper, manifest, expectedCells);
            int crossBoundaryConnectedPanes = 0;
            for (var cell : expectedCells.entrySet()) {
                var worldPos = manifest.transform(cell.getKey());
                var expected = cell.getValue().rotate(rotation);
                helper.assertTrue(forwardSnap.get(worldPos).equals(expected),
                        "正順配置のブロック状態一致: " + cell.getKey());
                if (expected.getBlock() instanceof RuinPaneBlock) {
                    helper.assertFalse(expected.getValue(RuinPaneBlock.WATERLOGGED), "paneは非水没");
                    int lx = Math.floorMod(worldPos.getX(), 16);
                    int lz = Math.floorMod(worldPos.getZ(), 16);
                    if ((lx == 0 && expected.getValue(RuinPaneBlock.WEST))
                            || (lx == 15 && expected.getValue(RuinPaneBlock.EAST))
                            || (lz == 0 && expected.getValue(RuinPaneBlock.NORTH))
                            || (lz == 15 && expected.getValue(RuinPaneBlock.SOUTH))) {
                        crossBoundaryConnectedPanes++;
                    }
                }
            }
            helper.assertTrue(crossBoundaryConnectedPanes > 0,
                    "チャンク境界を跨いで接続する板ガラスが実在すること: " + crossBoundaryConnectedPanes);

            // 再初期化 → 逆順配置および別seed生成と完全一致（FacilityPlacementの決定性）
            for (var local : expectedCells.keySet()) {
                helper.getLevel().setBlock(manifest.transform(local), Blocks.GOLD_BLOCK.defaultBlockState(),
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
            var reversed = new ArrayList<>(chunks);
            Collections.reverse(reversed);
            var placementReverse = new FacilityPlacement(List.of(manifest));
            for (var cpos : reversed) {
                placementReverse.placeChunk(bounded(helper, cpos), chunk(helper, cpos));
            }
            helper.assertTrue(forwardSnap.equals(captureWorld(helper, manifest, expectedCells)),
                    "チャンク逆順配置でも全セル・板ガラス接続が一致");

            // 異なるワールドseedを模擬したプロキシ経由でも配置結果が一致すること
            for (var local : expectedCells.keySet()) {
                helper.getLevel().setBlock(manifest.transform(local), Blocks.GOLD_BLOCK.defaultBlockState(),
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
            var placementOtherSeed = new FacilityPlacement(List.of(manifest));
            for (var cpos : chunks) {
                var target = bounded(helper, cpos);
                var seeded = (WorldGenLevel) Proxy.newProxyInstance(
                        WorldGenLevel.class.getClassLoader(),
                        new Class<?>[]{WorldGenLevel.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("getSeed")) return 987654321L;
                            try { return method.invoke(target, args); }
                            catch (InvocationTargetException e) { throw e.getCause(); }
                        });
                placementOtherSeed.placeChunk(seeded, chunk(helper, cpos));
            }
            helper.assertTrue(forwardSnap.equals(captureWorld(helper, manifest, expectedCells)),
                    "異なるseedでも配置結果が完全一致");

            // 保存往復: manifest再読込＋改変後のChunkStatus.FEATURES再訪で改変が保持される
            var edited = manifest.transform(expectedCells.keySet().iterator().next());
            helper.getLevel().setBlock(edited, Blocks.DIAMOND_BLOCK.defaultBlockState(),
                    Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            var reloaded = new FacilityPlacement(List.of(
                    new Gson().fromJson(new Gson().toJson(manifest), FacilityManifest.class)));
            for (var cpos : reversed) {
                var completed = chunk(helper, cpos);
                completed.setPersistedStatus(ChunkStatus.FEATURES);
                reloaded.placeChunk(bounded(helper, cpos), completed);
            }
            helper.assertTrue(helper.getLevel().getBlockState(edited).is(Blocks.DIAMOND_BLOCK),
                    "保存済みFEATURESチャンク再訪で改変を保持");
        }

        // #190・#195 実衝突形状下での入口通行検査（2x2横傾斜・前後傾斜・1x1 M==1 + 負例）
        var parts = ModularRuinParts.load(partsRoot);
        var flat = ModularRuinTilter.ColumnHeights.flat(64);
        Function<BlockPos, BlockState> flatTerrain = p ->
                p.getY() <= 64 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
        ModularRuinTilter.Result lastClipped = null;
        BlockPos lastOrigin = null;
        for (var entryCase : List.of(
                new Object[]{2, 2, 8.0, 0.0},
                new Object[]{2, 2, 18.0, 12.0},
                new Object[]{1, 1, 0.0, 10.0})) {
            int sx = (int) entryCase[0], sz = (int) entryCase[1];
            double tx = (double) entryCase[2], tz = (double) entryCase[3];
            var upright = ModularRuinAssembler.assemble(parts,
                    new ModularRuinAssembler.Spec("entry_check_" + sx + "_" + (int) tx, sx, sz, 2, 0.0), new HashMap<>());
            var tiltedEntry = ModularRuinTilter.tilt(upright, new ModularRuinTilter.TiltAngle(tx, tz), true);
            int oy = ModularRuinTilter.alignedOriginY(tiltedEntry, 0, 0, Rotation.NONE, flat);
            var entryOrigin = new BlockPos(0, oy, 0);
            var clipped = ModularRuinTilter.clipToTerrain(tiltedEntry, entryOrigin, Rotation.NONE, flat);
            helper.assertTrue(ModularRuinTilter.isEntranceAccessible(clipped, entryOrigin, Rotation.NONE, flatTerrain),
                    "傾斜モジュラー棟の入口がRuinEntrance.accessibleを通過すること: " + sx + "x" + sz + " (" + tx + "," + tz + ")");
            lastClipped = clipped;
            lastOrigin = entryOrigin;
        }

        // 負例: 入口セルに #190 露出鉄筋または #195 板ガラスを置くと不通過になる
        for (String blockerId : List.of("ashen_frontier:exposed_rebar_mesh[facing=north]", "ashen_frontier:cracked_glass_pane")) {
            var blockedCells = new HashMap<>(lastClipped.cells());
            blockedCells.put(lastClipped.entranceLocal(),
                    new StructureInput.Cell(lastClipped.entranceLocal(), StructureInput.state(blockerId), null));
            var blocked = new ModularRuinTilter.Result(lastClipped.size(), lastClipped.sourceOffset(), blockedCells,
                    lastClipped.entranceLocal(), lastClipped.appliedTilt(), lastClipped.skirtDepth());
            helper.assertFalse(ModularRuinTilter.isEntranceAccessible(blocked, lastOrigin, Rotation.NONE, flatTerrain),
                    "入口封鎖を検出すること: " + blockerId);
        }

        helper.succeed();
        } finally {
            try (var paths = Files.walk(dir)) {
                for (var p : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
    }

    private static Map<BlockPos, BlockState> captureWorld(GameTestHelper helper, FacilityManifest manifest,
                                                          Map<BlockPos, BlockState> expectedCells) {
        var snap = new HashMap<BlockPos, BlockState>(expectedCells.size());
        for (var local : expectedCells.keySet()) {
            var worldPos = manifest.transform(local);
            snap.put(worldPos, helper.getLevel().getBlockState(worldPos));
        }
        return snap;
    }

    private static void writeMinimalParts(Path outRoot) throws Exception {
        var tmp = outRoot.resolve("_raw");
        Files.createDirectories(tmp);
        var floor = StructureInput.state("ashen_frontier:cracked_concrete");
        var pillar = StructureInput.state("ashen_frontier:weathered_concrete");
        var pane = StructureInput.state("ashen_frontier:cracked_glass_pane");
        var air = Blocks.AIR.defaultBlockState();

        var wallCells = new ArrayList<StructureInput.Cell>();
        var entryCells = new ArrayList<StructureInput.Cell>();
        for (int y = 0; y < 5; y++) for (int z = 0; z < 6; z++) for (int x = 0; x < 10; x++) {
            BlockState s = air;
            if (y == 0) s = floor;
            else if (z == 0 && y == 1) s = pillar;
            else if (x >= 5 && z >= 3) s = pillar;
            else if (x == 7 && (z == 1 || z == 2)) s = pillar;
            else if (x < 5 && z == 4) s = pane;
            wallCells.add(new StructureInput.Cell(new BlockPos(x, y, z), s, null));
            BlockState es = ((x == 1 || x == 2) && (y == 1 || y == 2)) ? air : s;
            entryCells.add(new StructureInput.Cell(new BlockPos(x, y, z), es, null));
        }
        var cornerCells = new ArrayList<StructureInput.Cell>();
        for (int y = 0; y < 5; y++) for (int z = 0; z < 13; z++) for (int x = 0; x < 8; x++) {
            BlockState s = air;
            if (y == 0) s = floor;
            else if ((z == 0 || x == 0) && y == 1) s = pillar;
            else if (x >= 3 && x <= 7 && z >= 3 && z <= 7) s = pillar;
            else if (x == 4 && z >= 8 && z <= 12) s = pane;
            cornerCells.add(new StructureInput.Cell(new BlockPos(x, y, z), s, null));
        }

        var wNbt = tmp.resolve("wall.nbt");
        NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(10, 5, 6), wallCells), wNbt);
        RuinSourceWriter.importBuildingNbt(wNbt, "north", "wall_gt", outRoot, "wall", "none");

        var eNbt = tmp.resolve("entry.nbt");
        NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(10, 5, 6), entryCells), eNbt);
        RuinSourceWriter.importBuildingNbt(eNbt, "north", "entry_gt", outRoot, "ground_entry", "none");

        var cNbt = tmp.resolve("corner.nbt");
        NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(8, 5, 13), cornerCells), cNbt);
        RuinSourceWriter.importBuildingNbt(cNbt, "north", "corner_gt", outRoot, "corner", "none");
    }
}
