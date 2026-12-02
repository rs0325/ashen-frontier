package io.github.rs0325.ashenfrontier.structures;

import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.NbtIo;
import io.github.rs0325.ashenfrontier.world.structure.FacilityManifest;
import io.github.rs0325.ashenfrontier.core.catalog.RelicCatalog;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
}
