package io.github.rs0325.ashenfrontier.survival;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.equipment.HandEquipment;
import java.util.ArrayList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(AshenFrontierSurvival.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SurvivalPerformanceGameTests {
    @GameTest(template="empty",templateNamespace=AshenFrontierSurvival.MOD_ID,timeoutTicks=400,batch="performance_124")
    public static void combinedRealWeatherRoomsStationsAndPhysiology(GameTestHelper h) throws Exception {
        var people=new ArrayList<SurvivalGameTests.Person>();long[] due=new long[4];int[] intakes={0},passIntakes={0},measuredIntakes={0};
        String measurement="physiology_weather_rooms_stations";
        try {
            io.github.rs0325.ashenfrontier.climate.EnvironmentPerformanceGameTests.runWorkload(h,(level,players)->{
                if(people.isEmpty())for(int n=0;n<4;n++) {
                    var person=new SurvivalGameTests.Person(level,players.get(n).blockPosition(),"load124_"+n);
                    person.player.setItemSlot(EquipmentSlot.HEAD,new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("padded_hood"))));
                    person.player.setItemSlot(EquipmentSlot.CHEST,new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("padded_work_coat"))));
                    person.player.setItemSlot(EquipmentSlot.LEGS,new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("padded_trousers"))));
                    person.player.setItemSlot(EquipmentSlot.FEET,new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("work_boots"))));
                    HandEquipment.set(person.player,new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("protective_gloves"))));
                    person.runtime.onEquipmentChanged();
                    people.add(person);
                }
                long bodyStart=System.nanoTime();
                long deadline=bodyStart+Math.min(100_000,io.github.rs0325.ashenfrontier.core.environment.EnvironmentBudget.remaining(level));
                if(level.getGameTime()==2500)for(var person:people) {
                    var runtime=person.runtime;
                    com.mojang.logging.LogUtils.getLogger().info("M3-124 body cursor={} observed={} queue={} head={} remaining={}",
                            runtime.data.cursor,runtime.data.observed,runtime.data.frames.size(),
                            io.github.rs0325.ashenfrontier.climate.room.RoomAir.get(level).sample(person.player.blockPosition().above(),
                            runtime.data.cursor).status(),io.github.rs0325.ashenfrontier.core.environment.EnvironmentBudget.remaining(level));
                }
                int start=(int)(level.getGameTime()%4);
                for(int k=0;k<4;k++) {
                    int n=(start+k)%4;var person=people.get(n);
                    if(level.getGameTime()%200==100&&person.runtime.data.body.energy<20e6) {
                        person.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,IntakeGameTests.food("canned_food",1,level.getGameTime()));
                        if(IntakeGameTests.action(person,io.github.rs0325.ashenfrontier.core.food.FoodUse.Action.START)
                                &&IntakeGameTests.action(person,io.github.rs0325.ashenfrontier.core.food.FoodUse.Action.FINISH)) {
                            intakes[0]++;passIntakes[0]++;if(level.getGameTime()>500)measuredIntakes[0]++;
                        }
                    }
                    if(level.getGameTime()>=due[n]) {
                        person.runtime.work(deadline,8);due[n]=level.getGameTime()+(person.runtime.pending?1:20);
                    }
                }
                io.github.rs0325.ashenfrontier.core.environment.EnvironmentBudget.charge(level,System.nanoTime()-bodyStart);
                if(level.getGameTime()==2500)com.mojang.logging.LogUtils.getLogger().info(
                        "M3-125 measured test={} intake_servings={}",measurement,measuredIntakes[0]);
            },measurement,()->{
                try {
                    for(var person:people)h.assertTrue(person.runtime.data.cursor>=1900,"実環境で生理も継続前進する cursor="+person.runtime.data.cursor);
                    h.assertTrue(passIntakes[0]>=1,"各passの統合負荷に実際に確定した摂取が含まれる count="+passIntakes[0]);
                } finally {
                    people.forEach(SurvivalGameTests.Person::close);people.clear();
                    java.util.Arrays.fill(due,0);passIntakes[0]=0;measuredIntakes[0]=0;
                }
            });
            h.assertTrue(intakes[0]>=4,"統合負荷に実際に確定した摂取が含まれる count="+intakes[0]);
            com.mojang.logging.LogUtils.getLogger().info("M3-125 integrated actual_intakes={}",intakes[0]);
        } finally { people.forEach(SurvivalGameTests.Person::close); }
        h.succeed();
    }
}
