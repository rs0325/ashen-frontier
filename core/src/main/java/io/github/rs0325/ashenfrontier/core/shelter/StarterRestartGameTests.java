package io.github.rs0325.ashenfrontier.core.shelter;

import com.mojang.authlib.GameProfile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("ashen_frontier_starter_restart")
@PrefixGameTestTemplate(false)
public final class StarterRestartGameTests {
    @GameTest(template="empty")
    public static void savedReceiptSurvivesAnotherJvm(GameTestHelper h) throws Exception {
        var lines=Files.readAllLines(Path.of(System.getProperty("ashen_frontier.starterRestartFile")),StandardCharsets.UTF_8);
        var id=UUID.fromString(lines.getFirst());
        var storage=new DimensionDataStorage(Path.of(lines.get(1)).toFile(),DataFixers.getDataFixer(),h.getLevel().registryAccess());
        var saved=storage.get(new SavedData.Factory<>(
                ()->{throw new AssertionError("再起動で受領履歴を初期化しません");},StarterLedger::load,null),StarterLedger.ID);
        h.assertTrue(saved!=null,"前のJVMの標準保存がありません");
        for(var entry:StarterPackage.data().items())
            h.assertTrue(saved.received(id,StarterPackage.data().version(),entry.key())==entry.count(),"再起動で受領量が変わりました: "+entry.key());
        h.getLevel().getServer().overworld().getDataStorage().set(StarterLedger.ID,saved);
        var player=new FakePlayer(h.getLevel(),new GameProfile(id,"starter-restarted"));
        var place=new Shelter.Location("earth_002","starter-test",BlockPos.ZERO,BlockPos.ZERO,BlockPos.ZERO);
        h.assertTrue(Shelter.claim(player,place,-1)==0,"別JVMで受領済み物資を再配布しました");
        h.succeed();
    }
}
