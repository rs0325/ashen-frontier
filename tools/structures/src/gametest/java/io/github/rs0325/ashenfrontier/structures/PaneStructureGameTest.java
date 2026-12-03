package io.github.rs0325.ashenfrontier.structures;

import io.github.rs0325.ashenfrontier.world.structure.FacilityManifest;
import net.minecraft.core.BlockPos;
import com.mojang.logging.LogUtils;
import java.util.HashSet;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RuinPaneBlock;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.registries.BuiltInRegistries;

import static io.github.rs0325.ashenfrontier.structures.StructureGameTests.at;
import static io.github.rs0325.ashenfrontier.structures.StructureGameTests.bounded;
import static io.github.rs0325.ashenfrontier.structures.StructureGameTests.chunk;
import io.github.rs0325.ashenfrontier.world.structure.FacilityPlacement;

@GameTestHolder("ashen_frontier_pane_structure")
@PrefixGameTestTemplate(false)
public final class PaneStructureGameTest {
    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void panesResolveAcrossFragmentsBeforeChunkPlacement(GameTestHelper helper) throws Exception {
        Files.createDirectories(Path.of("build"));
        var directory = Files.createTempDirectory(Path.of("build"), "pane-conversion-");
        var cells = new ArrayList<StructureInput.Cell>();
        String[] kinds = {"clear", "clouded", "cracked", "broken"};
        for (int z = 0; z < 4; z++) for (int x = 0; x < 65; x++)
            cells.add(new StructureInput.Cell(new BlockPos(x, 1, z * 3),
                    RelicContent.block(kinds[(x+z)%4] + "_glass_pane").defaultBlockState()
                            .setValue(RuinPaneBlock.WATERLOGGED, true), null));
        for (int i = 0; i < 4; i++)
            cells.add(new StructureInput.Cell(new BlockPos(i, 2, 10),
                    RelicContent.block(kinds[i] + "_glass_window").defaultBlockState(), null));
        var input = directory.resolve("panes.nbt");
        NbtIo.writeCompressed(StructureConverter.templateTag(new BlockPos(65, 4, 12), cells), input);
        var allowed = new HashSet<String>();
        for (String kind : kinds) {
            allowed.add("ashen_frontier:" + kind + "_glass_pane");
            allowed.add("ashen_frontier:" + kind + "_glass_window");
        }
        var config = new StructureConverter.Config("nbt", "panes.nbt", "converted", "minecraft:overworld", null,
                "pane_fixture", "ashen_frontier_world:pane_fixture", new int[]{-32,64,-16}, "NONE", "NONE",
                new FacilityManifest.Rights("Ashen Frontier", "self", "MIT", true, true, "", "", ""),
                Map.of(), allowed, List.of(), List.of(), List.of());
        var file = directory.resolve("config.json");
        Files.writeString(file, StructureConverter.JSON.toJson(config));
        var manifest = new StructureConverter(helper.getLevel().registryAccess()).convert(file);
        helper.assertTrue(manifest.pieces().size() == 2 && manifest.index().equals(manifest.chunks()),
                "全棟を解決して48B断片とチャンク索引へ接続");
        var restored = new HashMap<BlockPos, BlockState>();
        for (var piece : manifest.pieces()) {
            var id = ResourceLocation.parse(piece.template());
            var path = directory.resolve("converted/data/" + id.getNamespace() + "/structure/" + id.getPath() + ".nbt");
            var model = StructureInput.vanilla(path);
            for (var cell : model.cells()) restored.put(cell.pos().offset(FacilityManifest.pos(piece.offset())), cell.state());
            var template = helper.getLevel().getStructureManager().getOrCreate(id);
            template.load(BuiltInRegistries.BLOCK.asLookup(), NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap()));
        }
        for (int z = 0; z < 4; z++) for (int x = 0; x < 65; x++) {
            var state = restored.get(new BlockPos(x, 1, z * 3));
            helper.assertTrue(state.getValue(RuinPaneBlock.WEST) == (x > 0)
                    && state.getValue(RuinPaneBlock.EAST) == (x < 64)
                    && !state.getValue(RuinPaneBlock.NORTH) && !state.getValue(RuinPaneBlock.SOUTH)
                    && !state.getValue(RuinPaneBlock.WATERLOGGED), "分割前の実隣接解決: " + x);
        }
        for (int i = 0; i < 4; i++)
            helper.assertTrue(restored.get(new BlockPos(i, 2, 10)) == cells.get(260+i).state(),
                    "旧facing窓の保存を置換しない");
        var origin = helper.absolutePos(new BlockPos(80, 2, 80));
        for (var rotation : Rotation.values()) for (var mirror : Mirror.values()) {
            var transformed = at(manifest, origin, rotation, mirror);
            for (int variant = 0; variant < 3; variant++) {
                for (var local : restored.keySet())
                    helper.getLevel().setBlock(transformed.transform(local), Blocks.GOLD_BLOCK.defaultBlockState(),
                            Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                for (var local : restored.keySet())
                    helper.assertTrue(helper.getLevel().getBlockState(transformed.transform(local)).is(Blocks.GOLD_BLOCK),
                            "順序ごとの初期状態が不一致");
                var chunks = new ArrayList<>(transformed.chunks().keySet());
                if (variant != 0) Collections.reverse(chunks);
                var missing = new BlockPos(48, 1, 0);
                var omitted = transformed.transform(missing);
                var placement = new FacilityPlacement(List.of(transformed));
                for (String key : chunks) {
                    String[] parts = key.split(",");
                    var pos = new ChunkPos(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
                    var target = bounded(helper, pos);
                    if (variant == 2) {
                        var bounded = target;
                        target = (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),
                                new Class<?>[]{WorldGenLevel.class}, (proxy, method, args) -> {
                                    if (method.getName().equals("setBlock") && omitted.equals(args[0])) return false;
                                    try { return method.invoke(bounded, args); }
                                    catch (InvocationTargetException e) { throw e.getCause(); }
                                });
                    }
                    placement.placeChunk(target, chunk(helper, pos));
                }
                var invalid = new ArrayList<BlockPos>();
                for (var cell : restored.entrySet())
                    if (helper.getLevel().getBlockState(transformed.transform(cell.getKey()))
                            != cell.getValue().mirror(mirror).rotate(rotation)) invalid.add(cell.getKey());
                if (variant == 2)
                    helper.assertTrue(invalid.equals(List.of(missing))
                            && helper.getLevel().getBlockState(omitted).is(Blocks.GOLD_BLOCK),
                            "逆順の境界1セル欠落を拒否できない: " + invalid);
                else
                    helper.assertTrue(invalid.isEmpty(), "断片/チャンク境界・順序" + variant + "・回転/鏡映で状態が変化: " + invalid);
            }
        }
        LogUtils.getLogger().info("V3 NBT: 260pane+旧窓4、毎回264セル初期化、48B断片2、16B境界、回転鏡映12×正逆順24件、逆順の境界1セル欠落12負例を照合");
        helper.succeed();
    }

}
