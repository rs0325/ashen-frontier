package io.github.rs0325.ashenfrontier.survival;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.shelter.Shelter;
import io.github.rs0325.ashenfrontier.core.shelter.StarterPackage;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("ashen_frontier_major_materials")
@PrefixGameTestTemplate(false)
public final class StarterFoodGameTests {
    @GameTest(template="empty",templateNamespace="ashen_frontier_major_materials")
    public static void initialFoodAndWaterPassProductionIntakeChecks(GameTestHelper h) {
        var p=new FakePlayer(h.getLevel(),new GameProfile(UUID.randomUUID(),"starter-intake"));
        var location=new Shelter.Location("earth_002","intake-test",BlockPos.ZERO,BlockPos.ZERO,BlockPos.ZERO);
        double energy=0,water=0;
        for(var entry:StarterPackage.data().items())if(java.util.Set.of("water","cans","rations").contains(entry.key())) {
            var stack=StarterPackage.issue(entry,location,p.getUUID(),h.getLevel().getGameTime());
            var result=IntakeService.check(p,stack,false);
            h.assertTrue(result.accepted(),"初期配布が本番の摂取規則に適合しません: "+entry.key()+" "+result.reason());
            if(entry.key().equals("water"))water+=stack.get(io.github.rs0325.ashenfrontier.core.catalog.RelicProperties.CONTENT_MASS)*entry.count();
            else {
                energy+=io.github.rs0325.ashenfrontier.core.food.NutritionData.get(stack).orElseThrow().energyJoules()*entry.count();
                h.assertTrue(io.github.rs0325.ashenfrontier.core.food.IntakeRules.lifetime(entry.item())>=5*86400,"初回食品の保存期間が5日未満です");
            }
        }
        h.assertTrue(water==15&&Math.abs(energy-50_800_000)<1,"ロード済みの栄養/容器容量がQ8と不一致です: "+water+"kg / "+energy+"J");
        h.succeed();
    }
}
