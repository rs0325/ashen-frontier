package io.github.rs0325.ashenfrontier.structures;

import com.google.gson.JsonParser;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import io.github.rs0325.ashenfrontier.world.structure.FacilityManifest;
import io.github.rs0325.ashenfrontier.core.catalog.RelicCatalog;
import io.github.rs0325.ashenfrontier.core.catalog.RuinSteelFrameBlock;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 許諾済みの外殻部品と手指定の損傷から標準NBTを作り、既存の安全化変換へ渡す。 */
final class RuinSourceWriter {
    record Damage(String id, int[][] polygon_xz, int from_y, int[][] floor_hole_xz, int[][] rubble_xz) {}
    record Base(String id, String group, String part, int width, int depth, int floors,
                String wall, String broken, String rubble, String roof, String cladding,
                int[] cut_corner, int[] entrance, List<Damage> damages) {
        int floorHeight() { return group.equals("mining") ? 4 : 5; }
        int height() { return 3 + floors * floorHeight(); }
        boolean inside(int x, int z) {
            return x >= 0 && x < width && z >= 0 && z < depth
                    && !(x >= cut_corner[0] && z >= cut_corner[1]);
        }
        boolean edge(int x, int z) {
            return inside(x, z) && (!inside(x - 1, z) || !inside(x + 1, z)
                    || !inside(x, z - 1) || !inside(x, z + 1));
        }
    }
    record Plan(List<Base> bases) {}

    private RuinSourceWriter() {}

    static boolean contains(int[][] polygon, double x, double z) {
        double px = x + .5, pz = z + .5;
        boolean inside = false;
        for (int i = 0, j = polygon.length - 1; i < polygon.length; j = i++) {
            int[] a = polygon[i], b = polygon[j];
            if ((a[1] > pz) != (b[1] > pz)
                    && px < (b[0] - a[0]) * (pz - a[1]) / (b[1] - a[1]) + a[0]) inside = !inside;
        }
        return inside;
    }

    private static boolean collapsed(Damage damage,int x,int y,int z) {
        double rise=Math.max(0,y-damage.from_y());
        double dx=rise*.31+Math.max(0,rise-3)*.17;
        double dz=rise*.19+Math.max(0,rise-5)*.23;
        return contains(damage.polygon_xz(),x,z)
                || contains(damage.polygon_xz(),x-dx,z-dz)
                || contains(damage.polygon_xz(),x+dx,z-dz)
                || contains(damage.polygon_xz(),x-dx,z+dz)
                || contains(damage.polygon_xz(),x+dx,z+dz);
    }

    /** 文字は上流パレットの設備へ解決せず、外周の窓割りだけを利用する。 */
    static Map<BlockPos, String> cells(Base base, Damage damage, List<String> facade) {
        var result = new LinkedHashMap<BlockPos, String>();
        var rubble = new HashSet<BlockPos>();
        for (int[] point : damage.rubble_xz()) rubble.add(new BlockPos(point[0], 3, point[1]));
        for (int y = 0; y < base.height(); y++) for (int z = 0; z < base.depth(); z++) for (int x = 0; x < base.width(); x++) {
            var pos = new BlockPos(x, y, z);
            if (!base.inside(x, z)) continue;
            boolean edge = base.edge(x, z);
            String state = "minecraft:structure_void";
            boolean floor = y >= 2 && (y - 2) % base.floorHeight() == 0;
            if (y < 2 && edge) state = "ashen_frontier:weathered_concrete";
            if (floor) state = "ashen_frontier:" + (y == base.height() - 1 ? base.roof() : "cracked_concrete");
            else if (y > 2) state = "minecraft:air";
            String facing = x == 0 ? "west" : x == base.width() - 1 ? "east" : z == 0 ? "north" : "south";
            if (edge && y > 2 && !floor) {
                char symbol = facade.get(z * 15 / (base.depth() - 1)).charAt(x * 15 / (base.width() - 1));
                state = "ashen_frontier:" + base.wall();
                if (symbol == '@' && (y - 2) % base.floorHeight() >= 2)
                    state = "ashen_frontier:cracked_glass_window[facing=" + facing + "]";
                else if (base.cladding() != null && y > 3 && symbol == 'a')
                    state = "ashen_frontier:" + base.cladding() + "[facing=" + facing + "]";
                if (base.cladding() != null && (x == 0 || x == base.width() - 1) && (z == 0 || z == base.depth() - 1))
                    state = "ashen_frontier:weathered_steel_beam[axis=y]";
            }
            if (z == base.entrance()[1] && x >= base.entrance()[0] && x < base.entrance()[0] + 2 && y >= 3 && y <= 4)
                state = "minecraft:air";
            boolean collapsed = collapsed(damage,x,y,z);
            if (y >= damage.from_y() && collapsed) state = "minecraft:air";
            if (floor && contains(damage.floor_hole_xz(), x, z) && !rubble.contains(new BlockPos(x, 3, z))) state = "minecraft:air";
            if (edge && !floor && y >= 3 && y < base.height() - 1 && !collapsed && !state.equals("minecraft:air")
                    && (collapsed(damage,x-1,y,z) || collapsed(damage,x+1,y,z)
                    || collapsed(damage,x,y,z-1) || collapsed(damage,x,y,z+1))) {
                state = "ashen_frontier:" + base.broken();
                if (!RelicCatalog.require(base.broken()).shape().equals("cube")) state += "[facing=" + facing + "]";
            }
            if (rubble.contains(pos)) state = "ashen_frontier:" + base.rubble();
            if (!state.equals("minecraft:structure_void")) result.put(pos, state);
        }
        return result;
    }

    static void write(Path authoring, Path output, HolderLookup.Provider registries) throws IOException {
        if (Files.exists(output)) throw new IllegalArgumentException("出力先は未作成にしてください: " + output);
        var root = authoring.toAbsolutePath().getParent();
        var plan = StructureConverter.JSON.fromJson(Files.readString(authoring), Plan.class);
        var rights = JsonParser.parseString(Files.readString(root.resolve("rights.json"))).getAsJsonObject();
        if (!rights.get("redistribution").getAsBoolean() || !rights.get("modification").getAsBoolean())
            throw new IllegalArgumentException("再配布・改変許諾のない素材は制作しません");
        for (var file : rights.getAsJsonArray("files")) {
            var entry = file.getAsJsonObject();
            if (!RegionInput.hash(root.resolve("upstream/lostcities/" + entry.get("file").getAsString()))
                    .equals(entry.get("sha256").getAsString())) throw new IllegalArgumentException("上流原本のhashが不一致です");
        }
        Files.createDirectories(output.resolve("inputs"));
        var manifests = new ArrayList<FacilityManifest>();
        for (var base : plan.bases()) {
            var part = JsonParser.parseString(Files.readString(root.resolve("upstream/lostcities/" + base.part()))).getAsJsonObject();
            var facade = new ArrayList<String>();
            for (var row : part.getAsJsonArray("slices").get(2).getAsJsonArray()) facade.add(row.getAsString());
            for (var damage : base.damages()) {
                String id = base.id() + "/" + damage.id();
                var specs = cells(base, damage, facade);
                var cells = specs.entrySet().stream().map(e -> new StructureInput.Cell(e.getKey(), StructureInput.state(e.getValue()), null)).toList();
                var input = output.resolve("inputs/" + id.replace('/', '_') + ".nbt");
                NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(base.width(), base.height(), base.depth()), cells), input);
                var declared = new FacilityManifest.Rights(rights.get("author").getAsString(),
                        rights.get("repository").getAsString() + "/tree/" + rights.get("commit").getAsString(),
                        rights.get("license").getAsString(), rights.get("redistribution").getAsBoolean(),
                        rights.get("modification").getAsBoolean(), rights.get("attribution").getAsString(), null, null);
                var allowed = new HashSet<String>();
                for (String state : specs.values()) allowed.add(state.split("\\[")[0]);
                var config = new StructureConverter.Config("nbt", input.toAbsolutePath().toString(),
                        output.resolve("converted/" + id).toAbsolutePath().toString(), "minecraft:overworld", null,
                        "ruin_sources", "ashen_frontier_world:ruins/" + id, new int[]{0, 0, 0}, "NONE", "NONE",
                        declared, Map.of(), allowed, List.of(), List.of(), List.of());
                var configFile = output.resolve("inputs/" + id.replace('/', '_') + ".json");
                Files.writeString(configFile, StructureConverter.JSON.toJson(config));
                manifests.add(new StructureConverter(registries).convert(configFile));
            }
        }
        Files.writeString(output.resolve("templates.json"), StructureConverter.JSON.toJson(manifests));
    }
    enum PartKind {
        FULL("full", null, null),
        WALL("wall", new BlockPos(10, 5, 6), null),
        CORNER("corner", new BlockPos(8, 5, 13), new BlockPos(18, 5, 18)),
        GROUND_ENTRY("ground_entry", new BlockPos(10, 5, 6), null),
        ROOF_WALL("roof_wall", new BlockPos(10, 2, 6), null),
        ROOF_CORNER("roof_corner", new BlockPos(8, 2, 13), new BlockPos(18, 2, 18));

        private final String key;
        private final BlockPos expectedSize;
        private final BlockPos trimmableSize;

        PartKind(String key, BlockPos expectedSize, BlockPos trimmableSize) {
            this.key = key;
            this.expectedSize = expectedSize;
            this.trimmableSize = trimmableSize;
        }

        String key() { return key; }
        BlockPos expectedSize() { return expectedSize; }
        BlockPos trimmableSize() { return trimmableSize; }

        static PartKind parse(String raw) {
            if (raw == null || raw.isBlank()) return FULL;
            for (var value : values()) if (value.key.equals(raw)) return value;
            throw new IllegalArgumentException("未対応の種別です: " + raw);
        }
    }

    record DamageMask(boolean tl, boolean tr, boolean bl, boolean br) {
        static final DamageMask NONE = new DamageMask(false, false, false, false);

        boolean any() { return tl || tr || bl || br; }

        static DamageMask parse(String raw) {
            if (raw == null || raw.isBlank()) return NONE;
            String[] tokens = raw.split("\\+", -1);
            boolean tl = false, tr = false, bl = false, br = false;
            for (String token : tokens) {
                switch (token) {
                    case "none" -> {
                        if (tokens.length > 1) throw new IllegalArgumentException("noneは他の破損タグと併用できません: " + raw);
                        return NONE;
                    }
                    case "tl" -> tl = true;
                    case "tr" -> tr = true;
                    case "bl" -> bl = true;
                    case "br" -> br = true;
                    case "t" -> { tl = true; tr = true; }
                    case "b" -> { bl = true; br = true; }
                    case "l" -> { tl = true; bl = true; }
                    case "r" -> { tr = true; br = true; }
                    case "all" -> { tl = true; tr = true; bl = true; br = true; }
                    default -> throw new IllegalArgumentException("未対応の破損タグです: " + raw);
                }
            }
            return new DamageMask(tl, tr, bl, br);
        }

        JsonObject toJson() {
            var json = new JsonObject();
            json.addProperty("tl", tl);
            json.addProperty("tr", tr);
            json.addProperty("bl", bl);
            json.addProperty("br", br);
            return json;
        }
    }

    private static final CollisionContext ENTITY_COLLISION = new CollisionContext() {
        @Override public boolean isDescending() { return false; }
        @Override public boolean isAbove(VoxelShape shape, BlockPos pos, boolean canAscend) { return false; }
        @Override public boolean isHoldingItem(Item item) { return false; }
        @Override public boolean canStandOnFluid(FluidState state, FluidState fluid) { return false; }
    };

    /** 作業用ワールドの対角2点（両端包含）を切り出す。北正面へ回転し、寸法と北面の開口候補を記録する。 */
    static void extractBuilding(Path world, int[] corners, String front, String name, Path output) throws IOException {
        extractBuilding(world, corners, front, name, output, "full", "none");
    }

    /** 作業用ワールドの対角2点（両端包含）を種別・破損タグ付きで切り出す。 */
    static void extractBuilding(Path world, int[] corners, String front, String name, Path output,
                                String kindRaw, String damageRaw) throws IOException {
        validateName(name);
        var kind = PartKind.parse(kindRaw);
        var damage = parseDamage(kind, damageRaw);
        var rotation = parseRotation(front);
        if (corners == null || corners.length != 6) throw new IllegalArgumentException("対角2点は座標6要素です");
        var targetDir = outputDirectory(output, kind);
        var file = targetDir.resolve(name + ".nbt");
        var reportFile = targetDir.resolve(name + ".json");
        ensureNotExists(file, reportFile);
        int[] range = new int[6];
        for (int i = 0; i < 3; i++) {
            range[i] = Math.min(corners[i], corners[i + 3]);
            range[i + 3] = Math.max(corners[i], corners[i + 3]);
        }
        var scratch = Files.createTempDirectory("ashen-region-");
        RegionInput.Result region;
        try {
            region = RegionInput.read(world.resolve("region"), scratch, range, "minecraft:overworld");
        } finally {
            Files.deleteIfExists(scratch);
        }
        var report = new JsonObject();
        report.addProperty("building", name);
        report.addProperty("kind", kind.key());
        report.addProperty("source", "mca");
        report.addProperty("front_before", front);
        report.addProperty("rotation", rotation.name());
        report.add("source_corners_xyz", StructureConverter.JSON.toJsonTree(range));
        report.add("region_sha256", StructureConverter.JSON.toJsonTree(region.hashes()));
        normalizeAndWrite(region.input(), rotation, kind, damage, report, targetDir, file, reportFile, true);
    }

    /** Structure Block等で保存された単一.nbtファイルを北正面正規化して取り込む。 */
    static void importBuildingNbt(Path nbtPath, String frontRaw, String name, Path output,
                                  String kindRaw, String damageRaw) throws IOException {
        validateName(name);
        var kind = PartKind.parse(kindRaw);
        var damage = parseDamage(kind, damageRaw);
        String front = (frontRaw == null || frontRaw.isBlank()) ? "north" : frontRaw;
        var rotation = parseRotation(front);
        if (nbtPath == null || !Files.isRegularFile(nbtPath)) {
            throw new IllegalArgumentException("入力NBTファイルが見つかりません: " + nbtPath);
        }
        var targetDir = outputDirectory(output, kind);
        var file = targetDir.resolve(name + ".nbt");
        var reportFile = targetDir.resolve(name + ".json");
        ensureNotExists(file, reportFile);
        var input = StructureInput.vanilla(nbtPath);
        String hash = RegionInput.hash(nbtPath);
        var report = new JsonObject();
        report.addProperty("building", name);
        report.addProperty("kind", kind.key());
        report.addProperty("source", "nbt");
        report.addProperty("front_before", front);
        report.addProperty("rotation", rotation.name());
        report.addProperty("source_nbt", nbtPath.getFileName().toString());
        report.addProperty("input_sha256", hash);
        normalizeAndWrite(input, rotation, kind, damage, report, targetDir, file, reportFile, false);
    }

    private static void validateName(String name) {
        if (name == null || !name.matches("[a-z0-9_-]+")) {
            throw new IllegalArgumentException("棟名は英小文字・数字・_・-です");
        }
    }

    private static DamageMask parseDamage(PartKind kind, String damageRaw) {
        var mask = DamageMask.parse(damageRaw);
        if (kind == PartKind.FULL && mask.any()) {
            throw new IllegalArgumentException("full種別には破損タグを指定できません: " + damageRaw);
        }
        return mask;
    }

    private static Rotation parseRotation(String front) {
        if (front == null) throw new IllegalArgumentException("正面はnorth/east/south/westです");
        return switch (front) {
            case "north" -> Rotation.NONE;
            case "east" -> Rotation.COUNTERCLOCKWISE_90;
            case "south" -> Rotation.CLOCKWISE_180;
            case "west" -> Rotation.CLOCKWISE_90;
            default -> throw new IllegalArgumentException("正面はnorth/east/south/westです");
        };
    }

    private static Path outputDirectory(Path output, PartKind kind) {
        return kind == PartKind.FULL ? output : output.resolve("parts").resolve(kind.key());
    }

    private static void ensureNotExists(Path file, Path reportFile) {
        if (Files.exists(file) || Files.exists(reportFile)) {
            throw new IllegalArgumentException("既存の切り出し出力は上書きしません");
        }
    }

    private static void normalizeAndWrite(StructureInput input, Rotation rotation, PartKind kind, DamageMask damage,
                                          JsonObject report, Path targetDir, Path file, Path reportFile,
                                          boolean fromMca) throws IOException {
        var corner = StructureTemplate.transform(input.size().offset(-1, 0, -1), Mirror.NONE, rotation, BlockPos.ZERO);
        int minX = Math.min(0, corner.getX()), minZ = Math.min(0, corner.getZ());
        var size = new BlockPos(Math.abs(corner.getX()) + 1, input.size().getY(), Math.abs(corner.getZ()) + 1);
        BlockPos trimmedFrom = null;
        if (kind.trimmableSize() != null && size.equals(kind.trimmableSize())) {
            trimmedFrom = size;
            size = kind.expectedSize();
        }
        if (kind.expectedSize() != null && !size.equals(kind.expectedSize())) {
            var exp = kind.expectedSize();
            throw new IllegalArgumentException("種別 " + kind.key() + " の規格寸法 "
                    + exp.getX() + "x" + exp.getY() + "x" + exp.getZ()
                    + " と一致しません: " + size.getX() + "x" + size.getY() + "x" + size.getZ());
        }

        var cells = new ArrayList<StructureInput.Cell>();
        var states = new HashMap<BlockPos, BlockState>();
        var removedControl = new ArrayList<BlockPos>();
        for (var cell : input.cells()) {
            var local = StructureTemplate.transform(cell.pos().subtract(input.offset()), Mirror.NONE, rotation, BlockPos.ZERO)
                    .offset(-minX, 0, -minZ);
            if (trimmedFrom != null && (local.getX() >= size.getX() || local.getZ() >= size.getZ())) continue;
            var state = cell.state().rotate(rotation);
            var nbt = cell.nbt() == null ? null : cell.nbt().copy();
            if (state.is(Blocks.STRUCTURE_BLOCK) || state.is(Blocks.JIGSAW)) {
                state = Blocks.AIR.defaultBlockState();
                nbt = null;
                removedControl.add(local);
            } else if (nbt != null) {
                nbt.putInt("x", local.getX());
                nbt.putInt("y", local.getY());
                nbt.putInt("z", local.getZ());
            }
            cells.add(new StructureInput.Cell(local, state, nbt));
            states.put(local, state);
        }
        StructureInput.checked(new StructureInput(size, BlockPos.ZERO, cells));

        removedControl.sort(Comparator.comparingInt((BlockPos p) -> p.getX())
                .thenComparingInt(p -> p.getY())
                .thenComparingInt(p -> p.getZ()));
        var removedJson = new JsonArray();
        for (var p : removedControl) removedJson.add(xyzArray(p));

        report.add("size_xyz", StructureConverter.JSON.toJsonTree(new int[]{size.getX(), size.getY(), size.getZ()}));
        if (trimmedFrom != null) {
            report.add("trimmed_from_size_xyz",
                    StructureConverter.JSON.toJsonTree(new int[]{trimmedFrom.getX(), trimmedFrom.getY(), trimmedFrom.getZ()}));
        }
        report.add("damage_mask", damage.toJson());
        report.addProperty("primary_floor_block", primaryBlock(cells, true));
        report.addProperty("primary_structure_block", primaryBlock(cells, false));
        report.add("removed_control_blocks_xyz", removedJson);

        if (kind == PartKind.GROUND_ENTRY) {
            var entryOpenings = findGroundEntryOpenings(size, states);
            if (entryOpenings.isEmpty()) {
                throw new IllegalArgumentException(
                        "ground_entryには手前縁石の切り欠きと正面から室内へ通じる幅2B×高さ2B以上の通行開口が必要です");
            }
            report.add("entrance_openings_xyz", entryOpenings);
        }

        if (kind == PartKind.FULL) {
            var openings = new JsonArray();
            for (int y = 1; y < size.getY() - 1; y++) for (int x = 0; x < size.getX(); x++) {
                var foot = new BlockPos(x, y, 0);
                boolean clear = true;
                for (int z = 0; z < Math.min(2, size.getZ()); z++) for (int dy = 0; dy < 2; dy++) {
                    var at = foot.offset(0, dy, z);
                    if (!isPassable(stateAt(states, at), at)) clear = false;
                }
                var below = foot.below();
                if (clear && hasSolidSupport(stateAt(states, below), below)) openings.add(xyzArray(foot));
            }
            report.add("north_opening_candidates_xyz", openings);
            report.addProperty("entrance_note", "開口候補は入口の断定や合否判定ではない。北面の実画像でユーザーと確認する。");
            report.addProperty("entities_note", fromMca
                    ? "RegionInputはregionのブロックとBlockEntityを読む。別保存の通常Entityは切り出し対象外。"
                    : "単一NBT取り込みはブロックとBlockEntityを読む。通常Entityは取り込み対象外。");
        }

        Files.createDirectories(targetDir);
        NbtIo.writeCompressed(StructureConverter.templateTag(size, cells), file);
        Files.writeString(reportFile, StructureConverter.JSON.toJson(report) + "\n");
    }

    private static BlockState stateAt(Map<BlockPos, BlockState> states, BlockPos pos) {
        return states.getOrDefault(pos, Blocks.STRUCTURE_VOID.defaultBlockState());
    }

    private static boolean isPassable(BlockState state, BlockPos pos) {
        return state.getFluidState().isEmpty()
                && state.getCollisionShape(EmptyBlockGetter.INSTANCE, pos, ENTITY_COLLISION).isEmpty();
    }

    private static boolean hasSolidSupport(BlockState state, BlockPos pos) {
        return state.getFluidState().isEmpty()
                && !state.getCollisionShape(EmptyBlockGetter.INSTANCE, pos, ENTITY_COLLISION).isEmpty();
    }

    private static JsonArray findGroundEntryOpenings(BlockPos size, Map<BlockPos, BlockState> states) {
        var openings = new JsonArray();
        for (int x = 0; x <= size.getX() - 2; x++) {
            boolean open = true;
            for (int z = 0; z < size.getZ() && open; z++) {
                for (int dx = 0; dx < 2 && open; dx++) {
                    var floorPos = new BlockPos(x + dx, 0, z);
                    if (!hasSolidSupport(stateAt(states, floorPos), floorPos)) {
                        open = false;
                        break;
                    }
                    for (int dy = 1; dy <= 2; dy++) {
                        var pos = new BlockPos(x + dx, dy, z);
                        if (!isPassable(stateAt(states, pos), pos)) {
                            open = false;
                            break;
                        }
                    }
                }
            }
            if (open) openings.add(xyzArray(new BlockPos(x, 1, 0)));
        }
        return openings;
    }

    private static String primaryBlock(List<StructureInput.Cell> cells, boolean floorOnly) {
        var preferred = new HashMap<String, Integer>();
        var allSolid = new HashMap<String, Integer>();
        var fallbackAll = new HashMap<String, Integer>();
        for (var cell : cells) {
            var state = cell.state();
            if (!hasSolidSupport(state, cell.pos())) continue;
            String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
            boolean excluded = state.getBlock() instanceof TransparentBlock
                    || state.getBlock() instanceof IronBarsBlock
                    || state.getBlock() instanceof StairBlock
                    || state.getBlock() instanceof SlabBlock
                    || state.getBlock() instanceof RuinSteelFrameBlock;
            if (floorOnly) {
                if (cell.pos().getY() == 0) {
                    if (!excluded) preferred.merge(id, 1, Integer::sum);
                    allSolid.merge(id, 1, Integer::sum);
                }
            } else {
                if (!excluded) fallbackAll.merge(id, 1, Integer::sum);
                if (cell.pos().getY() >= 1) {
                    if (!excluded) preferred.merge(id, 1, Integer::sum);
                    allSolid.merge(id, 1, Integer::sum);
                }
            }
        }
        if (!preferred.isEmpty()) return mostFrequent(preferred);
        if (!floorOnly && !fallbackAll.isEmpty()) return mostFrequent(fallbackAll);
        if (!allSolid.isEmpty()) return mostFrequent(allSolid);
        return null;
    }

    static String mostFrequent(Map<String, Integer> counts) {
        return counts.entrySet().stream()
                .max(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue)
                        .thenComparing(Map.Entry::getKey, Comparator.reverseOrder()))
                .map(Map.Entry::getKey)
                .orElse(null);
    }

    private static JsonArray xyzArray(BlockPos pos) {
        var xyz = new JsonArray();
        xyz.add(pos.getX());
        xyz.add(pos.getY());
        xyz.add(pos.getZ());
        return xyz;
    }

}
