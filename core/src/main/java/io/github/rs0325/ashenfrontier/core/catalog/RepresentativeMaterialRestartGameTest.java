package io.github.rs0325.ashenfrontier.core.catalog;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import java.nio.file.Path;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** 前のJVMで実設置・回収したチャンクを標準保存から読み直す。 */
@GameTestHolder("ashen_frontier_material_restart")
@PrefixGameTestTemplate(false)
public final class RepresentativeMaterialRestartGameTest {
    @GameTest(template = "empty")
    public static void legacyAndReinstalledMaterialsSurviveAnotherJvm(GameTestHelper helper) throws Exception {
        var directory = Path.of(System.getProperty("ashen_frontier.materialRestartDirectory"));
        var level = helper.getLevel();
        for (String file : new String[]{"placed", "reinstalled"}) {
            var tag = NbtIo.readCompressed(directory.resolve(file + ".nbt"), NbtAccounter.unlimitedHeap());
            var chunkPos = new ChunkPos(tag.getInt("xPos"), tag.getInt("zPos"));
            var chunk = ChunkSerializer.read(level, level.getPoiManager(),
                    new RegionStorageInfo("material_test", level.dimension(), "chunk"), chunkPos, tag);
            for (int i = 0; i < 16; i++) {
                var pos = new BlockPos(chunkPos.getMinBlockX() + i % 4 * 3, tag.getInt("MaterialTestY"),
                        chunkPos.getMinBlockZ() + i / 4 * 3);
                String id = RepresentativeMaterialGameTests.MATERIALS.get(i / 2)
                        + (file.equals("placed") && i % 2 == 0 ? "_wall" : "_floor");
                helper.assertTrue(chunk.getBlockState(pos).is(RelicContent.block(id)),
                        "別JVMで旧ID/再設置状態が変化: " + file + "/" + id);
            }
        }
        AshenFrontierCore.LOGGER.info("V1_RESTART snapshots=2 retained_blocks=32 separate_jvm=true");
        helper.succeed();
    }
    @GameTest(template = "empty")
    public static void paneConnectionsWaterAndLegacyFacingSurviveAnotherJvm(GameTestHelper helper) throws Exception {
        var path = Path.of(System.getProperty("ashen_frontier.materialRestartDirectory"), "panes.nbt");
        var tag = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
        var level = helper.getLevel();
        var pos = new ChunkPos(tag.getInt("xPos"), tag.getInt("zPos"));
        var chunk = ChunkSerializer.read(level, level.getPoiManager(),
                new RegionStorageInfo("pane_test", level.dimension(), "chunk"), pos, tag);
        var expected = tag.getList("ExpectedPanes", Tag.TAG_COMPOUND);
        helper.assertTrue(expected.size() == 144, "新窓128と旧facing16状態を別JVMへ保存");
        for (int i = 0; i < expected.size(); i++) {
            var entry = expected.getCompound(i);
            var state = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), entry.getCompound("state"));
            helper.assertTrue(chunk.getBlockState(new BlockPos(entry.getInt("x"), entry.getInt("y"), entry.getInt("z"))) == state,
                    "別JVMで四方接続/水/旧facingが変化: " + state);
        }
        AshenFrontierCore.LOGGER.info("V3_RESTART retained_states=144 separate_jvm=true");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void directionalRuinsKeepAllFacingValuesAcrossAnotherJvm(GameTestHelper helper) throws Exception {
        var tag = NbtIo.readCompressed(Path.of(System.getProperty("ashen_frontier.materialRestartDirectory"), "directional-ruins.nbt"),
                NbtAccounter.unlimitedHeap());
        var level = helper.getLevel();
        var pos = new ChunkPos(tag.getInt("xPos"), tag.getInt("zPos"));
        var chunk = ChunkSerializer.read(level, level.getPoiManager(),
                new RegionStorageInfo("directional_ruin_test", level.dimension(), "chunk"), pos, tag);
        var expected = tag.getList("ExpectedDirectional", Tag.TAG_COMPOUND);
        helper.assertTrue(expected.size() == 90, "15材の6facingを別JVMへ保存");
        int horizontal = 0;
        for (int i = 0; i < expected.size(); i++) {
            var row = expected.getCompound(i);
            var state = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), row.getCompound("state"));
            var actual = chunk.getBlockState(new BlockPos(row.getInt("x"), row.getInt("y"), row.getInt("z")));
            helper.assertTrue(actual == state, "別JVMで欠損材のfacingが変化: " + state);
            if (state.getValue(net.minecraft.world.level.block.DirectionalBlock.FACING).getAxis().isHorizontal()) horizontal++;
        }
        helper.assertTrue(horizontal == 60, "既存4値を15材で維持");
        AshenFrontierCore.LOGGER.info("MESH_RESTART states=90 old_facing=60 separate_jvm=true");
        helper.succeed();
    }

}
