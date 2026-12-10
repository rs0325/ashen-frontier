package io.github.rs0325.ashenfrontier.structures;

import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RuinPaneBlock;
import io.github.rs0325.ashenfrontier.core.catalog.RuinSteelFrameBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class ModularRuinSynthesisTest {

    @Test
    void assemblyCoordinatesHaveZeroOverlapZeroGapsAndFillInteriorAndRoof(@TempDir Path temp) throws Exception {
        var partsRoot = writeSyntheticParts(temp.resolve("parts-auto"), false, false);
        var parts = ModularRuinParts.load(partsRoot);

        int[][] spans = {{1, 1}, {1, 2}, {2, 2}, {2, 3}, {3, 3}};
        for (int[] sp : spans) {
            int m = sp[0], n = sp[1], floors = 3;
            var spec = new ModularRuinAssembler.Spec("b_" + m + "x" + n, m, n, floors, 0.0);
            var res = ModularRuinAssembler.assemble(parts, spec, new HashMap<>());

            int expectedW = 10 * m + 11;
            int expectedD = 10 * n + 11;
            int expectedH = 5 * floors + 2;
            assertEquals(new BlockPos(expectedW, expectedH, expectedD), res.size(), "size for " + m + "x" + n);
            assertEquals(expectedW * expectedH * expectedD, res.cells().size(), "full dense upright grid without gaps");
            assertNotNull(res.entranceLocal());

            // 各階の中央床 (X in [6..W-7], Z in [6..D-7], Y = 5k) が主床材で充填されている
            var floorState = StructureInput.state(res.primaryFloorBlock());
            var structureState = StructureInput.state(res.primaryStructureBlock());
            for (int f = 0; f < floors; f++) {
                int y0 = f * 5;
                for (int z = 6; z <= expectedD - 7; z++) {
                    for (int x = 6; x <= expectedW - 7; x++) {
                        assertEquals(floorState, res.cells().get(new BlockPos(x, y0, z)).state(),
                                "interior floor missing at " + x + "," + y0 + "," + z);
                        if (x >= 8 && x <= expectedW - 9 && z >= 8 && z <= expectedD - 9) {
                            assertTrue(res.cells().get(new BlockPos(x, y0 + 1, z)).state().isAir());
                        }
                    }
                }
            }
            // 自動屋上 (Y = 5F: 床スラブ、Y = 5F+1: 最外周パラペット1B)
            int yRoof = floors * 5;
            for (int z = 0; z < expectedD; z++) {
                for (int x = 0; x < expectedW; x++) {
                    assertEquals(floorState, res.cells().get(new BlockPos(x, yRoof, z)).state());
                    boolean edge = x == 0 || x == expectedW - 1 || z == 0 || z == expectedD - 1;
                    var topState = res.cells().get(new BlockPos(x, yRoof + 1, z)).state();
                    assertEquals(edge ? structureState : Blocks.AIR.defaultBlockState(), topState);
                }
            }
        }

        // roof_wall / roof_corner がある場合は優先使用される
        var partsWithRoofRoot = writeSyntheticParts(temp.resolve("parts-roof"), false, true);
        var partsWithRoof = ModularRuinParts.load(partsWithRoofRoot);
        var roofRes = ModularRuinAssembler.assemble(partsWithRoof,
                new ModularRuinAssembler.Spec("b_roof", 2, 2, 2, 0.0), new HashMap<>());
        assertTrue(roofRes.selectedParts().stream().anyMatch(p -> p.startsWith("roof_wall")));
        assertTrue(roofRes.selectedParts().stream().anyMatch(p -> p.startsWith("roof_corner")));
    }

    @Test
    void wangTileDamageMatchesEdgesAndFallsBackDeterministicallyWhenMissing(@TempDir Path temp) throws Exception {
        // 1. 単一隅破損パーツ (tl, tr, bl, br) のみを用意し、2隅同時破損は不足させる
        var partialRoot = writeSyntheticParts(temp.resolve("parts-wang"), true, false);
        var parts = ModularRuinParts.load(partialRoot);
        var spec = new ModularRuinAssembler.Spec("wang_building_01", 2, 2, 4, 0.55);
        var res1 = ModularRuinAssembler.assemble(parts, spec, new HashMap<>());
        var res2 = ModularRuinAssembler.assemble(parts, spec, new HashMap<>());

        // 決定的再現性
        assertEquals(res1.selectedParts(), res2.selectedParts());
        assertEquals(res1.appearanceKey(), res2.appearanceKey());

        // 接地最下端 (level 0) と自動屋上時の最上階上端 (level floors) はすべて 0 固定
        boolean[][] v = res1.damageVertices();
        int p = v[0].length;
        for (int u = 0; u < p; u++) {
            assertFalse(v[0][u], "ground level vertex must stay 0");
            assertFalse(v[spec.floors()][u], "top vertex must stay 0 with intact auto-roof");
        }
        // 実際に少なくとも1つは破損頂点が残り、共有頂点周りの隣接4スロットの破損マスクが縁一致していること
        var partByName = new HashMap<String, ModularRuinParts.Part>();
        for (var kind : List.of(RuinSourceWriter.PartKind.WALL, RuinSourceWriter.PartKind.CORNER,
                RuinSourceWriter.PartKind.GROUND_ENTRY)) {
            for (var part : parts.all(kind)) partByName.put(part.name(), part);
        }
        boolean anyActive = false;
        for (int level = 1; level < spec.floors(); level++) {
            for (int u = 0; u < p; u++) {
                if (!v[level][u]) continue;
                anyActive = true;
                int leftSlot = (u - 1 + p) % p;
                var ul = partByName.get(res1.selectedParts().get(level * p + leftSlot));
                var ur = partByName.get(res1.selectedParts().get(level * p + u));
                var ll = partByName.get(res1.selectedParts().get((level - 1) * p + leftSlot));
                var lr = partByName.get(res1.selectedParts().get((level - 1) * p + u));
                assertTrue(ul.damageMask().br(), "upper-left slot must have br=true at vertex (" + level + "," + u + ")");
                assertTrue(ur.damageMask().bl(), "upper-right slot must have bl=true at vertex (" + level + "," + u + ")");
                assertTrue(ll.damageMask().tr(), "lower-left slot must have tr=true at vertex (" + level + "," + u + ")");
                assertTrue(lr.damageMask().tl(), "lower-right slot must have tl=true at vertex (" + level + "," + u + ")");
            }
        }
        assertTrue(anyActive, "at least one valid Wang vertex should remain active");

        // 2. 破損パーツが一切ない場合でもエラーなく破損なしパーツへ決定的にフォールバック
        var noneOnlyRoot = writeSyntheticParts(temp.resolve("parts-none-only"), false, false);
        var noneOnly = ModularRuinParts.load(noneOnlyRoot);
        var fallbackRes = ModularRuinAssembler.assemble(noneOnly,
                new ModularRuinAssembler.Spec("wang_fallback", 2, 2, 3, 1.0), new HashMap<>());
        for (boolean[] row : fallbackRes.damageVertices()) {
            for (boolean flag : row) assertFalse(flag, "all vertices must fall back to 0 when damage parts missing");
        }
    }

    @Test
    void inverseMappingGuaranteesSixConnectedWatertightnessAtAllAngles(@TempDir Path temp) throws Exception {
        // 1ブロック厚の直立壁(Z=0)と床(Y=0)を持つ最小直立モデルで、10〜15° / 25〜30° / 境界大角度(60°/30°)の6連結穴ゼロを検証
        var cells = new HashMap<BlockPos, StructureInput.Cell>();
        var solid = Blocks.SMOOTH_STONE.defaultBlockState();
        var air = Blocks.AIR.defaultBlockState();
        int w = 15, h = 15, d = 15;
        for (int y = 0; y < h; y++) {
            for (int z = 0; z < d; z++) {
                for (int x = 0; x < w; x++) {
                    // 1ブロック厚の仕切り壁 (x == 7) と 1ブロック厚の床 (y == 7)
                    boolean barrier = (x == 7) || (y == 7);
                    var pos = new BlockPos(x, y, z);
                    cells.put(pos, new StructureInput.Cell(pos, barrier ? solid : air, null));
                }
            }
        }
        var assembled = new ModularRuinAssembler.Result(new BlockPos(w, h, d), cells,
                new BlockPos(1, 1, 0), "minecraft:smooth_stone", "minecraft:smooth_stone",
                "barrier_test", List.of(), new boolean[1][1]);

        var angles = List.of(
                new ModularRuinTilter.TiltAngle(12.0, 5.0),
                new ModularRuinTilter.TiltAngle(25.0, 15.0),
                new ModularRuinTilter.TiltAngle(60.0, 30.0)
        );
        for (var angle : angles) {
            var tilted = ModularRuinTilter.tilt(assembled, angle, false);
            var r = ModularRuinTilter.rotationMatrix(angle);
            // 直交行列チェック: R^T R = I
            for (int i = 0; i < 3; i++) {
                double[] e = {i == 0 ? 1 : 0, i == 1 ? 1 : 0, i == 2 ? 1 : 0};
                double[] rt = r.applyTranspose(e[0], e[1], e[2]);
                double[] back = r.apply(rt[0], rt[1], rt[2]);
                assertEquals(e[0], back[0], 1e-9);
                assertEquals(e[1], back[1], 1e-9);
                assertEquals(e[2], back[2], 1e-9);
            }

            // 象限 (x < 7, y < 7) の中心から 6近傍BFS で (x > 7, y > 7) 側へ通り抜けられないことを証明（貫通穴ゼロ）
            double px = w / 2.0, py = 0.5, pz = d / 2.0;
            double[] startF = r.apply(3.5 - px, 3.5 - py, 7.5 - pz);
            var start = new BlockPos(
                    (int) Math.floor(startF[0] + px) - tilted.sourceOffset().getX(),
                    (int) Math.floor(startF[1] + py) - tilted.sourceOffset().getY(),
                    (int) Math.floor(startF[2] + pz) - tilted.sourceOffset().getZ());
            assertTrue(tilted.cells().get(start).state().isAir(), "start must be air for " + angle);

            var visited = new HashSet<BlockPos>();
            var queue = new ArrayDeque<BlockPos>();
            visited.add(start);
            queue.add(start);
            while (!queue.isEmpty()) {
                var cur = queue.poll();
                // cur の逆写像先が仕切り越え (sx > 7 || sy > 7) になっていれば貫通穴あり
                double ox = cur.getX() + tilted.sourceOffset().getX() + 0.5;
                double oy = cur.getY() + tilted.sourceOffset().getY() + 0.5;
                double oz = cur.getZ() + tilted.sourceOffset().getZ() + 0.5;
                double[] inv = r.applyTranspose(ox - px, oy - py, oz - pz);
                int sx = (int) Math.floor(inv[0] + px);
                int sy = (int) Math.floor(inv[1] + py);
                assertTrue(sx < 7 && sy < 7, "6-connected leak detected across 1B barrier at angle " + angle);

                for (var dir : Direction.values()) {
                    var next = cur.relative(dir);
                    if (visited.contains(next)) continue;
                    var cell = tilted.cells().get(next);
                    if (cell != null && cell.state().isAir()) {
                        visited.add(next);
                        queue.add(next);
                    }
                }
            }
        }
    }

    @Test
    void orientationRoundingAndConnectionsHandleAllBlockTypes() {
        // 60° toward +X rotates +Y -> (+sin60, cos60, 0) ≈ (+0.866, 0.5, 0) -> EAST
        // and +X -> (cos60, -sin60, 0) ≈ (0.5, -0.866, 0) -> DOWN
        var r60x = ModularRuinTilter.rotationMatrix(new ModularRuinTilter.TiltAngle(60.0, 0.0));
        var r10x = ModularRuinTilter.rotationMatrix(new ModularRuinTilter.TiltAngle(10.0, 0.0));

        // 1. 6方向 RuinDirectionalBlock
        var dirUp = RelicContent.block("exposed_rebar_mesh").defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.UP);
        assertEquals(Direction.EAST, ModularRuinTilter.orientState(dirUp, r60x).getValue(BlockStateProperties.FACING));
        assertEquals(Direction.UP, ModularRuinTilter.orientState(dirUp, r10x).getValue(BlockStateProperties.FACING));

        // 2. 水平4方向 RuinBlock
        var horiz = RelicContent.block("spalled_reinforced_concrete").defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        assertEquals(Direction.EAST, ModularRuinTilter.orientState(horiz, r10x).getValue(BlockStateProperties.HORIZONTAL_FACING));

        // 3. 3軸 RuinBeamBlock
        var beamY = RelicContent.block("weathered_steel_beam").defaultBlockState()
                .setValue(BlockStateProperties.AXIS, Direction.Axis.Y);
        assertEquals(Direction.Axis.X, ModularRuinTilter.orientState(beamY, r60x).getValue(BlockStateProperties.AXIS));
        assertEquals(Direction.Axis.Y, ModularRuinTilter.orientState(beamY, r10x).getValue(BlockStateProperties.AXIS));

        // 4. 階段 (L字充実8姿勢 + 水没解除)
        var stairEastBottom = Blocks.STONE_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, Direction.EAST)
                .setValue(StairBlock.HALF, Half.BOTTOM)
                .setValue(StairBlock.WATERLOGGED, true);
        var tiltedStair = ModularRuinTilter.orientState(stairEastBottom, r10x);
        assertEquals(Direction.EAST, tiltedStair.getValue(StairBlock.FACING));
        assertEquals(Half.BOTTOM, tiltedStair.getValue(StairBlock.HALF));
        assertFalse(tiltedStair.getValue(StairBlock.WATERLOGGED));
        var r90x = ModularRuinTilter.rotationMatrix(new ModularRuinTilter.TiltAngle(90.0, 0.0));
        var rotatedStair = ModularRuinTilter.orientState(stairEastBottom, r90x);
        assertEquals(Direction.WEST, rotatedStair.getValue(StairBlock.FACING));
        assertEquals(Half.BOTTOM, rotatedStair.getValue(StairBlock.HALF));

        // 5. ハーフ (Y符号 + 水没解除)
        var slabBottom = Blocks.SMOOTH_STONE_SLAB.defaultBlockState()
                .setValue(SlabBlock.TYPE, SlabType.BOTTOM)
                .setValue(SlabBlock.WATERLOGGED, true);
        var tiltedSlab = ModularRuinTilter.orientState(slabBottom, r10x);
        assertEquals(SlabType.BOTTOM, tiltedSlab.getValue(SlabBlock.TYPE));
        assertFalse(tiltedSlab.getValue(SlabBlock.WATERLOGGED));
        var r180x = ModularRuinTilter.rotationMatrix(new ModularRuinTilter.TiltAngle(180.0, 0.0));
        assertEquals(SlabType.TOP, ModularRuinTilter.orientState(slabBottom, r180x).getValue(SlabBlock.TYPE));
        var slabDouble = Blocks.SMOOTH_STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE);
        assertEquals(SlabType.DOUBLE, ModularRuinTilter.orientState(slabDouble, r180x).getValue(SlabBlock.TYPE));

        // 5b. 新規木材階段・アスファルトハーフの30°傾斜丸め
        var r30x = ModularRuinTilter.rotationMatrix(new ModularRuinTilter.TiltAngle(30.0, 0.0));
        var timberStair = RelicContent.block("weathered_timber_stairs").defaultBlockState()
                .setValue(StairBlock.FACING, Direction.EAST)
                .setValue(StairBlock.HALF, Half.BOTTOM)
                .setValue(StairBlock.WATERLOGGED, true);
        var tiltedTimber = ModularRuinTilter.orientState(timberStair, r30x);
        assertEquals(Direction.EAST, tiltedTimber.getValue(StairBlock.FACING));
        assertEquals(Half.BOTTOM, tiltedTimber.getValue(StairBlock.HALF));
        assertFalse(tiltedTimber.getValue(StairBlock.WATERLOGGED));
        var asphaltSlab = RelicContent.block("intact_asphalt_slab").defaultBlockState()
                .setValue(SlabBlock.TYPE, SlabType.BOTTOM)
                .setValue(SlabBlock.WATERLOGGED, true);
        var tiltedAsphalt = ModularRuinTilter.orientState(asphaltSlab, r30x);
        assertEquals(SlabType.BOTTOM, tiltedAsphalt.getValue(SlabBlock.TYPE));
        assertFalse(tiltedAsphalt.getValue(SlabBlock.WATERLOGGED));

        // 5c. 立体欠損階段・ハーフの最大30°傾斜丸めと水没解除
        var spalledRcStair = RelicContent.block("spalled_reinforced_concrete_stairs").defaultBlockState()
                .setValue(StairBlock.FACING, Direction.EAST)
                .setValue(StairBlock.HALF, Half.BOTTOM)
                .setValue(StairBlock.WATERLOGGED, true);
        var tiltedSpalledRc = ModularRuinTilter.orientState(spalledRcStair, r30x);
        assertEquals(Direction.EAST, tiltedSpalledRc.getValue(StairBlock.FACING));
        assertEquals(Half.BOTTOM, tiltedSpalledRc.getValue(StairBlock.HALF));
        assertFalse(tiltedSpalledRc.getValue(StairBlock.WATERLOGGED));
        var severelyBrokenSlab = RelicContent.block("severely_broken_concrete_slab").defaultBlockState()
                .setValue(SlabBlock.TYPE, SlabType.TOP)
                .setValue(SlabBlock.WATERLOGGED, true);
        var tiltedBrokenSlab = ModularRuinTilter.orientState(severelyBrokenSlab, r30x);
        assertEquals(SlabType.TOP, tiltedBrokenSlab.getValue(SlabBlock.TYPE));
        assertFalse(tiltedBrokenSlab.getValue(SlabBlock.WATERLOGGED));
        var rottenTimberStair = RelicContent.block("rotten_timber_stairs").defaultBlockState()
                .setValue(StairBlock.FACING, Direction.NORTH)
                .setValue(StairBlock.HALF, Half.TOP)
                .setValue(StairBlock.WATERLOGGED, true);
        var tiltedRottenTimber = ModularRuinTilter.orientState(rottenTimberStair, r30x);
        assertEquals(Direction.NORTH, tiltedRottenTimber.getValue(StairBlock.FACING));
        assertEquals(Half.TOP, tiltedRottenTimber.getValue(StairBlock.HALF));
        assertFalse(tiltedRottenTimber.getValue(StairBlock.WATERLOGGED));

        // 6. 非ゼロ傾斜時の DoorBlock は AIR 化
        var door = Blocks.IRON_DOOR.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER);
        assertTrue(ModularRuinTilter.orientState(door, r10x).isAir());

        // 7. RuinPaneBlock と FenceBlock の四方接続解決
        var connCells = new HashMap<BlockPos, StructureInput.Cell>();
        var pane = RelicContent.block("cracked_glass_pane").defaultBlockState().setValue(RuinPaneBlock.WATERLOGGED, true);
        var fence = Blocks.OAK_FENCE.defaultBlockState().setValue(FenceBlock.WATERLOGGED, true);
        connCells.put(new BlockPos(0, 1, 0), new StructureInput.Cell(new BlockPos(0, 1, 0), pane, null));
        connCells.put(new BlockPos(1, 1, 0), new StructureInput.Cell(new BlockPos(1, 1, 0), pane, null));
        connCells.put(new BlockPos(3, 1, 0), new StructureInput.Cell(new BlockPos(3, 1, 0), fence, null));
        connCells.put(new BlockPos(4, 1, 0), new StructureInput.Cell(new BlockPos(4, 1, 0), fence, null));
        ModularRuinTilter.resolveConnections(connCells, 4);

        var p0 = connCells.get(new BlockPos(0, 1, 0)).state();
        assertTrue(p0.getValue(RuinPaneBlock.EAST));
        assertFalse(p0.getValue(RuinPaneBlock.WEST));
        assertFalse(p0.getValue(RuinPaneBlock.WATERLOGGED));
        var f0 = connCells.get(new BlockPos(3, 1, 0)).state();
        assertTrue(f0.getValue(FenceBlock.EAST));
        assertFalse(f0.getValue(FenceBlock.WATERLOGGED));
    }

    @Test
    void skirtClippingSparseAirAndFallbackWorkAsSpecified(@TempDir Path temp) throws Exception {
        var partsRoot = writeSyntheticParts(temp.resolve("parts-clip"), false, false);
        var parts = ModularRuinParts.load(partsRoot);
        var spec = new ModularRuinAssembler.Spec("clip_building", 2, 2, 3, 0.0);
        var assembled = ModularRuinAssembler.assemble(parts, spec, new HashMap<>());
        var tilt = new ModularRuinTilter.TiltAngle(20.0, 10.0);
        var tilted = ModularRuinTilter.tilt(assembled, tilt, true);

        int expectedSkirt = (int) Math.ceil(Math.max(31, 31) * Math.sin(Math.toRadians(tilt.totalDeg()))) + 3;
        assertEquals(expectedSkirt, tilted.skirtDepth());

        // 平坦地形 surfaceY = 64 でクリップ & 上空AIR疎化
        var flat64 = ModularRuinTilter.ColumnHeights.flat(64);
        int originY = ModularRuinTilter.alignedOriginY(tilted, 100, 200, Rotation.NONE, flat64);
        var origin = new BlockPos(100, originY, 200);
        var clipped = ModularRuinTilter.clipToTerrain(tilted, origin, Rotation.NONE, flat64);

        assertTrue(clipped.cells().size() < tilted.cells().size(), "clipping + sparse air must reduce cell count");
        for (var entry : clipped.cells().entrySet()) {
            int worldY = origin.getY() + entry.getKey().getY();
            assertTrue(worldY >= 62, "nothing below surfaceY - 2 (62): got " + worldY);
            if (entry.getValue().state().isAir()) {
                assertTrue(worldY <= 64, "no upper sky air above topY (64): got " + worldY);
            }
        }

        // 浮いた側の外周壁下に地表(surfaceY=64)まで連続して基礎スカートが接地し空中浮遊しないこと
        var r = ModularRuinTilter.rotationMatrix(tilt);
        double px = 31.0 / 2.0, py = 0.5, pz = 31.0 / 2.0;
        // +X/+Z へ傾くと北西角柱 (x=4, y=0, z=4) が最も浮く側になる
        double[] liftedCorner = r.apply(4.5 - px, 0.5 - py, 4.5 - pz);
        int liftedLocalX = (int) Math.floor(liftedCorner[0] + px) - tilted.sourceOffset().getX();
        int liftedLocalY = (int) Math.floor(liftedCorner[1] + py) - tilted.sourceOffset().getY();
        int liftedLocalZ = (int) Math.floor(liftedCorner[2] + pz) - tilted.sourceOffset().getZ();
        int liftedWorldY = origin.getY() + liftedLocalY;
        assertTrue(liftedWorldY > 64, "lifted NW corner should rise above ground before skirt check: " + liftedWorldY);
        for (int wy = 64; wy <= liftedWorldY; wy++) {
            var cell = clipped.cells().get(new BlockPos(liftedLocalX, wy - origin.getY(), liftedLocalZ));
            assertNotNull(cell, "foundation skirt must reach ground without floating gap at worldY=" + wy);
            assertFalse(cell.state().isAir(), "foundation skirt must be solid at worldY=" + wy);
        }

        // 離隔超過時のフォールバック: 2x2 + 25° を 25x25 敷地へ入れると適合するまで縮小・直立へフォールバック
        var tight = new ModularRuinTilter.SiteConstraint(25, 25, 40,
                new BlockPos(0, 0, 0), Rotation.NONE, flat64,
                p -> p.getY() <= 64 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        var outcome = ModularRuinTilter.assembleAndTiltWithFallback(parts,
                new ModularRuinAssembler.Spec("tight_site", 2, 2, 3, 0.0),
                new ModularRuinTilter.TiltAngle(25.0, 0.0), tight, new HashMap<>());
        assertTrue(outcome.satisfied(), "fallback should satisfy tight 25x25 site");
        assertEquals(1, outcome.spec().spansX());
        assertEquals(1, outcome.spec().spansZ());
        assertNotEquals("initial", outcome.fallbackReason());

        // 全候補不適合の極小敷地では satisfied=false を明示
        var impossible = new ModularRuinTilter.SiteConstraint(10, 10, 10,
                new BlockPos(0, 0, 0), Rotation.NONE, flat64,
                p -> p.getY() <= 64 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
        var failed = ModularRuinTilter.assembleAndTiltWithFallback(parts,
                new ModularRuinAssembler.Spec("impossible_site", 1, 1, 2, 0.0),
                new ModularRuinTilter.TiltAngle(15.0, 0.0), impossible, new HashMap<>());
        assertFalse(failed.satisfied(), "impossible site must report satisfied=false");

        // M == 1 かつ疎NBT（AIR省略）の ground_entry でも NE 角のガラス/縁石を上書きし入口通行できること
        var sparseRoot = writeSyntheticParts(temp.resolve("parts-sparse-m1"), false, false);
        var sparseEntryNbt = temp.resolve("sparse_entry.nbt");
        var sparseEntryCells = makeWall(true, null).stream().filter(c -> !c.state().isAir()).toList();
        NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(10, 5, 6), sparseEntryCells), sparseEntryNbt);
        RuinSourceWriter.importBuildingNbt(sparseEntryNbt, "north", "entry_sparse", sparseRoot, "ground_entry", "none");
        Files.delete(sparseRoot.resolve("parts/ground_entry/entry_base.nbt"));
        Files.delete(sparseRoot.resolve("parts/ground_entry/entry_base.json"));
        var sparseParts = ModularRuinParts.load(sparseRoot);
        var m1Assembled = ModularRuinAssembler.assemble(sparseParts,
                new ModularRuinAssembler.Spec("m1_sparse", 1, 1, 2, 0.0), new HashMap<>());
        var m1Tilted = ModularRuinTilter.tilt(m1Assembled, new ModularRuinTilter.TiltAngle(0.0, 10.0), true);
        int m1Oy = ModularRuinTilter.alignedOriginY(m1Tilted, 0, 0, Rotation.NONE, flat64);
        var m1Origin = new BlockPos(0, m1Oy, 0);
        var m1Clipped = ModularRuinTilter.clipToTerrain(m1Tilted, m1Origin, Rotation.NONE, flat64);
        assertTrue(ModularRuinTilter.isEntranceAccessible(m1Clipped, m1Origin, Rotation.NONE,
                        p -> p.getY() <= 64 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState()),
                "M==1 sparse ground_entry with pitch tilt must pass RuinEntrance.accessible");
    }

    @Test
    void poolSelectionDeduplicatesWithin96BlocksAndTiltDistributionStaysWithin30Deg(@TempDir Path temp) throws Exception {
        // 傾斜分布が最大30°以内に収まり、直立・各角度帯が生成されること
        int upright = 0, low = 0, mid = 0, high = 0;
        for (int i = 0; i < 400; i++) {
            var t = ModularRuinTilter.selectTilt("dist_building_" + i);
            double deg = t.totalDeg();
            assertTrue(deg <= 30.0 + 1e-9, "tilt must not exceed 30 deg: " + deg);
            if (t.isUpright()) upright++;
            else if (deg <= 12.01) low++;
            else if (deg <= 21.01) mid++;
            else high++;
        }
        assertTrue(upright > 100 && low > 50 && mid > 40 && high > 25,
                "distribution sanity: " + upright + "/" + low + "/" + mid + "/" + high);

        // プール生成 & StructureConverter 48³分割往復 & Config(0.0/0)保持 & 96B境界重複回避
        var partsRoot = writeSyntheticParts(temp.resolve("parts-pool"), true, false);
        var outDir = temp.resolve("pool-out");
        var cfg = new ModularRuinGenerator.Config(partsRoot.toString(), outDir.toString(),
                "test_pool", "ashen_frontier_world:ruins/modular_test", 4, 0.0, 0, null,
                List.of(
                        new ModularRuinGenerator.VariantSpec("v0", 1, 1, 2, 0.0, 0.0, null),
                        new ModularRuinGenerator.VariantSpec("v1", 2, 2, 2, 10.0, 5.0, 0.25),
                        new ModularRuinGenerator.VariantSpec("v2", 1, 2, 2, 0.0, 15.0, 0.25)
                ));
        var poolResult = ModularRuinGenerator.generatePool(partsRoot, outDir, cfg, null);
        assertEquals(3, poolResult.entries().size());
        assertTrue(poolResult.totalCompressedBytes() > 0);
        // damageProbability=0.0 が上書きされず v0 に破損パーツが選ばれていないこと
        assertFalse(poolResult.entries().getFirst().appearanceKey().contains("_dmg_"));
        assertNotNull(poolResult.entries().getFirst().sourceOffset());

        // 不正な VariantSpec（30°超・不正ID・片側null）を拒否
        assertThrows(IllegalArgumentException.class, () -> ModularRuinGenerator.generatePool(partsRoot,
                temp.resolve("pool-bad-angle"),
                new ModularRuinGenerator.Config(partsRoot.toString(), "x", "m", "ashen_frontier_world:r", 1, 0.0, 0, null,
                        List.of(new ModularRuinGenerator.VariantSpec("v_bad", 1, 1, 2, 25.0, 25.0, 0.0))), null));
        assertThrows(IllegalArgumentException.class, () -> ModularRuinGenerator.generatePool(partsRoot,
                temp.resolve("pool-bad-id"),
                new ModularRuinGenerator.Config(partsRoot.toString(), "x", "m", "ashen_frontier_world:r", 1, 0.0, 0, null,
                        List.of(new ModularRuinGenerator.VariantSpec("../bad", 1, 1, 2, 0.0, 0.0, 0.0))), null));
        assertThrows(IllegalArgumentException.class, () -> ModularRuinGenerator.generatePool(partsRoot,
                temp.resolve("pool-half-null"),
                new ModularRuinGenerator.Config(partsRoot.toString(), "x", "m", "ashen_frontier_world:r", 1, 0.0, 0, null,
                        List.of(new ModularRuinGenerator.VariantSpec("v_half", 1, 1, 2, 10.0, null, 0.0))), null));

        // 半径96B以内（ちょうど96Bを含む）の同一外観重複回避
        var usage = new HashMap<String, Integer>();
        var first = ModularRuinGenerator.selectForPlacement(poolResult.entries(), "site_A", 0, 0, List.of(), usage);
        var atExact96 = ModularRuinGenerator.selectForPlacement(poolResult.entries(), "site_A", 96, 0,
                List.of(new ModularRuinGenerator.PlacedSite(0, 0, first.entry().appearanceKey())), usage);
        assertNotEquals(first.entry().appearanceKey(), atExact96.entry().appearanceKey(),
                "must avoid duplicate appearance at exact radius 96B");
    }

    static Path writeSyntheticParts(Path outRoot, boolean withDamageVariants, boolean withRoofParts) throws Exception {
        var tmp = outRoot.resolve("_raw");
        Files.createDirectories(tmp);

        var wallNbt = tmp.resolve("wall_base.nbt");
        NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(10, 5, 6), makeWall(false, null)), wallNbt);
        RuinSourceWriter.importBuildingNbt(wallNbt, "north", "wall_base", outRoot, "wall", "none");

        var entryNbt = tmp.resolve("entry_base.nbt");
        NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(10, 5, 6), makeWall(true, null)), entryNbt);
        RuinSourceWriter.importBuildingNbt(entryNbt, "north", "entry_base", outRoot, "ground_entry", "none");

        var cornerNbt = tmp.resolve("corner_base.nbt");
        NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(8, 5, 13), makeCorner(5, null)), cornerNbt);
        RuinSourceWriter.importBuildingNbt(cornerNbt, "north", "corner_base", outRoot, "corner", "none");

        if (withDamageVariants) {
            for (String tag : List.of("tl", "tr", "bl", "br")) {
                var wNbt = tmp.resolve("wall_dmg_" + tag + ".nbt");
                NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(10, 5, 6), makeWall(false, tag)), wNbt);
                RuinSourceWriter.importBuildingNbt(wNbt, "north", "wall_dmg_" + tag, outRoot, "wall", tag);

                var cNbt = tmp.resolve("corner_dmg_" + tag + ".nbt");
                NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(8, 5, 13), makeCorner(5, tag)), cNbt);
                RuinSourceWriter.importBuildingNbt(cNbt, "north", "corner_dmg_" + tag, outRoot, "corner", tag);
            }
        }
        if (withRoofParts) {
            var rwNbt = tmp.resolve("roof_wall_01.nbt");
            NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(10, 2, 6), makeRoofWall()), rwNbt);
            RuinSourceWriter.importBuildingNbt(rwNbt, "north", "roof_wall_01", outRoot, "roof_wall", "none");

            var rcNbt = tmp.resolve("roof_corner_01.nbt");
            NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(8, 2, 13), makeCorner(2, null)), rcNbt);
            RuinSourceWriter.importBuildingNbt(rcNbt, "north", "roof_corner_01", outRoot, "roof_corner", "none");
        }
        return outRoot;
    }

    private static List<StructureInput.Cell> makeWall(boolean withEntry, String damageTag) {
        var cells = new ArrayList<StructureInput.Cell>();
        var floor = StructureInput.state("ashen_frontier:cracked_concrete");
        var pillar = StructureInput.state("ashen_frontier:weathered_concrete");
        var pane = StructureInput.state("ashen_frontier:cracked_glass_pane");
        var air = Blocks.AIR.defaultBlockState();
        for (int y = 0; y < 5; y++) for (int z = 0; z < 6; z++) for (int x = 0; x < 10; x++) {
            BlockState state = air;
            if (y == 0) state = floor;
            else if (z == 0 && y == 1) state = pillar;
            else if (x >= 5 && z >= 3) state = pillar;
            else if (x == 7 && (z == 1 || z == 2)) state = pillar;
            else if (x < 5 && z == 4) state = pane;
            if (withEntry && (x == 1 || x == 2) && (y == 1 || y == 2)) state = air;
            if (damageTag != null && inDamageCorner(x, y, 10, 5, damageTag)) state = air;
            cells.add(new StructureInput.Cell(new BlockPos(x, y, z), state, null));
        }
        return cells;
    }

    private static List<StructureInput.Cell> makeCorner(int height, String damageTag) {
        var cells = new ArrayList<StructureInput.Cell>();
        var floor = StructureInput.state("ashen_frontier:cracked_concrete");
        var pillar = StructureInput.state("ashen_frontier:weathered_concrete");
        var pane = StructureInput.state("ashen_frontier:cracked_glass_pane");
        var air = Blocks.AIR.defaultBlockState();
        for (int y = 0; y < height; y++) for (int z = 0; z < 13; z++) for (int x = 0; x < 8; x++) {
            BlockState state = air;
            if (y == 0) state = floor;
            else if ((z == 0 || x == 0) && y == 1) state = pillar;
            else if (height == 5 && x >= 3 && x <= 7 && z >= 3 && z <= 7) state = pillar;
            else if (height == 5 && x == 4 && z >= 8 && z <= 12) state = pane;
            if (damageTag != null && inDamageCorner(x, y, 8, height, damageTag)) state = air;
            cells.add(new StructureInput.Cell(new BlockPos(x, y, z), state, null));
        }
        return cells;
    }

    private static List<StructureInput.Cell> makeRoofWall() {
        var cells = new ArrayList<StructureInput.Cell>();
        var floor = StructureInput.state("ashen_frontier:cracked_concrete");
        var parapet = StructureInput.state("ashen_frontier:weathered_concrete");
        var air = Blocks.AIR.defaultBlockState();
        for (int y = 0; y < 2; y++) for (int z = 0; z < 6; z++) for (int x = 0; x < 10; x++) {
            cells.add(new StructureInput.Cell(new BlockPos(x, y, z), y == 0 ? floor : (z == 0 ? parapet : air), null));
        }
        return cells;
    }

    private static boolean inDamageCorner(int x, int y, int width, int height, String tag) {
        // 外(北)から見て左が +X (x >= width/2)、右が -X (x < width/2)
        boolean left = x >= width / 2;
        boolean top = y >= height / 2;
        return switch (tag) {
            case "tl" -> left && top;
            case "tr" -> !left && top;
            case "bl" -> left && !top;
            case "br" -> !left && !top;
            default -> false;
        };
    }

    @Test
    void tilterAndConverterResolveSteelFrameSixWayConnectionsAndClearWaterlogged(@TempDir Path temp) throws Exception {
        var mediumWaterlogged = StructureInput.state("ashen_frontier:intact_medium_steel_beam[waterlogged=true]");
        var smallWaterlogged = StructureInput.state("ashen_frontier:pitted_small_steel_beam[waterlogged=true]");
        var concrete = StructureInput.state("ashen_frontier:concrete_floor");
        var cells = new HashMap<BlockPos, StructureInput.Cell>();
        for (int y = 0; y < 5; y++) for (int z = 0; z < 5; z++) for (int x = 0; x < 5; x++) {
            var pos = new BlockPos(x, y, z);
            BlockState state = Blocks.AIR.defaultBlockState();
            if (y == 0) state = concrete;
            else if (x == 2 && z == 2 && y == 1) state = mediumWaterlogged;
            else if (x == 2 && z == 2 && y == 2) state = smallWaterlogged;
            else if (x == 3 && z == 2 && y == 1) state = smallWaterlogged;
            cells.put(pos, new StructureInput.Cell(pos, state, null));
        }
        var assembled = new ModularRuinAssembler.Result(new BlockPos(5, 5, 5), cells,
                new BlockPos(0, 1, 0), "ashen_frontier:concrete_floor", "ashen_frontier:concrete_floor",
                "steel_frame_test", List.of(), new boolean[1][1]);
        var upright = ModularRuinTilter.tilt(assembled, ModularRuinTilter.TiltAngle.UPRIGHT, false);
        var center = upright.cells().get(new BlockPos(2, 1, 2)).state();
        assertTrue(center.getBlock() instanceof RuinSteelFrameBlock);
        assertFalse(center.getValue(RuinSteelFrameBlock.WATERLOGGED));
        assertTrue(center.getValue(RuinSteelFrameBlock.DOWN), "床コンクリートへ下接続");
        assertTrue(center.getValue(RuinSteelFrameBlock.UP), "上の小鉄骨へ上接続");
        assertTrue(center.getValue(RuinSteelFrameBlock.EAST), "東の小鉄骨へ東接続");
        assertFalse(center.getValue(RuinSteelFrameBlock.WEST));
        assertFalse(center.getValue(RuinSteelFrameBlock.NORTH));
        assertFalse(center.getValue(RuinSteelFrameBlock.SOUTH));

        var tilted = ModularRuinTilter.tilt(assembled, new ModularRuinTilter.TiltAngle(20.0, 10.0), false);
        int frameCount = 0;
        for (var cell : tilted.cells().values()) {
            if (cell.state().getBlock() instanceof RuinSteelFrameBlock) {
                assertFalse(cell.state().getValue(RuinSteelFrameBlock.WATERLOGGED), "傾斜後のwaterlogged=false");
                frameCount++;
            }
        }
        assertTrue(frameCount > 0, "傾斜後も中小鉄骨が残る");

        // StructureConverter でも6方向接続解決と waterlogged=false が適用されること
        var inputNbt = temp.resolve("steel-frame-input.nbt");
        NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(5, 5, 5), new ArrayList<>(cells.values())), inputNbt);
        var config = new StructureConverter.Config("nbt", inputNbt.toAbsolutePath().toString(),
                temp.resolve("converted").toAbsolutePath().toString(), "minecraft:overworld", null,
                "test_v1", "ashen_frontier_world:test/steel_frame", new int[]{0, 0, 0}, "NONE", "NONE",
                new io.github.rs0325.ashenfrontier.world.structure.FacilityManifest.Rights(
                        "test", "test", "MIT", true, true, "", null, null),
                Map.of(),
                java.util.Set.of("minecraft:air", "ashen_frontier:concrete_floor",
                        "ashen_frontier:intact_medium_steel_beam", "ashen_frontier:pitted_small_steel_beam"),
                List.of(), List.of(), List.of());
        var configFile = temp.resolve("config.json");
        Files.writeString(configFile, StructureConverter.JSON.toJson(config));
        new StructureConverter(null).convert(configFile);
        var restored = StructureInput.vanilla(temp.resolve("converted/data/ashen_frontier_world/structure/test/steel_frame/0_0_0.nbt"));
        var byPos = new HashMap<BlockPos, BlockState>();
        restored.cells().forEach(c -> byPos.put(c.pos(), c.state()));
        var convertedCenter = byPos.get(new BlockPos(2, 1, 2));
        assertFalse(convertedCenter.getValue(RuinSteelFrameBlock.WATERLOGGED));
        assertTrue(convertedCenter.getValue(RuinSteelFrameBlock.DOWN));
        assertTrue(convertedCenter.getValue(RuinSteelFrameBlock.UP));
        assertTrue(convertedCenter.getValue(RuinSteelFrameBlock.EAST));
        assertFalse(convertedCenter.getValue(RuinSteelFrameBlock.WEST));
    }
}
