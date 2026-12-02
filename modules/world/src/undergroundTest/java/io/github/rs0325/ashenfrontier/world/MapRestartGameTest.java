package io.github.rs0325.ashenfrontier.world;

import java.nio.file.Path;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** 別JVMで保存済み生成器を読み、新プリセットへ追従しないことを検査する。 */
@GameTestHolder("ashen_frontier_map_restart")
@PrefixGameTestTemplate(false)
public final class MapRestartGameTest {
    @GameTest(template="empty",templateNamespace="ashen_frontier_map_restart",timeoutTicks=1200)
    public static void savedVersionsKeepUngeneratedChunks(GameTestHelper helper) throws Exception {
        var saved = NbtIo.readCompressed(Path.of(System.getProperty("ashen_frontier.mapRestartFile")), NbtAccounter.unlimitedHeap());
        var ops = helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
        for (String version : new String[]{"earth_001", "earth_002"}) {
            var entry = saved.getCompound(version);
            var generator = (FixedMapChunkGenerator) ChunkGenerator.CODEC.parse(ops, entry.get("generator")).getOrThrow();
            var record = MapSavedData.decode(entry.getCompound("record"));
            MapSavedData.requireMatch(record, generator.mapVersion());
            helper.assertTrue(record.mapVersion().equals(version), "再起動で旧版/新版が切り替わらない");
            var chunk = TerrainBasisGameTests.chunk(helper, generator, new ChunkPos(-418, -514), helper.getLevel().getChunkSource().randomState());
            helper.assertTrue(TerrainBasisGameTests.hash(chunk) == entry.getLong("chunk_hash"), "再起動後の未生成チャンクも保存版の全列と一致");
        }
        helper.succeed();
    }
}
