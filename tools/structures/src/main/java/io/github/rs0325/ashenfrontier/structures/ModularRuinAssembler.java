package io.github.rs0325.ashenfrontier.structures;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * #198パーツ群から直立廃墟ビルを組み立てる合成器。
 * 鏡映を使わず corner(8x5x13) の4方向回転と wall(10x5x6)・ground_entry の反復で組み、
 * コーナーWangタイル方式でパーツ跨ぎ破損を縁一致させ、中央内床と屋上2Bを補完する。
 */
final class ModularRuinAssembler {
    static final int FLOOR_HEIGHT = 5;
    static final int ROOF_HEIGHT = 2;
    static final int CORNER_W = 8;
    static final int CORNER_D = 13;
    static final int WALL_W = 10;
    static final int WALL_D = 6;

    record Spec(String buildingId, int spansX, int spansZ, int floors, double damageProbability) {
        Spec {
            if (buildingId == null || buildingId.isBlank()) throw new IllegalArgumentException("buildingIdが必要です");
            if (spansX < 1 || spansZ < 1) throw new IllegalArgumentException("スパン数は1以上です");
            if (floors < 1) throw new IllegalArgumentException("階数は1以上です");
            if (!Double.isFinite(damageProbability) || damageProbability < 0.0 || damageProbability > 1.0) {
                throw new IllegalArgumentException("破損確率は0..1です");
            }
        }

        int width() { return WALL_W * spansX + 11; }
        int depth() { return WALL_W * spansZ + 11; }
        int height() { return FLOOR_HEIGHT * floors + ROOF_HEIGHT; }
    }

    record Result(BlockPos size, Map<BlockPos, StructureInput.Cell> cells, BlockPos entranceLocal,
                  String primaryFloorBlock, String primaryStructureBlock,
                  String appearanceKey, List<String> selectedParts, boolean[][] damageVertices) {}

    private record Slot(int index, RuinSourceWriter.PartKind kind, int originX, int originZ, Rotation rotation) {}

    private ModularRuinAssembler() {}

    static Result assemble(ModularRuinParts parts, Spec spec, Map<String, Integer> partUsage) {
        parts.requireEssentials();
        int width = spec.width();
        int depth = spec.depth();
        int height = spec.height();
        var slots = buildPerimeterSlots(spec.spansX(), spec.spansZ(), width, depth);
        int perimeterCount = slots.size();

        // 1階正面入口スロットを決定（M >= 2なら北辺のwallスロット、M == 1ならNE角の窓帯へ重ねる）
        int entrySlotIndex = selectEntrySlotIndex(spec, slots);

        // 屋上パーツ使用可否を先に確定（屋上パーツ無しの自動屋上では最上階上端頂点を 0 固定）
        boolean hasRoofCorners = parts.hasMatch(RuinSourceWriter.PartKind.ROOF_CORNER, RuinSourceWriter.DamageMask.NONE);
        boolean hasRoofWalls = parts.hasMatch(RuinSourceWriter.PartKind.ROOF_WALL, RuinSourceWriter.DamageMask.NONE);
        boolean needsRoofWalls = spec.spansX() > 1 || spec.spansZ() > 1;
        boolean useRoofParts = hasRoofCorners && (!needsRoofWalls || hasRoofWalls);

        // コーナーWangタイル頂点: vertices[level][u] (level: 0..floors, u: 0..perimeterCount-1)
        boolean[][] vertices = buildDamageVertices(parts, spec, slots, entrySlotIndex, useRoofParts);

        var grid = new LinkedHashMap<BlockPos, StructureInput.Cell>();
        var floorMaterialCounts = new HashMap<String, Integer>();
        var structureMaterialCounts = new HashMap<String, Integer>();
        var selectedParts = new ArrayList<String>();
        var appearance = new StringBuilder();
        appearance.append(spec.spansX()).append('x').append(spec.spansZ()).append('x').append(spec.floors());

        BlockPos entranceLocal = null;

        // 各階 (y0 = 5 * f) の外周パーツを配置
        for (int f = 0; f < spec.floors(); f++) {
            int y0 = f * FLOOR_HEIGHT;
            for (var slot : slots) {
                boolean isGroundEntryWall = (f == 0 && spec.spansX() >= 2 && slot.index() == entrySlotIndex);
                var kind = isGroundEntryWall ? RuinSourceWriter.PartKind.GROUND_ENTRY : slot.kind();
                var mask = isGroundEntryWall
                        ? RuinSourceWriter.DamageMask.NONE
                        : slotMask(vertices, f, slot.index(), perimeterCount);
                var candidates = parts.matching(kind, mask);
                if (candidates.isEmpty()) {
                    throw new IllegalStateException("破損マスクに一致するパーツがありません: " + kind + " " + mask);
                }
                var chosen = ModularRuinParts.selectWeighted(candidates, ModularRuinParts.Part::name,
                        partUsage, spec.buildingId(), "slot/" + f + "/" + slot.index());
                if (partUsage != null) partUsage.merge(chosen.name(), 1, Integer::sum);
                selectedParts.add(chosen.name());
                appearance.append('|').append(chosen.name());
                recordPrimary(floorMaterialCounts, chosen.primaryFloorBlock());
                recordPrimary(structureMaterialCounts, chosen.primaryStructureBlock());

                placePart(grid, chosen, slot.originX(), y0, slot.originZ(), slot.rotation());

                if (isGroundEntryWall) {
                    var opening = chosen.entranceOpenings().isEmpty()
                            ? new BlockPos(1, 1, 0) : chosen.entranceOpenings().getFirst();
                    entranceLocal = new BlockPos(slot.originX() + opening.getX(), y0 + opening.getY(), slot.originZ() + opening.getZ());
                }
            }
        }

        // M == 1 の場合、NE角(8..20, 0..7)の北面窓帯(X=8..12, Z=0..5)へ ground_entry の開口帯を重ねる
        if (spec.spansX() == 1) {
            var entryCandidates = parts.matching(RuinSourceWriter.PartKind.GROUND_ENTRY, RuinSourceWriter.DamageMask.NONE);
            var chosen = ModularRuinParts.selectWeighted(entryCandidates, ModularRuinParts.Part::name,
                    partUsage, spec.buildingId(), "slot/0/ground_entry_m1");
            if (partUsage != null) partUsage.merge(chosen.name(), 1, Integer::sum);
            selectedParts.add(chosen.name());
            appearance.append("|ge:").append(chosen.name());
            recordPrimary(floorMaterialCounts, chosen.primaryFloorBlock());
            recordPrimary(structureMaterialCounts, chosen.primaryStructureBlock());

            var opening = chosen.entranceOpenings().isEmpty()
                    ? new BlockPos(1, 1, 0) : chosen.entranceOpenings().getFirst();
            int windowStartX = Math.max(0, Math.min(WALL_W - 5, opening.getX() <= 3 ? 0 : opening.getX() - 1));
            BlockState air = Blocks.AIR.defaultBlockState();
            for (int y = 0; y < FLOOR_HEIGHT; y++) {
                for (int z = 0; z < WALL_D; z++) {
                    for (int dx = 0; dx < 5; dx++) {
                        var dst = new BlockPos(CORNER_W + dx, y, z);
                        var src = chosen.cells().get(new BlockPos(windowStartX + dx, y, z));
                        if (src == null) {
                            grid.put(dst, new StructureInput.Cell(dst, air, null));
                        } else {
                            var nbt = src.nbt() == null ? null : src.nbt().copy();
                            if (nbt != null) {
                                nbt.putInt("x", dst.getX());
                                nbt.putInt("y", dst.getY());
                                nbt.putInt("z", dst.getZ());
                            }
                            grid.put(dst, new StructureInput.Cell(dst, src.state(), nbt));
                        }
                    }
                }
            }
            entranceLocal = new BlockPos(CORNER_W + (opening.getX() - windowStartX), opening.getY(), opening.getZ());
        }

        String primaryFloor = RuinSourceWriter.mostFrequent(floorMaterialCounts);
        String primaryStructure = RuinSourceWriter.mostFrequent(structureMaterialCounts);
        if (primaryFloor == null) primaryFloor = primaryStructure;
        if (primaryStructure == null) primaryStructure = primaryFloor;
        if (primaryFloor == null) {
            throw new IllegalStateException("パーツJSONに主床材・主構造材IDが記録されていません");
        }
        BlockState floorState = StructureInput.state(primaryFloor);
        BlockState structureState = StructureInput.state(primaryStructure);
        BlockState airState = Blocks.AIR.defaultBlockState();

        // M == 1 の NE 角奥行 (Z=6..7) に壁が残って室内へ塞がないよう入口開口を室内側まで連続させる
        if (spec.spansX() == 1 && entranceLocal != null) {
            for (int z = WALL_D; z < CORNER_W; z++) {
                for (int dx = 0; dx < 2; dx++) {
                    var floorPos = new BlockPos(entranceLocal.getX() + dx, 0, z);
                    var existingFloor = grid.get(floorPos);
                    if (existingFloor == null || existingFloor.state().isAir() || existingFloor.state().is(Blocks.STRUCTURE_VOID)) {
                        grid.put(floorPos, new StructureInput.Cell(floorPos, floorState, null));
                    }
                    for (int dy = 0; dy < 2; dy++) {
                        var passPos = new BlockPos(entranceLocal.getX() + dx, entranceLocal.getY() + dy, z);
                        grid.put(passPos, new StructureInput.Cell(passPos, airState, null));
                    }
                }
            }
        }

        // 室内中央の未設定 Y = 5k 床を主床材で自動充填し、室内空間(Y = 5k+1..5k+4)をAIRで埋める
        for (int f = 0; f < spec.floors(); f++) {
            int y0 = f * FLOOR_HEIGHT;
            for (int z = WALL_D; z <= depth - WALL_D - 1; z++) {
                for (int x = WALL_D; x <= width - WALL_D - 1; x++) {
                    var floorPos = new BlockPos(x, y0, z);
                    grid.putIfAbsent(floorPos, new StructureInput.Cell(floorPos, floorState, null));
                    for (int dy = 1; dy < FLOOR_HEIGHT; dy++) {
                        var airPos = new BlockPos(x, y0 + dy, z);
                        grid.putIfAbsent(airPos, new StructureInput.Cell(airPos, airState, null));
                    }
                }
            }
        }

        // 屋上層 (yRoof = 5 * floors, 高さ2B): roof_wall / roof_corner があれば優先配置、未指定時は自動生成
        int yRoof = spec.floors() * FLOOR_HEIGHT;
        if (useRoofParts) {
            for (var slot : slots) {
                var roofKind = slot.kind() == RuinSourceWriter.PartKind.CORNER
                        ? RuinSourceWriter.PartKind.ROOF_CORNER : RuinSourceWriter.PartKind.ROOF_WALL;
                var roofMask = roofMask(vertices, spec.floors(), slot.index(), perimeterCount);
                var candidates = parts.matching(roofKind, roofMask);
                var chosen = ModularRuinParts.selectWeighted(candidates, ModularRuinParts.Part::name,
                        partUsage, spec.buildingId(), "roof/" + slot.index());
                if (partUsage != null) partUsage.merge(chosen.name(), 1, Integer::sum);
                selectedParts.add(chosen.name());
                appearance.append("|r:").append(chosen.name());
                placePart(grid, chosen, slot.originX(), yRoof, slot.originZ(), slot.rotation());
            }
            for (int z = WALL_D; z <= depth - WALL_D - 1; z++) {
                for (int x = WALL_D; x <= width - WALL_D - 1; x++) {
                    var floorPos = new BlockPos(x, yRoof, z);
                    grid.putIfAbsent(floorPos, new StructureInput.Cell(floorPos, floorState, null));
                    var topPos = new BlockPos(x, yRoof + 1, z);
                    grid.putIfAbsent(topPos, new StructureInput.Cell(topPos, airState, null));
                }
            }
        } else {
            appearance.append("|roof:auto");
            for (int z = 0; z < depth; z++) {
                for (int x = 0; x < width; x++) {
                    var slabPos = new BlockPos(x, yRoof, z);
                    grid.put(slabPos, new StructureInput.Cell(slabPos, floorState, null));
                    boolean parapet = x == 0 || x == width - 1 || z == 0 || z == depth - 1;
                    var topPos = new BlockPos(x, yRoof + 1, z);
                    grid.put(topPos, new StructureInput.Cell(topPos, parapet ? structureState : airState, null));
                }
            }
        }

        return new Result(new BlockPos(width, height, depth), grid, entranceLocal,
                primaryFloor, primaryStructure, appearance.toString(), List.copyOf(selectedParts), vertices);
    }

    /**
     * 外から正面を見たとき左→右の順（上面視で反時計回り）に外周スロット列を構築する。
     * インデックス0はNE角、以降 北辺wall(東→西) -> NW角 -> 西辺wall(北→南) -> SW角 -> 南辺wall(西→東) -> SE角 -> 東辺wall(南→北)。
     */
    private static List<Slot> buildPerimeterSlots(int spansX, int spansZ, int width, int depth) {
        var slots = new ArrayList<Slot>();
        int idx = 0;
        // NE corner (CLOCKWISE_90 at (W-13, 0))
        slots.add(new Slot(idx++, RuinSourceWriter.PartKind.CORNER, width - CORNER_D, 0, Rotation.CLOCKWISE_90));
        // North walls: East to West (i = M-2 down to 0)
        for (int i = spansX - 2; i >= 0; i--) {
            slots.add(new Slot(idx++, RuinSourceWriter.PartKind.WALL, CORNER_W + WALL_W * i, 0, Rotation.NONE));
        }
        // NW corner (NONE at (0, 0))
        slots.add(new Slot(idx++, RuinSourceWriter.PartKind.CORNER, 0, 0, Rotation.NONE));
        // West walls: North to South (j = N-2 down to 0 -> Z = D-18-10*j)
        for (int j = spansZ - 2; j >= 0; j--) {
            slots.add(new Slot(idx++, RuinSourceWriter.PartKind.WALL, 0, depth - 18 - WALL_W * j, Rotation.COUNTERCLOCKWISE_90));
        }
        // SW corner (COUNTERCLOCKWISE_90 at (0, D-8))
        slots.add(new Slot(idx++, RuinSourceWriter.PartKind.CORNER, 0, depth - CORNER_W, Rotation.COUNTERCLOCKWISE_90));
        // South walls: West to East (i = M-2 down to 0 -> X = W-18-10*i)
        for (int i = spansX - 2; i >= 0; i--) {
            slots.add(new Slot(idx++, RuinSourceWriter.PartKind.WALL, width - 18 - WALL_W * i, depth - WALL_D, Rotation.CLOCKWISE_180));
        }
        // SE corner (CLOCKWISE_180 at (W-8, D-13))
        slots.add(new Slot(idx++, RuinSourceWriter.PartKind.CORNER, width - CORNER_W, depth - CORNER_D, Rotation.CLOCKWISE_180));
        // East walls: South to North (j = N-2 down to 0 -> Z = 8 + 10*j)
        for (int j = spansZ - 2; j >= 0; j--) {
            slots.add(new Slot(idx++, RuinSourceWriter.PartKind.WALL, width - WALL_D, CORNER_W + WALL_W * j, Rotation.CLOCKWISE_90));
        }
        return slots;
    }

    private static int selectEntrySlotIndex(Spec spec, List<Slot> slots) {
        if (spec.spansX() == 1) {
            return 0; // NE corner (index 0)
        }
        // North wall slots are at indices 1 .. spansX - 1
        int count = spec.spansX() - 1;
        int offset = (int) Math.floor(ModularRuinParts.hashUnit(spec.buildingId(), "ground_entry_span") * count);
        return 1 + Math.min(count - 1, offset);
    }

    private static boolean[][] buildDamageVertices(ModularRuinParts parts, Spec spec, List<Slot> slots,
                                                   int entrySlotIndex, boolean useRoofParts) {
        int p = slots.size();
        boolean[][] v = new boolean[spec.floors() + 1][p];
        if (spec.damageProbability() <= 0.0) return v;

        // level == 0 (接地最下端) は常に false。自動屋上時は最上階上端 (level == floors) も 0 固定で無傷屋上との不整合を防ぐ
        int maxLevel = useRoofParts ? spec.floors() : spec.floors() - 1;
        for (int level = 1; level <= maxLevel; level++) {
            for (int u = 0; u < p; u++) {
                v[level][u] = ModularRuinParts.hashUnit(spec.buildingId(), "damage/" + level + "/" + u) < spec.damageProbability();
            }
        }
        // 1階入口の周囲頂点を 0 固定
        v[0][entrySlotIndex] = false;
        v[0][(entrySlotIndex + 1) % p] = false;
        v[1][entrySlotIndex] = false;
        v[1][(entrySlotIndex + 1) % p] = false;

        // 該当マスクのパーツが不足するスロット（および屋上パーツの bl/br）があれば有効頂点を決定的に 0 へ戻して整合させる
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int f = 0; f < spec.floors(); f++) {
                for (var slot : slots) {
                    int s = slot.index();
                    boolean isEntry = (f == 0 && spec.spansX() >= 2 && s == entrySlotIndex);
                    if (isEntry) continue;
                    var mask = slotMask(v, f, s, p);
                    if (!parts.hasMatch(slot.kind(), mask)) {
                        int right = (s + 1) % p;
                        if (v[f + 1][right]) { v[f + 1][right] = false; changed = true; }
                        else if (v[f + 1][s]) { v[f + 1][s] = false; changed = true; }
                        else if (v[f][right]) { v[f][right] = false; changed = true; }
                        else if (v[f][s]) { v[f][s] = false; changed = true; }
                    }
                }
            }
            if (useRoofParts) {
                for (var slot : slots) {
                    int s = slot.index();
                    var roofKind = slot.kind() == RuinSourceWriter.PartKind.CORNER
                            ? RuinSourceWriter.PartKind.ROOF_CORNER : RuinSourceWriter.PartKind.ROOF_WALL;
                    var rMask = roofMask(v, spec.floors(), s, p);
                    if (!parts.hasMatch(roofKind, rMask)) {
                        int right = (s + 1) % p;
                        if (v[spec.floors()][right]) { v[spec.floors()][right] = false; changed = true; }
                        else if (v[spec.floors()][s]) { v[spec.floors()][s] = false; changed = true; }
                    }
                }
            }
        }
        return v;
    }

    static RuinSourceWriter.DamageMask roofMask(boolean[][] vertices, int floors, int slotIndex, int perimeterCount) {
        int right = (slotIndex + 1) % perimeterCount;
        return new RuinSourceWriter.DamageMask(false, false, vertices[floors][slotIndex], vertices[floors][right]);
    }

    static RuinSourceWriter.DamageMask slotMask(boolean[][] vertices, int floor, int slotIndex, int perimeterCount) {
        int right = (slotIndex + 1) % perimeterCount;
        return new RuinSourceWriter.DamageMask(
                vertices[floor + 1][slotIndex],
                vertices[floor + 1][right],
                vertices[floor][slotIndex],
                vertices[floor][right]
        );
    }

    private static void placePart(Map<BlockPos, StructureInput.Cell> grid, ModularRuinParts.Part part,
                                  int originX, int originY, int originZ, Rotation rotation) {
        var corner = StructureTemplate.transform(part.size().offset(-1, 0, -1), Mirror.NONE, rotation, BlockPos.ZERO);
        int minX = Math.min(0, corner.getX());
        int minZ = Math.min(0, corner.getZ());
        for (var cell : part.cells().values()) {
            var local = StructureTemplate.transform(cell.pos(), Mirror.NONE, rotation, BlockPos.ZERO)
                    .offset(-minX + originX, originY, -minZ + originZ);
            if (grid.containsKey(local)) {
                throw new IllegalStateException("パーツ配置が重複しました: " + local + " (" + part.name() + ")");
            }
            var state = cell.state().rotate(rotation);
            var nbt = cell.nbt() == null ? null : cell.nbt().copy();
            if (nbt != null) {
                nbt.putInt("x", local.getX());
                nbt.putInt("y", local.getY());
                nbt.putInt("z", local.getZ());
            }
            grid.put(local, new StructureInput.Cell(local, state, nbt));
        }
    }

    private static void recordPrimary(Map<String, Integer> counts, String blockId) {
        if (blockId != null && !blockId.isBlank()) counts.merge(blockId, 1, Integer::sum);
    }
}
