package io.github.rs0325.ashenfrontier.core.catalog;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import java.nio.file.Path;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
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
}
