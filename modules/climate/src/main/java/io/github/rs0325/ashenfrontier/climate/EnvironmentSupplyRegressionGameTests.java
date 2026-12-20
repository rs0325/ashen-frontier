package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.climate.room.RoomAir;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentBudget;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

@GameTestHolder(AshenFrontierClimate.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EnvironmentSupplyRegressionGameTests {
    @GameTest(template="empty",templateNamespace=AshenFrontierClimate.MOD_ID,timeoutTicks=400,batch="environment_supply_298")
    @SuppressWarnings("unchecked")
    public static void confirmedWeatherFramesDoNotRecomputeOnBoundaryCrossing(GameTestHelper h) throws Exception {
        try(var f=new EnvironmentConnectionGameTests.Fixture(h)) {
            var rooms=RoomAir.get(f.level);
            var provider=EnvironmentProvider.get(f.level);
            List<BlockPos> positions=List.of(f.pos,f.pos.offset(1,0,0),f.pos.offset(0,0,1));
            for(var p:positions)rooms.sample(p.above(),0);
            for(int n=0;n<2000;n++) {
                boolean allReady=true;
                for(var p:positions)if(!rooms.sample(p.above(),0).confirmed())allReady=false;
                if(allReady)break;
                rooms.work();
                provider.work(Long.MAX_VALUE,8192);
            }
            for(int tick=1;tick<=2400;tick++) {
                f.clock.setGameTime(tick);
                EnvironmentBudget.beginTick(f.level.getServer());
                WeatherService.work(f.level);
            }
            h.assertTrue(WeatherStore.get(f.level).current.tick()==2400,
                    "WeatherService.workが2400 tickまで確定済み: "+WeatherStore.get(f.level).current.tick());

            f.clock.setGameTime(2401);
            var activeField=EnvironmentProvider.class.getDeclaredField("activeJobs");activeField.setAccessible(true);
            var pendingField=EnvironmentProvider.class.getDeclaredField("pendingJobs");pendingField.setAccessible(true);
            var activeJobs=(Collection<?>)activeField.get(provider);
            var pendingJobs=(Collection<?>)pendingField.get(provider);

            long[][] ranges={{401,601},{1001,1201},{1601,1801},{2201,2401}};
            List<List<EnvironmentSample>> immediate=new ArrayList<>();
            for(var range:ranges) {
                for(var p:positions) {
                    var samples=EnvironmentQuery.samples(f.level,p,range[0],range[1]);
                    h.assertTrue(samples.isPresent(),
                            "確定済み気象フレームで境界跨ぎ照会が即座に応答する pos="+p+" range="+range[0]+".."+range[1]);
                    immediate.add(samples.get());
                }
            }
            h.assertTrue(activeJobs.isEmpty()&&pendingJobs.isEmpty(),
                    "確定済みフレーム同期後は新規再生Jobを生成しない active="+activeJobs.size()+" pending="+pendingJobs.size());

            var checkpointsField=EnvironmentProvider.class.getDeclaredField("checkpoints");checkpointsField.setAccessible(true);
            var observationsField=EnvironmentProvider.class.getDeclaredField("observations");observationsField.setAccessible(true);
            var frameRowsField=EnvironmentProvider.class.getDeclaredField("frameRows");frameRowsField.setAccessible(true);
            var boundariesField=EnvironmentProvider.class.getDeclaredField("boundaries");boundariesField.setAccessible(true);
            ((TreeMap<?,?>)checkpointsField.get(provider)).clear();
            ((Map<?,?>)observationsField.get(provider)).clear();
            ((Map<?,?>)frameRowsField.get(provider)).clear();
            ((Map<?,?>)boundariesField.get(provider)).clear();
            int idx=0;
            for(var range:ranges) {
                for(var p:positions) {
                    List<EnvironmentSample> replayed=null;
                    for(int n=0;n<20000;n++) {
                        var samples=EnvironmentQuery.samples(f.level,p,range[0],range[1]);
                        if(samples.isPresent()) { replayed=samples.get();break; }
                        provider.work(Long.MAX_VALUE,8192);
                        rooms.work();
                    }
                    h.assertTrue(replayed!=null&&replayed.equals(immediate.get(idx)),
                            "同期フレーム応答が一般再生経路と完全一致 idx="+idx);
                    idx++;
                }
            }
        }
        h.succeed();
    }

    @GameTest(template="empty",templateNamespace=AshenFrontierClimate.MOD_ID,timeoutTicks=400,batch="environment_supply_298")
    @SuppressWarnings("unchecked")
    public static void sharedStepsAndJobAddPreserveProgressWithoutDuplicateCells(GameTestHelper h) throws Exception {
        List<BlockPos> positions=new ArrayList<>();
        List<List<EnvironmentSample>> concurrentResults=new ArrayList<>();
        try(var f=new EnvironmentConnectionGameTests.Fixture(h)) {
            var rooms=RoomAir.get(f.level);
            var provider=EnvironmentProvider.get(f.level);
            for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)positions.add(f.pos.offset(dx,0,dz));
            for(int dx=-1;dx<=1;dx++)positions.add(f.pos.offset(dx,1,0));
            for(var p:positions)rooms.sample(p.above(),0);
            for(int n=0;n<2000;n++) {
                boolean allReady=true;
                for(var p:positions)if(!rooms.sample(p.above(),0).confirmed())allReady=false;
                if(allReady)break;
                rooms.work();
                provider.work(Long.MAX_VALUE,8192);
            }
            f.clock.setGameTime(1200);
            h.assertTrue(WeatherStore.get(f.level).current.tick()==0,"未キャッシュの過去区間を前提とする");

            var jobsField=EnvironmentProvider.class.getDeclaredField("jobs");jobsField.setAccessible(true);
            var pendingField=EnvironmentProvider.class.getDeclaredField("pendingJobs");pendingField.setAccessible(true);
            var jobsMap=(Map<?,?>)jobsField.get(provider);
            var pendingJobs=(Collection<?>)pendingField.get(provider);

            // 1) 座標0で [0, 601] を開始し、128セル分だけ途中計算させる
            h.assertTrue(EnvironmentQuery.samples(f.level,positions.get(0),0,601).isEmpty(),"未計算区間は保留");
            provider.work(Long.MAX_VALUE,128);
            h.assertTrue(pendingJobs.size()==1,"開始直後の未完了Jobは1件: "+pendingJobs.size());
            var firstJob=pendingJobs.iterator().next();
            var cursorField=firstJob.getClass().getDeclaredField("cursor");cursorField.setAccessible(true);
            var firstCursor=(WeatherReplay)cursorField.get(firstJob);
            h.assertTrue(firstCursor.work!=null&&firstCursor.work.cursor==128,
                    "途中ステップが128セル進行済み: "+(firstCursor.work==null?-1:firstCursor.work.cursor));
            var initialStep=firstCursor.work;

            // 2) 座標1を同一範囲 [0, 601] に合流させる（Job.addで進行中Stepが破棄されないこと）
            h.assertTrue(EnvironmentQuery.samples(f.level,positions.get(1),0,601).isEmpty(),"合流時も保留");
            var afterAddCursor=(WeatherReplay)cursorField.get(firstJob);
            h.assertTrue(afterAddCursor.work==initialStep&&afterAddCursor.work.cursor==128,
                    "Job.add合流で進行中ステップの計算済みセルを破棄しない: "+(afterAddCursor.work==null?-1:afterAddCursor.work.cursor));

            // 3) 座標2..11で終了時刻が1 tickずつ増える [0, 602]..[0, 611] を同時投入
            for(int i=2;i<12;i++) {
                EnvironmentQuery.samples(f.level,positions.get(i),0,600+i);
            }

            // 4) 32セル刻みで全Jobを完了させ、生成されたWeatherModel.Step数と計算セル総数を計測
            var stepMaxCursor=new IdentityHashMap<WeatherModel.Step,Integer>();
            stepMaxCursor.put(initialStep,initialStep.cursor);
            for(int iter=0;iter<2000;iter++) {
                boolean allDone=true;
                for(int i=0;i<12;i++) {
                    long to=i<2?601:600+i;
                    if(EnvironmentQuery.samples(f.level,positions.get(i),0,to).isEmpty())allDone=false;
                }
                if(allDone)break;
                provider.work(Long.MAX_VALUE,32);
                for(var job:jobsMap.values()) {
                    var c=(WeatherReplay)cursorField.get(job);
                    if(c!=null&&c.work!=null) {
                        stepMaxCursor.merge(c.work,c.work.cursor,Math::max);
                    }
                }
                rooms.work();
            }
            for(int i=0;i<12;i++) {
                long to=i<2?601:600+i;
                var samples=EnvironmentQuery.samples(f.level,positions.get(i),0,to);
                h.assertTrue(samples.isPresent(),"全12座標が有限仕事で完了 pos="+i);
                concurrentResults.add(samples.get());
            }
            long totalComputedCells=0;
            for(var entry:stepMaxCursor.entrySet()) {
                totalComputedCells+=Math.max(entry.getValue(),entry.getKey().cursor);
            }
            h.assertTrue(stepMaxCursor.size()==1&&totalComputedCells==WeatherFrame.CELLS,
                    "単一気象ステップ(600)の重複計算がない steps="+stepMaxCursor.size()+" cells="+totalComputedCells);
        }

        // 5) 単一座標ごとの独立計算結果と完全一致することを確認
        try(var f=new EnvironmentConnectionGameTests.Fixture(h)) {
            var rooms=RoomAir.get(f.level);
            var provider=EnvironmentProvider.get(f.level);
            for(var p:positions)rooms.sample(p.above(),0);
            for(int n=0;n<2000;n++) {
                boolean allReady=true;
                for(var p:positions)if(!rooms.sample(p.above(),0).confirmed())allReady=false;
                if(allReady)break;
                rooms.work();
                provider.work(Long.MAX_VALUE,8192);
            }
            f.clock.setGameTime(1200);
            for(int i=0;i<12;i++) {
                long to=i<2?601:600+i;
                List<EnvironmentSample> expected=null;
                for(int n=0;n<20000;n++) {
                    var samples=EnvironmentQuery.samples(f.level,positions.get(i),0,to);
                    if(samples.isPresent()) { expected=samples.get();break; }
                    provider.work(Long.MAX_VALUE,8192);
                    rooms.work();
                }
                h.assertTrue(expected!=null&&expected.equals(concurrentResults.get(i)),
                        "共有ステップ結果が独立計算と完全一致 pos="+i);
            }
        }
        h.succeed();
    }

    @GameTest(template="empty",templateNamespace=AshenFrontierClimate.MOD_ID,timeoutTicks=400,batch="environment_supply_298")
    @SuppressWarnings("unchecked")
    public static void sharedStepJoinNearCompletionMatchesIndependentSamples(GameTestHelper h) throws Exception {
        BlockPos posA=new BlockPos(-8500,70,-8192);
        BlockPos posB=posA.offset(0,130,0);
        List<EnvironmentSample> joinedB;
        try(var f=new EnvironmentConnectionGameTests.Fixture(h)) {
            var rooms=RoomAir.get(f.level);
            var provider=EnvironmentProvider.get(f.level);
            rooms.sample(posA.above(),0);rooms.sample(posB.above(),0);
            for(int n=0;n<2000;n++) {
                if(rooms.sample(posA.above(),0).confirmed()&&rooms.sample(posB.above(),0).confirmed())break;
                rooms.work();provider.work(Long.MAX_VALUE,8192);
            }
            h.assertTrue(rooms.sample(posA.above(),0).confirmed()&&rooms.sample(posB.above(),0).confirmed(),
                    "posA/posBの初期観測が確定する");
            f.clock.setGameTime(602);
            h.assertTrue(EnvironmentQuery.samples(f.level,posA,0,601).isEmpty(),"JobA開始時は保留");
            // 共有Step(0->600)をちょうど4064セル(残り32セル)まで進める
            provider.work(Long.MAX_VALUE,4064);
            var pendingField=EnvironmentProvider.class.getDeclaredField("pendingJobs");pendingField.setAccessible(true);
            var jobA=((Collection<?>)pendingField.get(provider)).iterator().next();
            var cursorField=jobA.getClass().getDeclaredField("cursor");cursorField.setAccessible(true);
            var cursorA=(WeatherReplay)cursorField.get(jobA);
            h.assertTrue(cursorA.work!=null&&cursorA.work.cursor==4064,
                    "JobAの共有Stepが4064セルに到達: "+(cursorA.work==null?-1:cursorA.work.cursor));

            // 残り32セル時点で別範囲JobB([0, 602])を投入し、JobBに共有Stepの残りを完了させる
            h.assertTrue(EnvironmentQuery.samples(f.level,posB,0,602).isEmpty(),"JobB投入時は保留");
            var activeField=EnvironmentProvider.class.getDeclaredField("activeJobs");activeField.setAccessible(true);
            var activeJobs=(java.util.ArrayDeque<?>)activeField.get(provider);
            // JobBが先に残り32セルを完了できるよう末尾のJobBを先頭へ移して完了させる
            var jobB=activeJobs.removeLast();
            ((java.util.ArrayDeque<Object>)activeJobs).addFirst(jobB);
            var doneField=jobB.getClass().getDeclaredField("done");doneField.setAccessible(true);
            for(int n=0;n<2000&&!doneField.getBoolean(jobB);n++) {
                provider.work(Long.MAX_VALUE,32);
                rooms.work();
            }
            h.assertTrue(doneField.getBoolean(jobB),"JobBが完了する");
            // 64フレーム追い出し等でfromFramesがミスしてJobB.rowsから返る経路を検証する
            var checkpointsField=EnvironmentProvider.class.getDeclaredField("checkpoints");checkpointsField.setAccessible(true);
            var frameRowsField=EnvironmentProvider.class.getDeclaredField("frameRows");frameRowsField.setAccessible(true);
            ((TreeMap<?,?>)checkpointsField.get(provider)).remove(0L);
            ((Map<?,?>)frameRowsField.get(provider)).clear();
            List<EnvironmentSample> resultB=null;
            for(int n=0;n<2000;n++) {
                var samples=EnvironmentQuery.samples(f.level,posB,0,602);
                if(samples.isPresent()) { resultB=samples.get();break; }
                rooms.work();
            }
            h.assertTrue(resultB!=null&&resultB.size()>=2,
                    "JobBが全区間を返す result="+(resultB==null?"null":"size="+resultB.size()));
            joinedB=resultB;
        }
        try(var f=new EnvironmentConnectionGameTests.Fixture(h)) {
            var rooms=RoomAir.get(f.level);
            var provider=EnvironmentProvider.get(f.level);
            rooms.sample(posB.above(),0);
            for(int n=0;n<2000;n++) {
                if(rooms.sample(posB.above(),0).confirmed())break;
                rooms.work();provider.work(Long.MAX_VALUE,8192);
            }
            f.clock.setGameTime(602);
            List<EnvironmentSample> independentB=null;
            for(int n=0;n<20000;n++) {
                var samples=EnvironmentQuery.samples(f.level,posB,0,602);
                if(samples.isPresent()) { independentB=samples.get();break; }
                provider.work(Long.MAX_VALUE,8192);
                rooms.work();
            }
            h.assertTrue(independentB!=null&&independentB.equals(joinedB),
                    "cursor==4064合流時の全行が独立計算と完全一致 joined="+joinedB+" independent="+independentB);
        }
        h.succeed();
    }

    @GameTest(template="empty",templateNamespace=AshenFrontierClimate.MOD_ID,timeoutTicks=400,batch="environment_supply_298")
    @SuppressWarnings("unchecked")
    public static void delayedWeatherStoreClockSyncInvalidatesStaleJobsAndResyncs(GameTestHelper h) throws Exception {
        List<EnvironmentSample> afterSync;
        try(var f=new EnvironmentConnectionGameTests.Fixture(h)) {
            var rooms=RoomAir.get(f.level);
            var provider=EnvironmentProvider.get(f.level);
            f.ready(h,0,0);
            for(int tick=1;tick<=600;tick++) {
                f.clock.setGameTime(tick);
                EnvironmentBudget.beginTick(f.level.getServer());
                WeatherService.work(f.level);
            }
            h.assertTrue(WeatherStore.get(f.level).current.tick()==600,"600 tickまで同期済み");
            h.assertTrue(EnvironmentQuery.samples(f.level,f.pos,0,600).isPresent(),"同期済みフレームで応答");

            // 1) ClimateClockだけ先に日長変更（600と800の2回変更し、WeatherStore.clock()反映前にEnvironmentProviderを動かす）
            var clock=ClimateClock.get(f.level);
            h.assertTrue(clock.changeDayLength(600,12000),"600 tickで日長変更1");
            f.clock.setGameTime(1200);
            // 反映前の状態で照会し、旧日長のJob/キャッシュを作らせる
            for(int n=0;n<20000;n++) {
                if(EnvironmentQuery.samples(f.level,f.pos,600,1200).isPresent())break;
                provider.work(Long.MAX_VALUE,8192);rooms.work();
            }
            // 2) WeatherService.workでWeatherStore.clock()を遅延反映させる
            EnvironmentBudget.beginTick(f.level.getServer());
            WeatherService.work(f.level);
            // 3) 反映後の照会が旧日長キャッシュを返さず新日長へ再計算・再同期されること
            List<EnvironmentSample> resynced=null;
            for(int n=0;n<20000;n++) {
                var samples=EnvironmentQuery.samples(f.level,f.pos,600,1200);
                if(samples.isPresent()) { resynced=samples.get();break; }
                provider.work(Long.MAX_VALUE,8192);rooms.work();
            }
            h.assertTrue(resynced!=null,"WeatherStore反映後に再計算・再同期で応答");
            afterSync=resynced;

            // 4) 複数回の連続変更(1200と1400)が未反映のままrefreshVersionsが走っても1200以降がすべて失効すること
            f.clock.setGameTime(1800);
            for(int n=0;n<20000;n++) {
                if(EnvironmentQuery.samples(f.level,f.pos,1200,1800).isPresent())break;
                provider.work(Long.MAX_VALUE,8192);rooms.work();
            }
            h.assertTrue(clock.changeDayLength(1200,18000),"1200 tickで日長変更2");
            h.assertTrue(clock.changeDayLength(1400,24000),"1400 tickで日長変更3");
            WeatherStore.get(f.level).clock(clock.history(),clock.revision(),1200);
            var checkpointsField=EnvironmentProvider.class.getDeclaredField("checkpoints");checkpointsField.setAccessible(true);
            var checkpoints=(TreeMap<Long,WeatherFrame>)checkpointsField.get(provider);
            provider.work(Long.MAX_VALUE,32);
            h.assertTrue(checkpoints.tailMap(1200L,true).isEmpty(),
                    "連続変更時の最小境界(1200)以降のcheckpointがすべて失効する tail="+checkpoints.tailMap(1200L,true).keySet());
        }
        // 新規Fixtureで最初から600 tickに日長変更した独立計算結果と完全一致
        try(var f=new EnvironmentConnectionGameTests.Fixture(h)) {
            f.ready(h,0,0);
            var clock=ClimateClock.get(f.level);
            h.assertTrue(clock.changeDayLength(600,12000),"独立Fixtureで日長変更");
            WeatherStore.get(f.level).clock(clock.history(),clock.revision(),600);
            f.clock.setGameTime(1200);
            var expected=f.ready(h,600,1200);
            h.assertTrue(expected.equals(afterSync),
                    "遅延WeatherStore.clock反映後の結果が独立計算と完全一致 actual="+afterSync+" expected="+expected);
        }
        h.succeed();
    }

    @GameTest(template="empty",templateNamespace=AshenFrontierClimate.MOD_ID,timeoutTicks=400,batch="environment_supply_298")
    @SuppressWarnings("unchecked")
    public static void jobAddBranchesPreserveCorrectRowsAndNonFixedLevelWorkIsSafe(GameTestHelper h) throws Exception {
        // 1) 非FixedMapのServerLevelでEnvironmentProvider.workが例外を投げないこと
        var nonFixed=EnvironmentProvider.get(h.getLevel());
        try {
            nonFixed.work(Long.MAX_VALUE,32);
        } finally {
            EnvironmentProvider.detach(h.getLevel());
        }

        // 2) Job.add の残り分岐(acknowledged == from / terminal処理中 / done後再開)で全位置が独立計算と一致
        BlockPos p0=new BlockPos(-8500,70,-8192);
        BlockPos p1=p0.offset(1,0,0);
        BlockPos p2=p0.offset(0,0,1);
        BlockPos p3=p0.offset(1,0,1);
        List<EnvironmentSample> s1,s2,s3;
        try(var f=new EnvironmentConnectionGameTests.Fixture(h)) {
            var rooms=RoomAir.get(f.level);
            var provider=EnvironmentProvider.get(f.level);
            for(var p:List.of(p0,p1,p2,p3))rooms.sample(p.above(),0);
            for(int n=0;n<2000;n++) {
                if(rooms.sample(p0.above(),0).confirmed()&&rooms.sample(p1.above(),0).confirmed()
                        &&rooms.sample(p2.above(),0).confirmed()&&rooms.sample(p3.above(),0).confirmed())break;
                rooms.work();provider.work(Long.MAX_VALUE,8192);
            }
            f.clock.setGameTime(1200);
            var jobsField=EnvironmentProvider.class.getDeclaredField("jobs");jobsField.setAccessible(true);
            var pendingField=EnvironmentProvider.class.getDeclaredField("pendingJobs");pendingField.setAccessible(true);

            // 分岐A: !terminal && cursor.acknowledged == range.from で合流
            h.assertTrue(EnvironmentQuery.samples(f.level,p0,0,1200).isEmpty(),"p0開始時は保留");
            var job=((Collection<?>)pendingField.get(provider)).iterator().next();
            var cursorField=job.getClass().getDeclaredField("cursor");cursorField.setAccessible(true);
            var terminalField=job.getClass().getDeclaredField("terminal");terminalField.setAccessible(true);
            var doneField=job.getClass().getDeclaredField("done");doneField.setAccessible(true);
            var beforeAddA=cursorField.get(job);
            h.assertTrue(((WeatherReplay)beforeAddA).acknowledged==0,"分岐A: acknowledged == from");
            h.assertTrue(EnvironmentQuery.samples(f.level,p1,0,1200).isEmpty(),"p1合流時も保留");
            h.assertTrue(cursorField.get(job)==beforeAddA,"分岐Aでcursorを維持");

            // 分岐B: terminal == true 処理中に合流（fromFramesで既確定区間を補完しterminal cursorを維持）
            for(int n=0;n<5000&&!terminalField.getBoolean(job);n++)provider.work(Long.MAX_VALUE,32);
            h.assertTrue(terminalField.getBoolean(job)&&!doneField.getBoolean(job),"分岐B: terminal処理中に到達");
            var beforeAddB=cursorField.get(job);
            var addMethod=job.getClass().getDeclaredMethod("add",BlockPos.class);addMethod.setAccessible(true);
            addMethod.invoke(job,p2.above());
            h.assertTrue(cursorField.get(job)==beforeAddB&&terminalField.getBoolean(job),"分岐Bでterminal cursorを維持");

            // 完了させる
            for(int n=0;n<5000&&!doneField.getBoolean(job);n++)provider.work(Long.MAX_VALUE,32);
            h.assertTrue(doneField.getBoolean(job),"p0..p2のJobが完了");

            // 分岐C: done == true 後に checkpoints を消した状態から p3 を合流して再開
            var checkpointsField=EnvironmentProvider.class.getDeclaredField("checkpoints");checkpointsField.setAccessible(true);
            var frameRowsField=EnvironmentProvider.class.getDeclaredField("frameRows");frameRowsField.setAccessible(true);
            ((TreeMap<?,?>)checkpointsField.get(provider)).clear();
            ((Map<?,?>)frameRowsField.get(provider)).clear();
            h.assertTrue(EnvironmentQuery.samples(f.level,p3,0,1200).isEmpty(),"分岐C: done後再開で保留");
            h.assertTrue(!doneField.getBoolean(job),"分岐C: Jobが再キューされる");
            for(int n=0;n<20000&&!doneField.getBoolean(job);n++) {
                provider.work(Long.MAX_VALUE,8192);rooms.work();
            }
            for(long t:new long[]{599,600,1199,1200}) {
                for(int n=0;n<2000&&!rooms.sample(p1.above(),t).confirmed();n++)rooms.work();
            }
            ((TreeMap<?,?>)checkpointsField.get(provider)).remove(0L);
            ((Map<?,?>)frameRowsField.get(provider)).clear();
            var dataMethod=EnvironmentProvider.class.getDeclaredMethod("data",BlockPos.class,long.class,long.class);
            dataMethod.setAccessible(true);
            var rowsField=job.getClass().getDeclaredField("rows");rowsField.setAccessible(true);
            var jobRows=(Map<?,?>)rowsField.get(job);
            for(var p:List.of(p1,p2,p3)) {
                var returned=((java.util.Optional<?>)dataMethod.invoke(provider,p.above(),0L,1200L)).orElseThrow();
                h.assertTrue(returned==jobRows.get(p.above()),"fromFramesではなくjob.rowsから返る pos="+p);
            }
            ((Map<?,?>)frameRowsField.get(provider)).clear();
            s1=EnvironmentQuery.samples(f.level,p1,0,1200).orElseThrow();
            s2=EnvironmentQuery.samples(f.level,p2,0,1200).orElseThrow();
            s3=EnvironmentQuery.samples(f.level,p3,0,1200).orElseThrow();
        }
        try(var f=new EnvironmentConnectionGameTests.Fixture(h)) {
            var rooms=RoomAir.get(f.level);
            var provider=EnvironmentProvider.get(f.level);
            for(var p:List.of(p1,p2,p3))rooms.sample(p.above(),0);
            for(int n=0;n<2000;n++) {
                if(rooms.sample(p1.above(),0).confirmed()&&rooms.sample(p2.above(),0).confirmed()&&rooms.sample(p3.above(),0).confirmed())break;
                rooms.work();provider.work(Long.MAX_VALUE,8192);
            }
            f.clock.setGameTime(1200);
            for(var entry:List.of(Map.entry(p1,s1),Map.entry(p2,s2),Map.entry(p3,s3))) {
                List<EnvironmentSample> expected=null;
                for(int n=0;n<20000;n++) {
                    var samples=EnvironmentQuery.samples(f.level,entry.getKey(),0,1200);
                    if(samples.isPresent()) { expected=samples.get();break; }
                    provider.work(Long.MAX_VALUE,8192);rooms.work();
                }
                h.assertTrue(expected!=null&&expected.equals(entry.getValue()),
                        "Job.add分岐結果が独立計算と完全一致 pos="+entry.getKey());
            }
        }
        h.succeed();
    }

    @GameTest(template="empty",templateNamespace=AshenFrontierClimate.MOD_ID,timeoutTicks=400,batch="environment_supply_298")
    @SuppressWarnings("unchecked")
    public static void weatherServicePreTickRunsBeforeNormalEnvironmentProviderLoad(GameTestHelper h) throws Exception {
        // 実際の ServerTickEvent.Pre を投稿し、EnvironmentProvider に0.18 ms超の過去再生負荷がある状態でも
        // WeatherService::tick(HIGH) が先に前進して600 tick境界で遅れないことを検証する。
        try(var f=new EnvironmentConnectionGameTests.Fixture(h)) {
            var server=h.getLevel().getServer();
            var levelsField=MinecraftServer.class.getDeclaredField("levels");
            levelsField.setAccessible(true);
            var levels=(Map<ResourceKey<Level>,ServerLevel>)levelsField.get(server);
            var originalOverworld=levels.get(Level.OVERWORLD);

            // まず600 tickまで通常進行し、その後 checkpoints をクリアして [0, 600] の未キャッシュ過去再生負荷(4096セル > 0.18 ms)を積む
            for(int tick=1;tick<=600;tick++) {
                f.clock.setGameTime(tick);
                EnvironmentBudget.beginTick(server);
                WeatherService.work(f.level);
            }
            h.assertTrue(WeatherStore.get(f.level).current.tick()==600,"初期600 tick確定済み");
            var provider=EnvironmentProvider.get(f.level);
            var checkpointsField=EnvironmentProvider.class.getDeclaredField("checkpoints");checkpointsField.setAccessible(true);
            var frameRowsField=EnvironmentProvider.class.getDeclaredField("frameRows");frameRowsField.setAccessible(true);
            var jobsField=EnvironmentProvider.class.getDeclaredField("jobs");jobsField.setAccessible(true);
            var byPositionField=EnvironmentProvider.class.getDeclaredField("byPosition");byPositionField.setAccessible(true);
            var pendingJobsField=EnvironmentProvider.class.getDeclaredField("pendingJobs");pendingJobsField.setAccessible(true);
            var syncedField=EnvironmentProvider.class.getDeclaredField("syncedWeatherStep");syncedField.setAccessible(true);
            var dataMethod=EnvironmentProvider.class.getDeclaredMethod("data",BlockPos.class,long.class,long.class);
            dataMethod.setAccessible(true);
            var pendingJobs=(Collection<?>)pendingJobsField.get(provider);

            int[] highSeenWeatherProgress={0};
            long[] providerWorkNanosTotal={0};
            int[] beforeHighCursor={0};
            long[] beforeHighTick={600};
            // HIGHEST直後(HIGH開始前)の気象状態を記録し、HIGH末尾でHIGH段階内の前進のみを厳密に観測する。
            Consumer<ServerTickEvent.Pre> beforeHighProbe=event->{
                var store=WeatherStore.get(f.level);
                beforeHighTick[0]=store.current.tick();
                beforeHighCursor[0]=store.work!=null?store.work.cursor:0;
            };
            Consumer<ServerTickEvent.Pre> highProbe=event->{
                var store=WeatherStore.get(f.level);
                int cur=store.work!=null?store.work.cursor:0;
                if(store.current.tick()>beforeHighTick[0]||cur>beforeHighCursor[0]) {
                    highSeenWeatherProgress[0]++;
                }
            };
            Consumer<ServerTickEvent.Pre> normalBudgetDrain=event->{
                long remaining=EnvironmentBudget.remaining(f.level);
                long usedByNormal=EnvironmentBudget.TARGET_NANOS-remaining;
                if(usedByNormal>0)providerWorkNanosTotal[0]+=usedByNormal;
                if(remaining>0)EnvironmentBudget.charge(f.level,remaining);
            };
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST,beforeHighProbe);
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGH,highProbe);
            NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL,normalBudgetDrain);
            try {
                levels.put(Level.OVERWORLD,f.level);
                for(int tick=601;tick<=1200;tick++) {
                    f.clock.setGameTime(tick);
                    // 負荷が完走したら再投入して0.18ms超の過去再生負荷を維持する
                    if(pendingJobs.isEmpty()) {
                        ((TreeMap<?,?>)checkpointsField.get(provider)).clear();
                        ((Map<?,?>)frameRowsField.get(provider)).clear();
                        ((Map<?,?>)jobsField.get(provider)).clear();
                        ((Map<?,?>)byPositionField.get(provider)).clear();
                        syncedField.setLong(provider,WeatherStore.get(f.level).current.step());
                        dataMethod.invoke(provider,f.pos.above(),0L,600L);
                    }
                    NeoForge.EVENT_BUS.post(new ServerTickEvent.Pre(()->true,server));
                }
            } finally {
                levels.put(Level.OVERWORLD,originalOverworld);
                NeoForge.EVENT_BUS.unregister(beforeHighProbe);
                NeoForge.EVENT_BUS.unregister(highProbe);
                NeoForge.EVENT_BUS.unregister(normalBudgetDrain);
            }
            h.assertTrue(highSeenWeatherProgress[0]>=400,
                    "ServerTickEvent.PreのHIGH段階でWeatherService::tickが先行前進する count="+highSeenWeatherProgress[0]);
            h.assertTrue(providerWorkNanosTotal[0]>180_000L,
                    "EnvironmentProviderの0.18ms超過去再生負荷が実際に実行された nanos="+providerWorkNanosTotal[0]);
            h.assertTrue(WeatherStore.get(f.level).current.tick()==1200,
                    "0.18ms超負荷下でもWeatherServiceの先行計算が1200 tick境界で遅れない current="+WeatherStore.get(f.level).current.tick());
        }
        h.succeed();
    }
}
