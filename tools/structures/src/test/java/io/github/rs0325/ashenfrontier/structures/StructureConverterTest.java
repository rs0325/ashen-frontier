package io.github.rs0325.ashenfrontier.structures;

import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.Bootstrap;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.github.rs0325.ashenfrontier.world.structure.FacilityManifest;
import io.github.rs0325.ashenfrontier.world.structure.FacilityPlacement;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Random;

class StructureConverterTest {
    @TempDir Path temp;
    private static Path fixture;

    @BeforeAll
    static void bootstrap() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        fixture = Path.of(System.getProperty("ashen_frontier.structureFixturesPath"));
    }

    @Test void earth003WoodInputUsesExistingNbtPipelineAndPreservesProtection() throws Exception {
        var configFile=fixture.getParent().resolve("natural-wood/convert.json");
        var config=JsonParser.parseString(Files.readString(configFile)).getAsJsonObject();
        var planFile=configFile.getParent().resolve("input.json");
        var plan=JsonParser.parseString(Files.readString(planFile)).getAsJsonObject();
        var index=planFile.getParent().resolve(plan.get("source_index").getAsString()).normalize();
        FacilityManifest source;
        try(var reader=Files.newBufferedReader(index)) {
            source=java.util.Arrays.stream(StructureConverter.JSON.fromJson(reader,FacilityManifest[].class))
                    .filter(m->m.id().equals(plan.get("facility").getAsString())).findFirst().orElseThrow();
        }
        int natural=0;
        var root=index.toAbsolutePath().getParent().getParent().getParent().getParent();
        try(var reader=Files.newBufferedReader(index)) {
            for(var facility:StructureConverter.JSON.fromJson(reader,FacilityManifest[].class))
                for(var piece:facility.pieces()) {
                    var id=ResourceLocation.parse(piece.template());
                    for(var cell:StructureInput.vanilla(root.resolve(id.getNamespace()+"/structure/"+id.getPath()+".nbt")).cells())
                        if(List.of("ashen_frontier:fallen_log","ashen_frontier:dead_tree").contains(BuiltInRegistries.BLOCK.getKey(cell.state().getBlock()).toString()))natural++;
                }
        }
        assertEquals(7,natural,"全索引の自然木材は初期7セルだけ。初期以外の置換漏れを許さない");
        var original=RegionInput.hash(index);
        var input=StructureInput.facility(index,source,plan);
        for(var row:plan.getAsJsonArray("gathering_access")) {
            var cell=row.getAsJsonObject();var xyz=cell.getAsJsonArray("xyz");
            var at=new BlockPos(xyz.get(0).getAsInt(),xyz.get(1).getAsInt(),xyz.get(2).getAsInt())
                    .subtract(FacilityManifest.pos(source.origin()));
            var actual=input.cells().stream().filter(c->c.pos().equals(at)).findFirst().orElseThrow();
            assertEquals(cell.get("block").getAsString(),BuiltInRegistries.BLOCK.getKey(actual.state().getBlock()).toString());
        }
        config.addProperty("input",planFile.toAbsolutePath().toString());
        config.addProperty("output",temp.resolve("wood-003").toString());
        var file=temp.resolve("convert.json");Files.writeString(file,config.toString());
        var converted=new StructureConverter(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)).convert(file);
        assertEquals(StructureConverter.JSON.toJson(source.origin()),StructureConverter.JSON.toJson(converted.origin()));
        assertEquals(StructureConverter.JSON.toJson(source.protectedPaths()),StructureConverter.JSON.toJson(converted.protectedPaths()));
        assertEquals(source.rotation(),converted.rotation());assertEquals(source.mirror(),converted.mirror());
        assertEquals("ashen_frontier:facilities/earth_003/spawn",converted.id());
        for(var piece:converted.pieces())assertFalse(source.pieces().stream().anyMatch(old->old.template().equals(piece.template())),"002のNBT資産名を003出力で使わない");
        int logs=0,old=0;
        for(var piece:converted.pieces()) {
            var id=ResourceLocation.parse(piece.template());
            var part=StructureInput.vanilla(temp.resolve("wood-003/data/"+id.getNamespace()+"/structure/"+id.getPath()+".nbt"));
            for(var cell:part.cells()) {
                if(cell.state().is(Blocks.OAK_LOG)) {
                    logs++;
                    assertTrue(cell.state().getValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS)!=net.minecraft.core.Direction.Axis.Y);
                }
                if(List.of("ashen_frontier:fallen_log","ashen_frontier:dead_tree").contains(BuiltInRegistries.BLOCK.getKey(cell.state().getBlock()).toString()))old++;
            }
        }
        assertEquals(7,logs);assertEquals(0,old);
        assertEquals(original,RegionInput.hash(index));
    }

    @Test void earth003ShelterInputMeetsHeadroomLiningAndAllRotations() throws Exception {
        var configFile = fixture.getParent().resolve("shelter/earth_003/convert.json");
        var config = JsonParser.parseString(Files.readString(configFile)).getAsJsonObject();
        var planFile = configFile.getParent().resolve("input.json");
        var plan = JsonParser.parseString(Files.readString(planFile)).getAsJsonObject();
        var index = planFile.getParent().resolve(plan.get("source_index").getAsString()).normalize();
        var originalHash = RegionInput.hash(index);
        FacilityManifest source;
        try (var reader = Files.newBufferedReader(index)) {
            source = java.util.Arrays.stream(StructureConverter.JSON.fromJson(reader, FacilityManifest[].class))
                    .filter(m -> m.id().equals(plan.get("facility").getAsString())).findFirst().orElseThrow();
        }
        var sb = plan.getAsJsonArray("shelter_bounds");
        var d5b = plan.getAsJsonArray("d5_connection_bounds");
        for (String key : List.of("replacements", "context_replacements")) {
            for (var row : plan.getAsJsonArray(key)) {
                var xyz = row.getAsJsonObject().getAsJsonArray("xyz");
                int x = xyz.get(0).getAsInt(), y = xyz.get(1).getAsInt(), z = xyz.get(2).getAsInt();
                assertTrue(x >= sb.get(0).getAsInt() && x <= sb.get(3).getAsInt()
                        && y >= sb.get(1).getAsInt() && y <= Math.min(sb.get(4).getAsInt(), 117)
                        && z >= sb.get(2).getAsInt() && z <= sb.get(5).getAsInt(),
                        "保護体積外のセル: " + x + "," + y + "," + z);
                if (z < -8212) {
                    assertTrue(x >= d5b.get(0).getAsInt() && x <= d5b.get(3).getAsInt()
                            && y >= d5b.get(1).getAsInt() && y <= d5b.get(4).getAsInt(),
                            "D5接続許可範囲外のセル: " + x + "," + y + "," + z);
                }
            }
        }
        config.addProperty("input", planFile.toAbsolutePath().toString());
        config.addProperty("output", temp.resolve("shelter-003").toString());
        var file = temp.resolve("shelter-convert.json");
        Files.writeString(file, config.toString());
        var converted = new StructureConverter(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)).convert(file);
        assertEquals(StructureConverter.JSON.toJson(source.origin()), StructureConverter.JSON.toJson(converted.origin()));
        assertEquals(StructureConverter.JSON.toJson(source.protectedPaths()), StructureConverter.JSON.toJson(converted.protectedPaths()));
        assertEquals(source.rotation(), converted.rotation());
        assertEquals(source.mirror(), converted.mirror());
        assertEquals("ashen_frontier:facilities/earth_003/spawn", converted.id());
        for (var piece : converted.pieces()) {
            assertFalse(source.pieces().stream().anyMatch(old -> old.template().equals(piece.template())),
                    "002のNBT資産名を003出力で使わない");
        }
        var origin = FacilityManifest.pos(converted.origin());
        var worldCells = new HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        for (var piece : converted.pieces()) {
            var id = ResourceLocation.parse(piece.template());
            var part = StructureInput.vanilla(temp.resolve("shelter-003/data/" + id.getNamespace() + "/structure/" + id.getPath() + ".nbt"));
            var offset = FacilityManifest.pos(piece.offset());
            for (var cell : part.cells()) {
                worldCells.put(origin.offset(offset).offset(cell.pos()), cell.state());
            }
        }
        var shelterJson = JsonParser.parseString(Files.readString(
                index.getParent().resolve("shelter.json"))).getAsJsonObject();
        var openings = new HashSet<BlockPos>();
        for (var entry : plan.getAsJsonArray("official_openings")) {
            var b = entry.getAsJsonObject().getAsJsonArray("bounds");
            for (int x = b.get(0).getAsInt(); x <= b.get(3).getAsInt(); x++)
                for (int y = b.get(1).getAsInt(); y <= b.get(4).getAsInt(); y++)
                    for (int z = b.get(2).getAsInt(); z <= b.get(5).getAsInt(); z++)
                        openings.add(new BlockPos(x, y, z));
        }
        // 全4回転で階段/踊り場・端の半段・灯り3B・全面内装を検証
        for (var rotation : net.minecraft.world.level.block.Rotation.values()) {
            var rotated = new HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>(worldCells.size() * 2);
            for (var entry : worldCells.entrySet()) {
                var rp = net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(
                        entry.getKey().subtract(origin), net.minecraft.world.level.block.Mirror.NONE, rotation, BlockPos.ZERO);
                rotated.put(rp, entry.getValue().rotate(rotation));
            }
            var rotatedOpenings = new HashSet<BlockPos>();
            for (var op : openings) {
                rotatedOpenings.add(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(
                        op.subtract(origin), net.minecraft.world.level.block.Mirror.NONE, rotation, BlockPos.ZERO));
            }
            assertNullOrEmpty(verifyRotatedShelter(rotated, rotatedOpenings, shelterJson, origin, rotation),
                    "回転 " + rotation + " のシェルター検査に失敗");
            if (rotation == net.minecraft.world.level.block.Rotation.NONE) {
                // 負例1: 天井を下げて頭上3B未満にした場合を拒否
                var lowCeil = new HashMap<>(rotated);
                lowCeil.put(new BlockPos(-6684, 86, -8206).subtract(origin), StructureInput.state("ashen_frontier:reinforced_concrete_floor"));
                assertFalse(verifyRotatedShelter(lowCeil, rotatedOpenings, shelterJson, origin, rotation).isEmpty(), "頭上3B未満の負例を拒否しません");
                // 負例2: 通過空間内にランタンを下げた場合を拒否
                var lowLamp = new HashMap<>(rotated);
                lowLamp.put(new BlockPos(-6683, 86, -8206).subtract(origin), StructureInput.state("minecraft:lantern[hanging=true]"));
                assertFalse(verifyRotatedShelter(lowLamp, rotatedOpenings, shelterJson, origin, rotation).isEmpty(), "通過空間内の灯り負例を拒否しません");
                // 負例3: 内装壁を1セル欠落させた場合を拒否
                var missingWall = new HashMap<>(rotated);
                missingWall.remove(new BlockPos(-6695, 86, -8204).subtract(origin));
                assertFalse(verifyRotatedShelter(missingWall, rotatedOpenings, shelterJson, origin, rotation).isEmpty(), "自然岩露出の負例を拒否しません");
                // 負例4: 気密扉が開状態(open=true)の場合を拒否
                var openDoor = new HashMap<>(rotated);
                var d0 = new BlockPos(-6689, 83, -8217).subtract(origin);
                openDoor.put(d0, openDoor.get(d0).setValue(DoorBlock.OPEN, true));
                openDoor.put(d0.above(), openDoor.get(d0.above()).setValue(DoorBlock.OPEN, true));
                assertFalse(verifyRotatedShelter(openDoor, rotatedOpenings, shelterJson, origin, rotation).isEmpty(), "開状態の気密扉負例を拒否しません");
                // 負例5: 素手開閉不可の扉(iron_door)の場合を拒否
                var ironDoor = new HashMap<>(rotated);
                ironDoor.put(d0, StructureInput.state("minecraft:iron_door[facing=north,half=lower,hinge=left,open=false,powered=false]"));
                ironDoor.put(d0.above(), StructureInput.state("minecraft:iron_door[facing=north,half=upper,hinge=left,open=false,powered=false]"));
                assertFalse(verifyRotatedShelter(ironDoor, rotatedOpenings, shelterJson, origin, rotation).isEmpty(), "素手開閉不可の扉負例を拒否しません");
                // 負例6: 扉上部の隙間が未閉塞(air)の場合を拒否
                var openLintel = new HashMap<>(rotated);
                openLintel.put(d0.above(2), StructureInput.state("minecraft:air"));
                assertFalse(verifyRotatedShelter(openLintel, rotatedOpenings, shelterJson, origin, rotation).isEmpty(), "扉上部未閉塞の負例を拒否しません");
                // 負例7: d5_exit以外の必須経路(shelter_to_stairs)へ閉状態の扉を混入させた場合を拒否
                var strayDoor = new HashMap<>(rotated);
                var s0 = new BlockPos(-6680, 84, -8203).subtract(origin);
                strayDoor.put(s0, StructureInput.state("ashen_frontier:corroded_steel_door[facing=west,half=lower,hinge=left,open=false,powered=false]"));
                strayDoor.put(s0.above(), StructureInput.state("ashen_frontier:corroded_steel_door[facing=west,half=upper,hinge=left,open=false,powered=false]"));
                assertFalse(verifyRotatedShelter(strayDoor, rotatedOpenings, shelterJson, origin, rotation).isEmpty(), "d5_exit以外への扉混入負例を拒否しません");
                // 負例8: 気密扉の左右枠の内装壁を欠落させた場合を拒否
                var missingDoorFrame = new HashMap<>(rotated);
                missingDoorFrame.remove(new BlockPos(-6690, 83, -8217).subtract(origin));
                assertFalse(verifyRotatedShelter(missingDoorFrame, rotatedOpenings, shelterJson, origin, rotation).isEmpty(), "気密扉枠の自然岩露出負例を拒否しません");
            }
        }
        // 回収可能材量の記録と実セル数の一致を確認
        var recorded = plan.getAsJsonObject("recoverable_interior_materials").getAsJsonObject("earth_003_blocks");
        var counts = new HashMap<String, Integer>();
        for (var entry : worldCells.entrySet()) {
            var p = entry.getKey();
            if (p.getX() < sb.get(0).getAsInt() || p.getX() > sb.get(3).getAsInt()
                    || p.getY() < sb.get(1).getAsInt() || p.getY() > Math.min(sb.get(4).getAsInt(), 117)
                    || p.getZ() < sb.get(2).getAsInt() || p.getZ() > sb.get(5).getAsInt()) continue;
            if (p.getY() >= 90 && p.getX() >= -6684) continue;
            String bid = BuiltInRegistries.BLOCK.getKey(entry.getValue().getBlock()).toString();
            if (recorded.has(bid)) counts.merge(bid, 1, Integer::sum);
        }
        for (var e : recorded.entrySet()) {
            assertEquals(e.getValue().getAsInt(), counts.getOrDefault(e.getKey(), 0), "回収材量記録が不一致: " + e.getKey());
        }
        assertEquals(originalHash, RegionInput.hash(index));
    }

    private static void assertNullOrEmpty(String error, String prefix) {
        assertTrue(error.isEmpty(), () -> prefix + ": " + error);
    }

    private static String verifyRotatedShelter(
            HashMap<BlockPos, net.minecraft.world.level.block.state.BlockState> rotated,
            HashSet<BlockPos> rotatedOpenings,
            JsonObject shelterJson,
            BlockPos origin,
            net.minecraft.world.level.block.Rotation rotation) {
        int lanterns = 0;
        for (var entry : rotated.entrySet()) {
            var pos = entry.getKey();
            var st = entry.getValue();
            if (st.is(Blocks.LANTERN)) {
                var above = rotated.get(pos.above());
                if (above == null || !above.isFaceSturdy(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, pos.above(), net.minecraft.core.Direction.DOWN))
                    return "灯りの天井支持なし: " + pos;
                int open = 0;
                for (var dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    var nb = rotated.get(pos.relative(dir));
                    if (nb != null && nb.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, pos.relative(dir)).isEmpty()) open++;
                }
                if (open < 2) return "灯りの側方空き不足: " + pos;
                lanterns++;
            }
        }
        if (lanterns < 20) return "シェルター照明数不足: " + lanterns;
        // d5_exit気密扉（2か所エアロック・閉状態・素手開閉可能・通路遮断FACING・両開き対向HINGE・上部フルブロック閉塞）の回転後検証
        var airlockDoors = new HashSet<BlockPos>();
        var airlockLintels = new HashSet<BlockPos>();
        var doorEntries = shelterJson.getAsJsonArray("d5_airlock_doors_xyz");
        if (doorEntries == null || doorEntries.size() != 4) return "d5_exit気密扉定義が2か所4枚構成ではない";
        var byZ = new java.util.TreeMap<Integer, java.util.List<BlockPos>>();
        for (var entry : doorEntries) {
            var p = entry.getAsJsonArray();
            var pos = new BlockPos(p.get(0).getAsInt(), p.get(1).getAsInt(), p.get(2).getAsInt());
            byZ.computeIfAbsent(pos.getZ(), k -> new java.util.ArrayList<>()).add(pos);
        }
        if (byZ.size() != 2) return "d5_exit気密扉が2か所エアロック構成ではない: " + byZ.keySet();
        var expectedAxis = rotation.rotate(net.minecraft.core.Direction.NORTH).getAxis();
        for (var group : byZ.values()) {
            group.sort(java.util.Comparator.comparingInt(BlockPos::getX));
            if (group.size() != 2 || group.get(1).getX() != group.get(0).getX() + 1 || group.get(1).getY() != group.get(0).getY()) {
                return "d5_exit気密扉が2B幅の両開き対になっていない: " + group;
            }
            net.minecraft.core.Direction pairFacing = null;
            net.minecraft.world.level.block.state.properties.DoorHingeSide firstHinge = null;
            for (int i = 0; i < group.size(); i++) {
                var worldLower = group.get(i);
                var lowerPos = net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(
                        worldLower.subtract(origin), net.minecraft.world.level.block.Mirror.NONE, rotation, BlockPos.ZERO);
                var upperPos = lowerPos.above();
                var lintelPos = lowerPos.above(2);
                var lower = rotated.get(lowerPos);
                var upper = rotated.get(upperPos);
                var lintel = rotated.get(lintelPos);
                if (lower == null || !(lower.getBlock() instanceof DoorBlock door) || !door.type().canOpenByHand()
                        || lower.getValue(DoorBlock.OPEN) || lower.getValue(DoorBlock.HALF) != DoubleBlockHalf.LOWER) {
                    return "d5_exit気密扉の下段が不正: " + lowerPos + " " + lower;
                }
                var facing = lower.getValue(DoorBlock.FACING);
                if (facing.getAxis() != expectedAxis) {
                    return "d5_exit気密扉のFACINGが通路を塞ぐ向きではない: " + lowerPos + " facing=" + facing;
                }
                var hinge = lower.getValue(DoorBlock.HINGE);
                if (i == 0) {
                    pairFacing = facing;
                    firstHinge = hinge;
                } else if (facing != pairFacing || hinge == firstHinge) {
                    return "d5_exit気密扉が同一FACINGの対向HINGE(両開き)ではない: " + group;
                }
                if (upper == null || upper.getBlock() != lower.getBlock()
                        || upper.getValue(DoorBlock.OPEN) || upper.getValue(DoorBlock.HALF) != DoubleBlockHalf.UPPER
                        || upper.getValue(DoorBlock.FACING) != facing
                        || upper.getValue(DoorBlock.HINGE) != hinge) {
                    return "d5_exit気密扉の上段が不正: " + upperPos + " " + upper;
                }
                if (lintel == null || !lintel.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, lintelPos)) {
                    return "d5_exit気密扉の上部隙間がフルブロックで閉塞されていない: " + lintelPos + " " + lintel;
                }
                airlockDoors.add(lowerPos);
                airlockDoors.add(upperPos);
                airlockLintels.add(lintelPos);
            }
        }
        // 経路の3B頭上と支持（全4回転、d5_exit気密扉は素手開閉可能・頭上2.0B例外）
        for (var route : shelterJson.getAsJsonObject("routes_x_z_support_y").entrySet()) {
            boolean isD5Exit = route.getKey().equals("d5_exit");
            for (var row : route.getValue().getAsJsonArray()) {
                var pt = row.getAsJsonArray();
                int rx = pt.get(0).getAsInt(), rz = pt.get(1).getAsInt();
                double h = pt.get(2).getAsDouble();
                var c0 = net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(
                        new BlockPos(rx, 0, rz).subtract(origin), net.minecraft.world.level.block.Mirror.NONE, rotation, BlockPos.ZERO);
                var c1 = net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(
                        new BlockPos(rx + 1, 0, rz + 1).subtract(origin), net.minecraft.world.level.block.Mirror.NONE, rotation, BlockPos.ZERO);
                int minX = Math.min(c0.getX(), c1.getX()), minZ = Math.min(c0.getZ(), c1.getZ());
                double nominal = h + 1.0 - origin.getY();
                for (double dx : new double[]{0.3, 1.0, 1.7}) {
                    for (double dz : new double[]{0.3, 1.0, 1.7}) {
                        double px = minX + dx, pz = minZ + dz;
                        double sup = Double.NEGATIVE_INFINITY;
                        for (int bx = (int) Math.floor(px - 0.2999); bx <= Math.floor(px + 0.2999); bx++)
                            for (int bz = (int) Math.floor(pz - 0.2999); bz <= Math.floor(pz + 0.2999); bz++)
                                for (int by = (int) Math.floor(nominal) - 2; by <= Math.floor(nominal); by++) {
                                    var bp = new BlockPos(bx, by, bz);
                                    var st = rotated.get(bp);
                                    if (st == null) continue;
                                    for (var box : st.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, bp).toAabbs()) {
                                        double top = by + box.maxY;
                                        if (Math.abs(top - nominal) <= 0.5001 && bx + box.minX < px + 0.2999 && bx + box.maxX > px - 0.2999
                                                && bz + box.minZ < pz + 0.2999 && bz + box.maxZ > pz - 0.2999) {
                                            sup = Math.max(sup, top);
                                        }
                                    }
                                }
                        if (!Double.isFinite(sup)) return "支持なし: " + route.getKey() + " " + rx + "," + h + "," + rz;
                        var body = new net.minecraft.world.phys.AABB(px - 0.2999, sup + 1e-5, pz - 0.2999, px + 0.2999, sup + 3.0 - 1e-5, pz + 0.2999);
                        for (int bx = (int) Math.floor(body.minX); bx <= Math.floor(body.maxX); bx++)
                            for (int bz = (int) Math.floor(body.minZ); bz <= Math.floor(body.maxZ); bz++)
                                for (int by = (int) Math.floor(body.minY); by <= Math.floor(body.maxY); by++) {
                                    var bp = new BlockPos(bx, by, bz);
                                    var st = rotated.get(bp);
                                    if (st == null) return "頭上3B空間に未内装地形: " + route.getKey() + " " + bp;
                                    if (isD5Exit && airlockDoors.contains(bp) && st.getBlock() instanceof DoorBlock door && door.type().canOpenByHand()) continue;
                                    if (isD5Exit && airlockLintels.contains(bp) && by >= sup + 2.0 - 1e-5) continue;
                                    for (var box : st.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, bp).toAabbs()) {
                                        if (box.move(bx, by, bz).intersects(body)) {
                                            return "頭上3B未満(" + st + "): " + route.getKey() + " " + bp + " sup=" + sup;
                                        }
                                    }
                                }
                    }
                }
            }
        }
        // 全面内装チェック: シェルター内部のair・扉(noOcclusion)セルの6近傍に未定義（自然岩）がないこと
        for (var entry : rotated.entrySet()) {
            if (!entry.getValue().isAir() && !(entry.getValue().getBlock() instanceof DoorBlock)) continue;
            var local = entry.getKey();
            var origWorld = net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.transform(
                    local, net.minecraft.world.level.block.Mirror.NONE, rotation.getRotated(
                            rotation == net.minecraft.world.level.block.Rotation.CLOCKWISE_90 ? net.minecraft.world.level.block.Rotation.CLOCKWISE_180
                            : rotation == net.minecraft.world.level.block.Rotation.COUNTERCLOCKWISE_90 ? net.minecraft.world.level.block.Rotation.CLOCKWISE_180
                            : net.minecraft.world.level.block.Rotation.NONE), BlockPos.ZERO).offset(origin);
            if (origWorld.getX() < -6695 || origWorld.getX() > -6668 || origWorld.getZ() < -8229 || origWorld.getZ() > -8191) continue;
            if (origWorld.getY() >= 90 && origWorld.getX() >= -6684) continue;
            for (var dir : net.minecraft.core.Direction.values()) {
                var nb = local.relative(dir);
                if (!rotated.containsKey(nb) && !rotatedOpenings.contains(nb)) {
                    return "内装抜け(自然岩露出): " + nb + " from " + local;
                }
            }
        }
        return "";
    }

    @Test void allAdaptersAgreeAndKeepOffset() throws Exception {
        var nbt = StructureInput.vanilla(fixture.resolve("boundary.nbt"));
        var schem = StructureInput.sponge(fixture.resolve("boundary.schem"));
        var mca = RegionInput.read(fixture.resolve("region"), temp, new int[]{-49,-16,-1,15,33,3}, "minecraft:overworld");
        assertEquals(FixtureWriter.SIZE, nbt.size());
        assertEquals(FixtureWriter.OFFSET, schem.offset());
        assertEquals(FixtureWriter.OFFSET, mca.input().offset());
        assertSameCells(nbt, schem);
        assertSameCells(nbt, mca.input());
        assertFalse(mca.hashes().isEmpty());
        for (var entry : mca.hashes().entrySet()) assertEquals(entry.getValue(), RegionInput.hash(fixture.resolve("region").resolve(entry.getKey())));
    }

    private static void assertSameCells(StructureInput left, StructureInput right) {
        var a = new HashSet<>(normalized(left));
        var b = new HashSet<>(normalized(right));
        var missing = new HashSet<>(a); missing.removeAll(b);
        var extra = new HashSet<>(b); extra.removeAll(a);
        assertTrue(missing.isEmpty() && extra.isEmpty(), () -> "不足: " + missing.stream().limit(3).toList() + " 余分: " + extra.stream().limit(3).toList());
    }

    private static List<String> normalized(StructureInput input) {
        return input.cells().stream().map(c -> c.pos().subtract(input.offset()).toShortString() + ":" + c.state()
                + ":" + (c.nbt() == null ? "" : withoutCoordinates(c.nbt()))).sorted().toList();
    }

    private static CompoundTag withoutCoordinates(CompoundTag tag) {
        var copy = tag.copy(); copy.remove("x"); copy.remove("y"); copy.remove("z"); return copy;
    }

    @Test void unsupportedVersionsAndUnknownBlocksAreRejected() throws Exception {
        var root = NbtIo.readCompressed(fixture.resolve("boundary.schem"), NbtAccounter.unlimitedHeap());
        for (int version : new int[]{0, 1, 2, 4, 999}) {
            root.getCompound("Schematic").putInt("Version", version);
            var file = temp.resolve("v" + version + ".schem"); NbtIo.writeCompressed(root, file);
            assertTrue(assertThrows(IllegalArgumentException.class, () -> StructureInput.sponge(file)).getMessage().contains("WorldEdit"));
        }
        var nbt = NbtIo.readCompressed(fixture.resolve("boundary.nbt"), NbtAccounter.unlimitedHeap());
        nbt.putInt("DataVersion", 9999); var file = temp.resolve("future.nbt"); NbtIo.writeCompressed(nbt, file);
        assertThrows(IllegalArgumentException.class, () -> StructureInput.vanilla(file));
        assertThrows(IllegalArgumentException.class, () -> StructureInput.state("unknown:not_registered"));
        assertThrows(IllegalArgumentException.class, () -> StructureInput.state("minecraft:oak_door[facing=up]"));
    }

    @Test void malformedVarintsAndMissingChunksAreRejected() throws Exception {
        var root = NbtIo.readCompressed(fixture.resolve("boundary.schem"), NbtAccounter.unlimitedHeap());
        root.getCompound("Schematic").getCompound("Blocks").putByteArray("Data", new byte[]{(byte)128});
        var file = temp.resolve("short.schem"); NbtIo.writeCompressed(root, file);
        assertThrows(IllegalArgumentException.class, () -> StructureInput.sponge(file));
        assertThrows(IllegalArgumentException.class, () -> RegionInput.read(fixture.resolve("region"), temp,
                new int[]{-80,-16,-1,15,33,3}, "minecraft:overworld"));
        assertThrows(IllegalArgumentException.class, () -> RegionInput.read(fixture.resolve("region"), temp,
                new int[]{-1024,-16,-1,15,33,3}, "minecraft:overworld"));
    }

    @Test void multiByteVarintAndNegativeOffset() throws Exception {
        var root = NbtIo.readCompressed(fixture.resolve("boundary.schem"), NbtAccounter.unlimitedHeap());
        var tag = root.getCompound("Schematic");
        tag.putShort("Width", (short)1); tag.putShort("Height", (short)1); tag.putShort("Length", (short)1);
        var palette = new CompoundTag(); palette.putInt("minecraft:stone", 300);
        var blocks = tag.getCompound("Blocks"); blocks.put("Palette", palette);
        blocks.putByteArray("Data", new byte[]{(byte)0xac, 2}); blocks.put("BlockEntities", new ListTag());
        var file = temp.resolve("varint.schem"); NbtIo.writeCompressed(root, file);
        var input = StructureInput.sponge(file);
        assertEquals(FixtureWriter.OFFSET, input.cells().getFirst().pos());
        assertTrue(input.cells().getFirst().state().is(Blocks.STONE));
    }

    @Test void externalChunkIsReadFromCopy() throws Exception {
        var regions = temp.resolve("original-region"); Files.createDirectory(regions);
        try (var files = Files.list(fixture.resolve("region"))) {
            for (var file : files.toList()) Files.copy(file, regions.resolve(file.getFileName()));
        }
        var pos = new ChunkPos(-4,-1);
        var info = new RegionStorageInfo("test", Level.OVERWORLD, "chunk");
        try (var region = new RegionFile(info, regions.resolve("r.-1.-1.mca"), regions, false)) {
            CompoundTag tag;
            try (var stream = region.getChunkDataInputStream(pos)) { tag = NbtIo.read(stream); }
            byte[] padding = new byte[2 * 1024 * 1024]; new Random(58).nextBytes(padding); tag.putByteArray("fixture_padding", padding);
            try (var stream = region.getChunkDataOutputStream(pos)) { NbtIo.write(tag, stream); }
        }
        var external = regions.resolve("c.-4.-1.mcc"); assertTrue(Files.isRegularFile(external));
        String before = RegionInput.hash(external);
        var result = RegionInput.read(regions, temp, new int[]{-49,-16,-1,-49,-16,-1}, "minecraft:overworld");
        assertEquals(1, result.input().cells().size());
        assertEquals(before, RegionInput.hash(external));
        assertEquals(before, result.hashes().get("c.-4.-1.mcc"));
    }

    @Test void incompleteDoorAndDamagedIndexAreRejected() throws Exception {
        var converter = new StructureConverter(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        var file = config("nbt", temp.resolve("incomplete").toString());
        var cells = FixtureWriter.cells().stream().filter(c -> !c.pos().equals(new BlockPos(47,48,1))).toList();
        var input = temp.resolve("missing-door.nbt"); NbtIo.writeCompressed(StructureConverter.templateTag(FixtureWriter.SIZE, cells), input);
        var config = JsonParser.parseString(Files.readString(file)).getAsJsonObject(); config.addProperty("input", input.toString()); Files.writeString(file, config.toString());
        assertThrows(IllegalArgumentException.class, () -> converter.convert(file));
        var manifest = converter.convert(config("nbt", temp.resolve("valid").toString()));
        var json = JsonParser.parseString(StructureConverter.JSON.toJson(manifest)).getAsJsonObject();
        json.add("chunks", new JsonObject());
        var bad = StructureConverter.JSON.fromJson(json, FacilityManifest.class);
        assertThrows(IllegalArgumentException.class, bad::validate);
        assertThrows(IllegalArgumentException.class, () -> new FacilityPlacement(List.of(manifest, manifest)));
    }

    @Test void doubleChestsRequireReciprocalPartners() throws Exception {
        var converter = new StructureConverter(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        String[][] cases = {{"left", "single"}, {"single", "right"}, {"left", "left"}, {"single", "left"},
                {"right", "single"}, {"left", "right", "east"}, {"left", "right"}, {"single", "single"}};
        for (int i = 0; i < cases.length; i++) {
            var types = cases[i];
            var cells = FixtureWriter.cells().stream().map(cell -> {
                int index = cell.pos().getX() - 47;
                if (index < 0 || index > 1 || cell.pos().getY() != 1 || cell.pos().getZ() != 3) return cell;
                String facing = index == 1 && types.length == 3 ? types[2] : "north";
                return new StructureInput.Cell(cell.pos(), StructureInput.state("minecraft:chest[facing=" + facing + ",type=" + types[index] + "]"), cell.nbt());
            }).toList();
            var input = temp.resolve("chests-" + i + ".nbt");
            NbtIo.writeCompressed(StructureConverter.templateTag(FixtureWriter.SIZE, cells), input);
            var file = config("nbt", temp.resolve("chests-" + i).toString());
            var json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            json.addProperty("input", input.toString()); Files.writeString(file, json.toString());
            if (i < 6) assertThrows(IllegalArgumentException.class, () -> converter.convert(file), String.join("/", types));
            else converter.convert(file).validate();
        }
    }

    @Test void decayRejectsMultipartBlocksOnBothSides() throws Exception {
        var converter = new StructureConverter(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        var valid = converter.convert(config("nbt", temp.resolve("valid-decay").toString()));
        for (String block : List.of("minecraft:oak_door", "minecraft:red_bed", "minecraft:tall_grass", "minecraft:sunflower", "minecraft:chest")) {
            for (String side : List.of("input", "output")) {
                var file = config("nbt", temp.resolve("invalid-decay").toString());
                var json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                json.getAsJsonArray("allowed").add(block);
                json.getAsJsonArray("decay").get(0).getAsJsonObject().addProperty(side, block);
                Files.writeString(file, json.toString());
                assertTrue(assertThrows(IllegalArgumentException.class, () -> converter.convert(file)).getMessage().contains("単一"));
                var manifestJson = JsonParser.parseString(StructureConverter.JSON.toJson(valid)).getAsJsonObject();
                manifestJson.getAsJsonArray("decay").get(0).getAsJsonObject().addProperty(side, block);
                var manifest = StructureConverter.JSON.fromJson(manifestJson, FacilityManifest.class);
                assertThrows(IllegalArgumentException.class, () -> new FacilityPlacement(List.of(manifest)));
            }
        }
    }

    @Test void lootMustUseBuildingTablesIncludingGuaranteed() throws Exception {
        var converter = new StructureConverter(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        for (String table : List.of("ashen_frontier:chests/fixture", "minecraft:buildings/temperate/fixture",
                "ashen_frontier:buildings/temperate", "ashen_frontier:buildings/../fixture")) {
            var file = config("nbt", temp.resolve("invalid-loot").toString());
            var json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            json.getAsJsonArray("loot").get(0).getAsJsonObject().addProperty("table", table);
            Files.writeString(file, json.toString());
            assertThrows(IllegalArgumentException.class, () -> converter.convert(file), table);
        }
        for (String region : List.of("temperate", "guaranteed")) {
            var file = config("nbt", temp.resolve(region).toString());
            var json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            String table = "ashen_frontier:buildings/" + region + "/fixture";
            json.getAsJsonArray("loot").get(0).getAsJsonObject().addProperty("table", table);
            Files.writeString(file, json.toString());
            var manifest = converter.convert(file);
            assertEquals(table, manifest.loot().getFirst().table());
        }
    }

    private Path config(String format, String output) throws Exception {
        var config = JsonParser.parseString(Files.readString(fixture.resolve("convert.json"))).getAsJsonObject();
        config.addProperty("format", format);
        config.addProperty("input", fixture.resolve(format.equals("nbt") ? "boundary.nbt" : format.equals("mca") ? "region" : "boundary.schem").toString());
        config.addProperty("output", output);
        // 単体テストはバニラ登録のみで実行し、coreへの置換はGameTestでも照合する。
        config.getAsJsonObject("mapping").addProperty("minecraft:stone_bricks", "minecraft:stone_bricks");
        config.getAsJsonObject("mapping").addProperty("minecraft:oak_door", "minecraft:oak_door");
        config.getAsJsonObject("mapping").addProperty("minecraft:iron_block", "minecraft:iron_block");
        config.getAsJsonArray("allowed").add("minecraft:stone_bricks");
        config.getAsJsonArray("allowed").add("minecraft:oak_door");
        config.getAsJsonArray("allowed").add("minecraft:iron_block");
        config.getAsJsonArray("decay").get(0).getAsJsonObject().addProperty("input", "minecraft:stone_bricks");
        var file = temp.resolve(format + ".json"); Files.writeString(file, config.toString()); return file;
    }

    @Test void conversionRoundTripSanitizationAndSplit() throws Exception {
        var converter = new StructureConverter(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        for (String format : List.of("nbt", "sponge3", "mca")) {
            var output = temp.resolve(format + "-output");
            var manifest = converter.convert(config(format, output.toString()));
            manifest.validate(); assertEquals(4, manifest.pieces().size());
            assertEquals(manifest.index(), manifest.chunks());
            assertTrue(manifest.chunks().keySet().stream().anyMatch(k -> k.startsWith("-")));
            var cells = new HashMap<BlockPos, StructureInput.Cell>();
            for (var piece : manifest.pieces()) {
                var id = ResourceLocation.parse(piece.template());
                var input = StructureInput.vanilla(output.resolve("data/" + id.getNamespace() + "/structure/" + id.getPath() + ".nbt"));
                assertTrue(input.size().getX() <= 48 && input.size().getY() <= 48);
                for (var cell : input.cells()) cells.put(cell.pos().offset(FacilityManifest.pos(piece.offset())), cell);
            }
            assertTrue(cells.get(new BlockPos(1,1,1)).state().isAir());
            assertTrue(cells.get(new BlockPos(0,2,0)).state().is(Blocks.STRUCTURE_VOID));
            for (int x : new int[]{47,48}) {
                var chest = cells.get(new BlockPos(x,1,3)); assertFalse(chest.nbt().contains("Items")); assertFalse(chest.nbt().contains("LootTable"));
                assertTrue(cells.get(new BlockPos(x,1,1)).state().getBlock() instanceof BedBlock);
            }
            assertTrue(cells.get(new BlockPos(47,48,1)).state().getBlock() instanceof DoorBlock);
            assertFalse(cells.get(new BlockPos(2,1,1)).nbt().toString().contains("clickEvent"));
            assertTrue(cells.get(new BlockPos(2,1,1)).nbt().toString().contains("境界の資料"));
            assertTrue(cells.get(new BlockPos(3,1,1)).state().is(Blocks.STRUCTURE_VOID));
            assertThrows(IllegalArgumentException.class, () -> converter.convert(config(format, output.toString())));
        }
    }

    @Test void unapprovedOutputAndRightsFailWithoutPublishing() throws Exception {
        var converter = new StructureConverter(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        var file = config("nbt", temp.resolve("denied").toString());
        var json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        json.getAsJsonObject("rights").addProperty("redistribution", false); Files.writeString(file, json.toString());
        assertThrows(IllegalArgumentException.class, () -> converter.convert(file));
        assertFalse(Files.exists(temp.resolve("denied")));
        var blocked = config("nbt", temp.resolve("core-forbidden").toString());
        var forbidden = JsonParser.parseString(Files.readString(blocked)).getAsJsonObject();
        forbidden.getAsJsonObject("mapping").addProperty("minecraft:iron_block", "minecraft:sculk");
        forbidden.getAsJsonArray("allowed").add("minecraft:sculk"); Files.writeString(blocked, forbidden.toString());
        assertThrows(IllegalArgumentException.class, () -> converter.convert(blocked));
        json.getAsJsonObject("rights").addProperty("redistribution", true);
        json.add("allowed", new JsonArray()); Files.writeString(file, json.toString());
        assertThrows(IllegalArgumentException.class, () -> converter.convert(file));
        assertFalse(Files.exists(temp.resolve("denied")));
    }
}
