package io.github.rs0325.ashenfrontier.world;

import java.nio.file.Path;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/** 前の検証サーバーが保存した実チャンクを、別JVMの標準Serializerで読み直す。 */
@net.neoforged.neoforge.gametest.GameTestHolder("ashen_frontier_ruin_restart")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public final class GeneralRuinRestartGameTest {
    @GameTest(template="empty",templateNamespace="ashen_frontier_ruin_restart",timeoutTicks=1200)
    public static void collectedChunkSurvivesServerProcessRestart(GameTestHelper helper) throws Exception {
        var tag=NbtIo.readCompressed(Path.of(System.getProperty("ashen_frontier.ruinRestartFile")),NbtAccounter.unlimitedHeap());
        int[] xyz=tag.getIntArray("R2Collected");var p=new BlockPos(xyz[0],xyz[1],xyz[2]);var level=helper.getLevel();
        var chunk=ChunkSerializer.read(level,level.getPoiManager(),new RegionStorageInfo("ruin",level.dimension(),"chunk"),new ChunkPos(p),tag);
        helper.assertTrue(chunk.getBlockState(p).isAir()&&chunk.getPersistedStatus().isOrAfter(ChunkStatus.FEATURES),"別JVMでも回収位置と生成完了を保持");
        var generator=TerrainBasisGameTests.generator(helper);
        generator.applyBiomeDecoration(MajorFacilitiesGameTests.region(helper,chunk,157),chunk,level.structureManager());
        helper.assertTrue(chunk.getBlockState(p).isAir(),"再起動後のFEATURES呼出しで補充しない");
        for(var entry:MajorFacilitiesGameTests.cells(helper,GeneralRuinsGameTests.ruins().getFirst()).entrySet())
            if(new ChunkPos(entry.getKey()).equals(chunk.getPos())&&!entry.getKey().equals(p))
                helper.assertTrue(chunk.getBlockState(entry.getKey())==entry.getValue(),"別JVMでも残存した建材の状態を保持");
        helper.succeed();
    }
}
