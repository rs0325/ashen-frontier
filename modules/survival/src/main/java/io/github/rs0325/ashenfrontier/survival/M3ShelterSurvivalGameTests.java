package io.github.rs0325.ashenfrontier.survival;

import com.mojang.logging.LogUtils;
import io.github.rs0325.ashenfrontier.climate.ClimateClock;
import io.github.rs0325.ashenfrontier.climate.ClimateQuery;
import io.github.rs0325.ashenfrontier.climate.EnvironmentConnectionGameTests;
import io.github.rs0325.ashenfrontier.climate.EnvironmentProvider;
import io.github.rs0325.ashenfrontier.climate.room.RoomAir;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.SoilContamination;
import io.github.rs0325.ashenfrontier.core.catalog.CultivatedCropBlock;
import io.github.rs0325.ashenfrontier.core.catalog.CultivatedCropEntity;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.environment.CombustionEvent;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentBudget;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.equipment.HandEquipment;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodStorage;
import io.github.rs0325.ashenfrontier.core.food.FoodUse;
import io.github.rs0325.ashenfrontier.core.food.IntakeRules;
import io.github.rs0325.ashenfrontier.core.food.SoilBedQuery;
import io.github.rs0325.ashenfrontier.core.medical.InfectionContactEvent;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.research.ResearchProgress;
import io.github.rs0325.ashenfrontier.core.shelter.Shelter;
import io.github.rs0325.ashenfrontier.core.shelter.StarterLedger;
import io.github.rs0325.ashenfrontier.core.shelter.StarterPackage;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import io.github.rs0325.ashenfrontier.core.terminal.TerminalAttachments;
import io.github.rs0325.ashenfrontier.core.time.DayLengthHistory;
import io.github.rs0325.ashenfrontier.core.time.GameTime;
import io.github.rs0325.ashenfrontier.core.water.WaterSources;
import io.github.rs0325.ashenfrontier.core.world.WorldRegionQuery;
import io.github.rs0325.ashenfrontier.world.DynamicWaterSources;
import io.github.rs0325.ashenfrontier.world.FixedMapChunkGenerator;
import io.github.rs0325.ashenfrontier.world.FixedShelter;
import io.github.rs0325.ashenfrontier.world.ShelterSoil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * #131（シェルターからの生存とM3・M4の接続検証）の本番接続GameTest。
 * 24日・6日無雨・2日弱日照・後半12日在庫と4人128面＋40設備＋64室負荷は
 * #113（Tier0LifeCycleTest / Tier0IntegrationGameTests）を正本として共同利用する。
 */
@GameTestHolder(AshenFrontierSurvival.MOD_ID)
@PrefixGameTestTemplate(false)
public final class M3ShelterSurvivalGameTests {
    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * 本番M2（earth_002 FixedShelter・初期個別配布）/ M3（実気象・RoomAir・生理）/ M4（実石囲い炉・栽培）を接続し、
     * 1人および4人で仮5ゲーム日（120,000 tick、全時計系整合の時刻短縮試験）の
     * 睡眠・飲食・探索・帰還・換気燃焼を実行して通常生活で脱水・栄養不足・低体温・感染・CO蓄積が進まないことを検証する。
     */
    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "m3_shelter_131_five_days", timeoutTicks = 800)
    public static void oneAndFourPlayersFiveDayShelterSurvivalWithProductionConnections(GameTestHelper h) throws Exception {
        runFiveDayShelterSurvival(h, 1);
        runFiveDayShelterSurvival(h, 4);
        h.succeed();
    }

    private static final class ShelterFixture implements AutoCloseable {
        final EnvironmentConnectionGameTests.Fixture inner;
        final ServerLevel level;
        final BlockPos pos;
        ShelterFixture(GameTestHelper h) throws Exception {
            inner = new EnvironmentConnectionGameTests.Fixture(h);
            level = inner.level;
            pos = inner.pos;
        }
        @Override public void close() throws Exception {
            drainServerTasks(level);
            inner.close();
        }
    }

    private static void runFiveDayShelterSurvival(GameTestHelper h, int playerCount) throws Exception {
        try (var fixture = new ShelterFixture(h)) {
            var level = fixture.level;
            var generator = (FixedMapChunkGenerator) level.getChunkSource().getGenerator();
            DynamicWaterSources.newWorld(level);
            DynamicWaterSources.connect(level, generator);
            FixedShelter.initialize(level);

            var loc = FixedShelter.location(level);
            h.assertTrue(loc != null, "earth_002のFixedShelter位置が取得できる");
            preloadShelterChunks(level, loc.spawn());
            // M2/M3接続検証: FixedShelterはD5地下連絡路(z=-8228)へ扉なしで開放されており、
            // そのままではD5側へ空気連結が延びてRoomAirがUNLOADED/LIMITとなる（所有Issue #60/#103へ報告対象）。
            // 連絡路境界面(z=-8220)を区画封鎖してシェルター本体がRoomAir.INDOORで確定することを確認する。
            sealD5Passage(level);
            var roomsCheck = RoomAir.get(level);
            var shelterAir = roomsCheck.sample(loc.spawn().above(), 0L);
            for (int n = 0; n < 200; n++) {
                if (shelterAir.status() != RoomAir.Status.SCANNING && shelterAir.status() != RoomAir.Status.MISSING_BOUNDARY) break;
                roomsCheck.work();
                EnvironmentProvider.get(level).work(Long.MAX_VALUE, 8192);
                shelterAir = roomsCheck.sample(loc.spawn().above(), 0L);
            }
            if (!shelterAir.confirmed()) {
                logShelterAirDiagnostic(level, loc.spawn().above());
            }
            LOGGER.info("M3-131 shelter_spawn_room_air status={} ventilated={} volume={} flow={}",
                    shelterAir.status(), shelterAir.ventilated(), shelterAir.volumeM3(), shelterAir.flowM3S());
            h.assertTrue(shelterAir.confirmed(),
                    "D5連絡路区画後のFixedShelter.spawnのRoomAirが確定しない: status=" + shelterAir.status()
                            + " volume=" + shelterAir.volumeM3());
            h.assertTrue(WorldRegionQuery.isProtectedSafeZone(level, loc.spawn()), "シェルター初期位置が安全保護域に含まれる");

            var sharedWaterPos = FixedShelter.sharedWater();
            var sharedChest = (Container) level.getBlockEntity(sharedWaterPos);
            h.assertTrue(sharedChest != null && countWaterKg(sharedChest) == 336.0, "M2共有水336kgが配置されている");

            // シェルター内の実ベッド（HEAD）を走査して取得
            var beds = findShelterBeds(level, loc.spawn());
            h.assertTrue(beds.size() >= playerCount,
                    "FixedShelter内の実ベッド数が不足: found=" + beds.size() + " required=" + playerCount);

            // シェルター内の確認済み初期栽培床(16面の先頭)に実作物を播種し、時計整合を同時に検証
            var shelterSoilPos = new BlockPos(-6680, 83, -8198);
            var shelterCropPos = shelterSoilPos.above();
            var soilCheck = SoilBedQuery.query(level, shelterSoilPos);
            h.assertTrue(soilCheck.origin() != null
                    && soilCheck.origin().state() == FoodOrigin.State.CONFIRMED,
                    "FixedShelter栽培床がSoilBedQueryでCONFIRMEDを返す");
            level.setBlock(shelterCropPos, NatureContent.block("barley_crop").defaultBlockState(), 3);
            var cropEntity = (CultivatedCropEntity) level.getBlockEntity(shelterCropPos);
            cropEntity.domainData().putString("species", "barley");
            cropEntity.domainData().putDouble("water_kg", 3.0);
            cropEntity.domainData().putLong("last_tick", 0L);
            cropEntity.domainData().putString("stop_reason", "");
            cropEntity.setChanged();

            // 換気付き屋根下厨房（4面開放・実石囲い炉16kW弱火モード）を準備
            var rooms = RoomAir.get(level);
            openVentilatedKitchen(level, rooms, fixture.pos);
            var hearth = placeSimmerHearth(level, rooms, fixture.pos, 0L);

            boolean oldDaylight = level.getGameRules().getBoolean(GameRules.RULE_DAYLIGHT);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
            level.setDayTime(13_000L);

            var people = new ArrayList<SurvivalGameTests.Person>();
            var surfacePos = findOutdoorPos(level, FixedShelter.surfaceEntrance());
            h.assertTrue(level.canSeeSky(surfacePos.above()), "地上入口付近が露天として認識される: " + surfacePos);

            int expectedClaimTotal = StarterPackage.data().items().stream().mapToInt(StarterPackage.Entry::count).sum();
            try {
                var ledger = StarterLedger.get(level.getServer());
                int pkgVer = StarterPackage.data().version();
                for (int i = 0; i < playerCount; i++) {
                    var person = new SurvivalGameTests.Person(level, loc.spawn(), "m3_131_p" + playerCount + "_" + i);
                    level.addNewPlayer(person.player);
                    // 本番PlayerLoggedInEvent経由のShelter.loginでM2個別配布が自動受領されていること
                    int receivedTotal = StarterPackage.data().items().stream()
                            .mapToInt(e -> ledger.received(person.player.getUUID(), pkgVer, e.key())).sum();
                    h.assertTrue(receivedTotal == expectedClaimTotal,
                            "M2個別配布(ログイン経路)の受領総数が不一致: " + receivedTotal + "/" + expectedClaimTotal);
                    h.assertTrue(Shelter.claim(person.player, loc, -1) == 0, "受領済みの再claimで二重配布されない");
                    Shelter.read(person.player);
                    // 実ゲーム初回tickと同様に、ログイン直後(tick=0)に所持食品をFoodStorageへ登録
                    FoodStorageService.remember(person.player);
                    for (var s : person.player.getInventory().items) {
                        if (!s.isEmpty() && s.has(FoodProperties.EVIDENCE)) {
                            FoodStorage.observe(level, person.player.getUUID(), loc.spawn(), s);
                        }
                    }
                    people.add(person);
                }
                ExposureGameTests.settle(h, fixture.inner, people, 0L);

                // 実石囲い炉の操作者登録（空手右クリック）
                var hearthWork = hearth.getClass().getMethod("work");
                var hearthSetLit = hearth.getClass().getDeclaredMethod("setLit", boolean.class);
                hearthSetLit.setAccessible(true);
                var prevMain = people.getFirst().player.getMainHandItem();
                people.getFirst().player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                hearth.getClass().getMethod("interact", ServerPlayer.class, InteractionHand.class, Direction.class)
                        .invoke(hearth, people.getFirst().player, InteractionHand.MAIN_HAND, Direction.UP);
                people.getFirst().player.setItemInHand(InteractionHand.MAIN_HAND, prevMain);

                long cursor = 0L;
                double maxVentCoPpm = 0.0;
                int sleepCredits = 0;

                // 仮5ゲーム日（120,000 tick = 5 × 24,000 tick）を全時計系整合で進行
                for (int day = 0; day < 5; day++) {
                    // 1) 朝（6,000 tick）: シェルター内で実M2配布の食品・水を摂取
                    for (var person : people) {
                        movePlayer(person, loc.spawn());
                        eatStarterFood(h, person);
                        drinkStarterWater(h, person, 1.0);
                    }
                    cursor += 6_000L;
                    advanceAllClocks(h, fixture.inner, people, shelterCropPos, cursor, day < 2);

                    // 2) 昼（6,000 tick）: 地上入口へ探索移動して屋外気象に2,400 tick曝露後、シェルターへ帰還
                    for (var person : people) {
                        movePlayer(person, surfacePos);
                    }
                    cursor += 2_400L;
                    advanceAllClocks(h, fixture.inner, people, shelterCropPos, cursor, day < 2);

                    for (var person : people) {
                        movePlayer(person, loc.spawn());
                        drinkStarterWater(h, person, 1.0);
                    }
                    cursor += 3_600L;
                    advanceAllClocks(h, fixture.inner, people, shelterCropPos, cursor, day < 2);

                    // 3) 夕方（6,000 tick）: Day 0に換気厨房で実石囲い炉の弱火燃焼（30実秒=600 tick）を実行し、COが安全域であることを検証
                    if (day == 0) {
                        for (var person : people) {
                            movePlayer(person, fixture.pos.offset(1, 0, 0));
                        }
                        var hTag = hearth.saveWithFullMetadata(level.registryAccess());
                        hTag.putLong("last_tick", cursor);
                        hearth.loadWithComponents(hTag, level.registryAccess());
                        hearthSetLit.invoke(hearth, true);
                        for (int sec = 1; sec <= 30; sec++) {
                            cursor += 20L;
                            SurvivalGameTests.time(level, cursor);
                            for (int attempt = 0; attempt < 1000; attempt++) {
                                hearthWork.invoke(hearth);
                                EnvironmentProvider.get(level).work(Long.MAX_VALUE, 8192);
                                rooms.work();
                                if (hearth.saveWithFullMetadata(level.registryAccess()).getLong("last_tick") >= cursor) break;
                                h.assertTrue(attempt < 999, "実炉評価が完了しない tick=" + cursor);
                            }
                            ExposureGameTests.settle(h, fixture.inner, people, cursor);
                        }
                        hearthSetLit.invoke(hearth, false);
                        fixture.inner.ready(h, cursor, cursor);
                        double ventCoPpm = rooms.sample(fixture.pos.above(), cursor).state().orElseThrow().co() * 1e6;
                        maxVentCoPpm = Math.max(maxVentCoPpm, ventCoPpm);
                        h.assertTrue(ventCoPpm < 205.0, "換気燃焼中にCOが急性域を超えた: ppm=" + ventCoPpm);

                        for (var person : people) {
                            movePlayer(person, loc.spawn());
                            eatStarterFood(h, person);
                            drinkStarterWater(h, person, 1.0);
                        }
                        cursor += 5_400L;
                        advanceAllClocks(h, fixture.inner, people, shelterCropPos, cursor, day < 2);
                    } else {
                        for (var person : people) {
                            eatStarterFood(h, person);
                            drinkStarterWater(h, person, 1.0);
                        }
                        cursor += 6_000L;
                        advanceAllClocks(h, fixture.inner, people, shelterCropPos, cursor, day < 2);
                    }

                    // 4) 夜（6,000 tick）: シェルターの実ベッドで101 tick深睡眠し、起床後に翌日へ
                    for (int i = 0; i < people.size(); i++) {
                        movePlayer(people.get(i), beds.get(i));
                    }
                    ExposureGameTests.settle(h, fixture.inner, people, cursor);
                    for (int i = 0; i < people.size(); i++) {
                        var person = people.get(i);
                        var bedPos = beds.get(i);
                        var sleepRes = person.player.startSleepInBed(bedPos);
                        h.assertTrue(sleepRes.right().isPresent(),
                                "シェルター実ベッドへ就寝できない: day=" + day + " res=" + sleepRes.left());
                    }
                    for (int t = 1; t <= 101; t++) {
                        cursor += 1L;
                        SurvivalGameTests.time(level, cursor);
                        for (var person : people) {
                            person.player.doTick();
                            NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(person.player));
                        }
                        if (cursor % 20 == 0) {
                            ExposureGameTests.settle(h, fixture.inner, people, cursor);
                        }
                    }
                    // SurvivalRuntime(REAL)は20tick境界で評価を確定するため、次の20tick境界まで進めてB2返済を確定
                    cursor += 19L;
                    ExposureGameTests.settle(h, fixture.inner, people, cursor);
                    for (var person : people) {
                        if (person.runtime.data.lastCredit >= cursor - 120) sleepCredits++;
                        person.player.stopSleeping();
                        movePlayer(person, loc.spawn());
                    }
                    cursor += 5_880L;
                    advanceAllClocks(h, fixture.inner, people, shelterCropPos, cursor, day < 2);
                }

                h.assertTrue(cursor == 120_000L, "5ゲーム日(120,000 tick)を正確に消化した: " + cursor);
                h.assertTrue(sleepCredits >= playerCount * 4, "実ベッド深睡眠のB2返済が機能した: " + sleepCredits);

                // 全プレイヤーで脱水・栄養不足・低体温・感染・CO蓄積が進んでいないことを検証
                for (var person : people) {
                    var b = person.runtime.data.body;
                    var ex = person.runtime.data.exposure;
                    var inf = person.runtime.data.infection;
                    h.assertTrue(b.water >= 38.0, "5日通常生活で脱水が進んだ: water=" + b.water);
                    h.assertTrue(b.energy >= 5_000_000.0, "5日通常生活で栄養不足が進んだ: energy=" + b.energy);
                    h.assertTrue(b.core >= 308.65, "5日通常生活で低体温が進んだ: core=" + b.core);
                    h.assertTrue(b.sleepDebt < 43_200.0, "5日通常生活で睡眠負債が過大: sleepDebt=" + b.sleepDebt);
                    h.assertTrue(b.damage == 0.0, "5日通常生活で生理ダメージが発生: damage=" + b.damage);
                    h.assertTrue(ex.severity() == 0, "5日通常生活でCO/CO2/O2曝露症状が発生: " + Arrays.toString(ex.stages));
                    h.assertTrue(inf.severity() == 0 && !inf.hasActiveInfection(), "5日通常生活で感染症が発生");
                }

                // シェルター確認済み栽培床も同一時計系で生育前進していることを確認
                var cropBe = (CultivatedCropEntity) level.getBlockEntity(shelterCropPos);
                var cropData = cropBe.domainData();
                h.assertTrue(cropData.getDouble("progress") > 0.0,
                        "シェルター確認済み栽培床が同一時計で生育前進: progress=" + cropData.getDouble("progress")
                                + " last=" + cropData.getLong("last_tick")
                                + " stop=" + cropData.getString("stop_reason"));

                LOGGER.info("M3-131 five_day_shelter_survival mode=time_compressed_synchronized_clocks players={} ticks={} sleep_credits={} max_vent_co_ppm={} crop_progress={}",
                        playerCount, cursor, sleepCredits, maxVentCoPpm, cropData.getDouble("progress"));
            } finally {
                level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(oldDaylight, level.getServer());
                people.forEach(SurvivalGameTests.Person::close);
                drainServerTasks(level);
            }
        }
    }

    /**
     * 悪条件の別シナリオで各症状（脱水・栄養不足・低体温・CO蓄積・創傷/感染）が実際に発生し、
     * それぞれ対策（清浄水/食事、防寒装備＋屋内、換気/新鮮空気、清浄水洗浄＋Tier 0包帯）が機能することを検証する。
     */
    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "m3_shelter_131_adverse", timeoutTicks = 600)
    public static void adverseConditionsTriggerSymptomsAndCountermeasuresWork(GameTestHelper h) throws Exception {
        try (var fixture = new EnvironmentConnectionGameTests.Fixture(h)) {
            var level = fixture.level;
            var rooms = RoomAir.get(level);
            var coldHighPos = new BlockPos(fixture.pos.getX() + 16, 260, fixture.pos.getZ());
            level.setBlock(coldHighPos.below(), Blocks.STONE.defaultBlockState(), 3);
            for (int y = coldHighPos.getY(); y < level.getMaxBuildHeight(); y++) {
                level.setBlock(new BlockPos(coldHighPos.getX(), y, coldHighPos.getZ()), Blocks.AIR.defaultBlockState(), 3);
            }

            try (var person = new SurvivalGameTests.Person(level, fixture.pos.offset(1, 0, 0), "m3_131_adverse")) {
                level.addNewPlayer(person.player);
                long cursor = 0L;
                ExposureGameTests.settle(h, fixture, List.of(person), cursor);

                // 1) 脱水・栄養不足の発症 -> 飲食対策で回復
                person.runtime.data.body.energy = 12_000_000.0;
                for (int i = 0; i < 6; i++) {
                    cursor += 6_000L;
                    ExposureGameTests.settle(h, fixture, List.of(person), cursor);
                }
                double dehydratedWater = person.runtime.data.body.water;
                double hungryEnergy = person.runtime.data.body.energy;
                h.assertTrue(dehydratedWater < 38.5 && hungryEnergy < 2_000_000.0,
                        "無飲食1.5日で脱水・栄養不足が進行: water=" + dehydratedWater + " energy=" + hungryEnergy);

                // 対策: 清浄水飲水＋確認済み調理食
                var cleanWater = IntakeGameTests.water(4);
                person.player.setItemInHand(InteractionHand.MAIN_HAND, cleanWater);
                for (int i = 0; i < 12; i++) {
                    if (!FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.START)) break;
                    h.assertTrue(FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.FINISH), "清浄水補水");
                }
                for (int i = 0; i < 2; i++) {
                    var meal = Tier0IntegrationGameTests.confirmedCookedFood("cooked_staple", cursor);
                    person.player.setItemInHand(InteractionHand.MAIN_HAND, meal);
                    h.assertTrue(FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.START)
                            && FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.FINISH), "食事回復");
                }
                ExposureGameTests.settle(h, fixture, List.of(person), cursor);
                h.assertTrue(person.runtime.data.body.water > dehydratedWater + 2.0
                        && person.runtime.data.body.energy > hungryEnergy + 5_000_000.0,
                        "補水・食事で脱水/栄養不足が回復");

                // 2) 低体温（無装備・濡れ・高所寒冷） -> 防寒装備＋加温屋内復帰で皮膚温・深部体温が回復
                movePlayer(person, coldHighPos);
                person.runtime.data.body.wet = 1.0;
                for (int step = 0; step < 30; step++) {
                    cursor += 600L;
                    ExposureGameTests.settle(h, fixture, List.of(person), cursor);
                }
                double coldCore = person.runtime.data.body.core;
                double coldSkin = person.runtime.data.body.skin;
                h.assertTrue(coldCore < 309.8 && coldSkin < 288.15 && person.runtime.data.body.coldDanger > 0,
                        "無装備・高所寒冷で低体温/寒冷危険症状が発症: core=" + coldCore + " skin=" + coldSkin
                                + " coldDanger=" + person.runtime.data.body.coldDanger);

                equipStandardClothing(person);
                person.runtime.data.body.wet = 0.0;
                movePlayer(person, fixture.pos.offset(1, 0, 0));
                // 屋内を暖める実燃焼熱（弱火16 kW相当 = 480 kJ / 30実秒、換気あり）を供給し、防寒装備＋暖かい屋内で回復することを検証
                UUID warmSource = UUID.randomUUID();
                long warmSeq = 0;
                for (int step = 0; step < 24; step++) {
                    long from = cursor;
                    cursor += 600L;
                    SurvivalGameTests.time(level, cursor);
                    NeoForge.EVENT_BUS.post(new CombustionEvent(
                            level, fixture.pos, from, cursor, AshenFrontierCore.id("dry_wood"),
                            0.030, 480_000.0, 24_000.0, warmSource, ++warmSeq));
                    EnvironmentProvider.get(level).work(Long.MAX_VALUE, 8192);
                    rooms.work();
                    ExposureGameTests.settle(h, fixture, List.of(person), cursor);
                }
                h.assertTrue(person.runtime.data.body.skin > coldSkin + 5.0
                        && person.runtime.data.body.core > coldCore
                        && person.runtime.data.body.coldDanger == 0,
                        "防寒装備＋加温屋内復帰で寒冷危険症状が解消し皮膚温・深部体温が回復: core " + coldCore + "->" + person.runtime.data.body.core
                                + " skin " + coldSkin + "->" + person.runtime.data.body.skin);

                // 3) 密閉室CO蓄積 -> 換気・屋外退避で負荷回復
                var chimney = fixture.pos.offset(1, 3, 1);
                level.setBlock(chimney, Blocks.STONE.defaultBlockState(), 3);
                rooms.changed(chimney);
                fixture.ready(h, cursor, cursor);
                UUID coSource = UUID.randomUUID();
                long seq = 0;
                for (int sec = 1; sec <= 30; sec++) {
                    long from = cursor;
                    cursor += 20L;
                    SurvivalGameTests.time(level, cursor);
                    NeoForge.EVENT_BUS.post(new CombustionEvent(
                            level, fixture.pos, from, cursor, AshenFrontierCore.id("dry_wood"),
                            0.002, 32_000.0, 1_600.0, coSource, ++seq));
                    EnvironmentProvider.get(level).work(Long.MAX_VALUE, 8192);
                    rooms.work();
                    ExposureGameTests.settle(h, fixture, List.of(person), cursor);
                }
                double coLoadAfterSealed = person.runtime.data.exposure.load[0];
                h.assertTrue(coLoadAfterSealed > 0.05, "密閉燃焼でCO曝露負荷が上昇: load=" + coLoadAfterSealed);

                // 対策: 煙突開放（換気回復）
                level.setBlock(chimney, Blocks.AIR.defaultBlockState(), 3);
                rooms.changed(chimney);
                for (int sec = 1; sec <= 60; sec++) {
                    cursor += 20L;
                    ExposureGameTests.settle(h, fixture, List.of(person), cursor);
                }
                h.assertTrue(person.runtime.data.exposure.load[0] < coLoadAfterSealed,
                        "換気回復でCO曝露負荷が減少: before=" + coLoadAfterSealed + " after=" + person.runtime.data.exposure.load[0]);

                // 4) 創傷/感染 -> 清浄水洗浄＋Tier 0包帯で処置・回復
                person.runtime.data.body.injury = 45.0;
                h.assertTrue(InfectionContactEvent.animalBite(person.player, 2.0, 0.0), "動物咬傷接触が受理される");
                ExposureGameTests.settle(h, fixture, List.of(person), cursor);

                var washWater = new ItemStack(RelicContent.item("sealed_water_container"), 1);
                washWater.set(RelicProperties.CONTENT_MASS, 1.0);
                washWater.set(NatureProperties.QUALITY, AshenFrontierCore.id("clean_water"));
                person.player.setItemInHand(InteractionHand.MAIN_HAND, washWater);
                person.player.setShiftKeyDown(true);
                useItem32Ticks(h, level, person.player);
                person.player.setShiftKeyDown(false);
                ExposureGameTests.settle(h, fixture, List.of(person), cursor);
                h.assertTrue(person.runtime.data.infection.washed(), "清浄水Shift使用で創傷洗浄が適用される");

                person.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RelicContent.item("bandage"), 1));
                useItem32Ticks(h, level, person.player);
                ExposureGameTests.settle(h, fixture, List.of(person), cursor);
                h.assertTrue(person.runtime.data.infection.bandaged(), "包帯使用で包帯処置が適用される");

                double beforeHeal = person.runtime.data.body.injury;
                for (int i = 0; i < 10; i++) {
                    cursor += 1_000L;
                    ExposureGameTests.settle(h, fixture, List.of(person), cursor);
                    person.runtime.data.body.water = 42.0;
                    person.runtime.data.body.energy = 18_000_000.0;
                    person.runtime.data.body.protein = 0.12;
                    person.runtime.data.body.fat = 0.08;
                }
                h.assertTrue(person.runtime.data.body.injury < 40.0 && person.runtime.data.body.injury < beforeHeal - 5.0,
                        "洗浄＋包帯で重傷から回復する: before=" + beforeHeal + " after=" + person.runtime.data.body.injury);
            }
        }
        h.succeed();
    }

    /**
     * 気絶・物資全ロスト・後入り・別チーム・再起動（保存往復）からの再開を本番FixedShelter上で検証する。
     */
    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "m3_shelter_131_recovery", timeoutTicks = 400)
    @SuppressWarnings("unchecked")
    public static void faintingTotalLossLateJoinTeamTransferAndRestartRecoveryOnRealShelter(GameTestHelper h) throws Exception {
        // 1) 気絶（実PlayerList.respawn）・遺留品1個・チーム回収権限はserver.overworld()と同一インスタンス上で検証
        var mainLevel = h.getLevel();
        var shelterPos = h.absolutePos(new BlockPos(4, 2, 4));
        mainLevel.setBlock(shelterPos.below(), Blocks.STONE.defaultBlockState(), 3);
        mainLevel.setBlock(shelterPos, Blocks.AIR.defaultBlockState(), 3);
        mainLevel.setBlock(shelterPos.above(), Blocks.AIR.defaultBlockState(), 3);
        var mainLoc = new Shelter.Location("earth_002", "m3-131-recovery", shelterPos, shelterPos.east(), shelterPos.west());

        var providerField = Shelter.class.getDeclaredField("provider");
        providerField.setAccessible(true);
        var previousProvider = (Function<ServerLevel, Shelter.Location>) providerField.get(null);
        Shelter.locations(l -> l == mainLevel ? mainLoc : FixedShelter.location(l));

        boolean oldKeep = mainLevel.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        mainLevel.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(false, mainLevel.getServer());
        SurvivalRuntime.INPUTS.put(mainLevel, new SurvivalGameTests.Inputs(mainLevel.getGameTime()));
        var list = mainLevel.getServer().getPlayerList();
        ServerPlayer respawned = null;
        var box = new AABB(shelterPos).inflate(6);

        try (var first = new SurvivalGameTests.Person(mainLevel, shelterPos, "m3_131_rec1");
             var teammate = new SurvivalGameTests.Person(mainLevel, shelterPos, "m3_131_recMate");
             var outsider = new SurvivalGameTests.Person(mainLevel, shelterPos, "m3_131_recOut")) {
            attachPlayer(mainLevel, first.player);
            first.player.setRespawnPosition(mainLevel.dimension(), null, 0, false, false);

            int expectedTotal = StarterPackage.data().items().stream().mapToInt(StarterPackage.Entry::count).sum();
            var starterLedger = StarterLedger.get(mainLevel.getServer());
            int pkgVer = StarterPackage.data().version();
            int firstReceived = StarterPackage.data().items().stream()
                    .mapToInt(e -> starterLedger.received(first.player.getUUID(), pkgVer, e.key())).sum();
            h.assertTrue(firstReceived == expectedTotal, "1人目の初期配布(ログイン経路): " + firstReceived + "/" + expectedTotal);
            ResourceLocation moduleId = AshenFrontierCore.id("m3_131_recovery_module");
            first.player.getData(TerminalAttachments.MODULES).add(moduleId);

            // チーム編成（first と teammate を同チーム、outsider は別チーム）
            var teams = TeamData.get(mainLevel.getServer());
            teams.ensurePersonalTeam(first.player);
            teams.ensurePersonalTeam(teammate.player);
            teams.ensurePersonalTeam(outsider.player);
            h.assertTrue(teams.invite(first.player.getUUID(), teammate.player.getUUID())
                    && ResearchManager.acceptTeam(mainLevel.getServer(), teammate.player.getUUID()), "同チーム参加");

            // 気絶（致命体温・脱水＋疲労/睡眠負債保持）-> シェルターへ復帰、遺留品1個、端末モジュール保持
            var data = first.player.getData(AshenFrontierSurvival.DATA);
            data.body.core = 306.0;
            data.body.water = 35.0;
            data.body.fatigue = 75.0;
            data.body.sleepDebt = 40_000.0;
            Physiology.refresh(data.body);

            first.player.hurt(mainLevel.damageSources().genericKill(), Float.MAX_VALUE);
            h.assertTrue(first.player.isDeadOrDying(), "実死亡を経由");
            respawned = list.respawn(first.player, false, Entity.RemovalReason.KILLED);
            respawned.connection.player = respawned;

            h.assertTrue(respawned.blockPosition().equals(shelterPos),
                    "寝床なし気絶でShelter.spawnへ復帰: actual=" + respawned.blockPosition());
            var respawnRuntime = AshenFrontierSurvival.ACTIVE.get(respawned);
            h.assertTrue(respawnRuntime != null, "リスポーン後に生理ランタイムが稼働する");
            SurvivalGameTests.drain(h, respawnRuntime);
            var afterData = respawned.getData(AshenFrontierSurvival.DATA);
            h.assertTrue(afterData.body.core >= Fainting.RESCUE_CORE_MIN
                    && afterData.body.water >= Fainting.RESCUE_WATER_MIN
                    && Math.abs(afterData.body.fatigue - 75.0) < 1e-6
                    && Math.abs(afterData.body.sleepDebt - 40_000.0) < 1e-6,
                    "致命値は救命域へ補正し長期状態は保持");
            h.assertTrue(respawned.getData(TerminalAttachments.MODULES).size() == 1
                    && respawned.getData(TerminalAttachments.MODULES).contains(moduleId),
                    "端末モジュールが重複せず保持される");

            // 回収権限: 別チーム拒否 -> 同チーム回収可能
            var bags = mainLevel.getEntitiesOfClass(BelongingsEntity.class, box, b -> first.player.getUUID().equals(b.ownerId()));
            h.assertTrue(bags.size() == 1, "遺留品が1個だけ生成される");
            var bag = bags.getFirst();
            h.assertTrue(bag.claim(outsider.player) == BelongingsEntity.ClaimResult.DENIED, "別チームは遺留品回収を拒否される");

            // 物資全ロスト（遺留品喪失・所持品空）でも再配布せず、固定点再閲覧で知識を回復できる
            bag.discard();
            respawned.getInventory().clearContent();
            h.assertTrue(Shelter.claim(respawned, mainLoc, -1) == 0, "全ロスト後に初期配布が二重発行されない");
            Shelter.read(respawned);
            var teamId = teams.ensurePersonalTeam(respawned).id();
            h.assertTrue(ResearchProgress.get(mainLevel.getServer()).knowledge(teamId).contains("ashen_frontier:field_manual"),
                    "全ロスト後も固定点再閲覧で知識を回復できる");

            var bodyTag = afterData.save();
            var restoredBody = PhysiologyData.CODEC.parse(NbtOps.INSTANCE, bodyTag).getOrThrow();
            h.assertTrue(Math.abs(restoredBody.body.fatigue - 75.0) < 1e-6, "PhysiologyData保存往復を保持");

            var bLedgerTag = BelongingsLedger.get(mainLevel.getServer()).save(new CompoundTag(), mainLevel.registryAccess());
            h.assertTrue(!BelongingsLedger.load(bLedgerTag, mainLevel.registryAccess()).isCorrupted(),
                    "BelongingsLedger保存往復が正常");
        } finally {
            Shelter.locations(previousProvider);
            mainLevel.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(oldKeep, mainLevel.getServer());
            SurvivalRuntime.INPUTS.remove(mainLevel);
            if (respawned != null) list.remove(respawned);
            for (var e : mainLevel.getEntitiesOfClass(BelongingsEntity.class, box)) e.discard();
        }

        // 2) 本番earth_002 FixedShelter上での後入り（Day 2）と再起動（StarterLedger / ShelterSoil / 共有水）
        try (var fixture = new ShelterFixture(h)) {
            var level = fixture.level;
            FixedShelter.initialize(level);
            var loc = FixedShelter.location(level);
            h.assertTrue(loc != null, "FixedShelter位置を取得");
            preloadShelterChunks(level, loc.spawn());
            var sharedChest = (Container) level.getBlockEntity(FixedShelter.sharedWater());
            h.assertTrue(sharedChest != null && countWaterKg(sharedChest) == 336.0, "共有水在庫が利用可能");

            int expectedTotal = StarterPackage.data().items().stream().mapToInt(StarterPackage.Entry::count).sum();
            var starterLedger = StarterLedger.get(level.getServer());
            int pkgVer = StarterPackage.data().version();
            SurvivalGameTests.time(level, 48_000L);
            try (var late2 = new SurvivalGameTests.Person(level, fixture.pos.offset(1, 0, 0), "m3_131_recLate2")) {
                ExposureGameTests.settle(h, fixture.inner, List.of(late2), 48_000L);
                int lateReceived = StarterPackage.data().items().stream()
                        .mapToInt(e -> starterLedger.received(late2.player.getUUID(), pkgVer, e.key())).sum();
                h.assertTrue(lateReceived == expectedTotal, "後入りプレイヤーが個別配布を受領: " + lateReceived);
                h.assertTrue(level.getGameTime() == 48_000L
                        && Math.abs(gameSeconds(ClimateQuery.dayLengthHistory(level).orElseThrow(), 48_000L) - 2 * 86_400.0) < 1e-6,
                        "後入りで全球時計・気象を巻き戻さない");

                sharedChest.getItem(0).shrink(1);
                sharedChest.setChanged();
                var ledgerTag = starterLedger.save(new CompoundTag(), level.registryAccess());
                var restoredLedger = StarterLedger.load(ledgerTag, level.registryAccess());
                h.assertTrue(restoredLedger.received(late2.player.getUUID(), pkgVer, "water") == 15,
                        "StarterLedger保存往復で後入り受領記録を保持");

                var soilTag = ShelterSoil.get(level).save(new CompoundTag(), level.registryAccess());
                var restoredSoil = ShelterSoil.load(soilTag, level.registryAccess());
                h.assertTrue(restoredSoil.initialized(), "ShelterSoil保存往復で初期化済み状態を保持");
                FixedShelter.initialize(level);
                h.assertTrue(countWaterKg(sharedChest) == 335.0, "再起動後のFixedShelter.initializeで共有水を再補充しない");
            }
        }
        h.succeed();
    }

    /**
     * 時刻短縮試験の全時計系整合:
     * /set time 相当（level.setDayTime のみ変更）では気象・日長履歴・生理・食品腐敗・栽培のいずれも積算されないこと、
     * および単調 gameTime を日長変更境界込みで進めたとき全5時計系が整合して進行することを検証する。
     */
    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "m3_shelter_131_clocks", timeoutTicks = 400)
    public static void clockIntegrityAcrossWeatherPhysiologyFoodRotAndCropsIgnoresDayTime(GameTestHelper h) throws Exception {
        try (var fixture = new ShelterFixture(h)) {
            var level = fixture.level;
            FixedShelter.initialize(level);
            var loc = FixedShelter.location(level);
            preloadShelterChunks(level, loc.spawn());
            sealD5Passage(level);
            var soilPos = new BlockPos(-6680, 83, -8198);
            var cropPos = soilPos.above();
            level.setBlock(cropPos, NatureContent.block("barley_crop").defaultBlockState(), 3);
            var cropEntity = (CultivatedCropEntity) level.getBlockEntity(cropPos);
            cropEntity.domainData().putString("species", "barley");
            cropEntity.domainData().putDouble("water_kg", 3.0);
            cropEntity.domainData().putLong("last_tick", 0L);
            cropEntity.domainData().putString("stop_reason", "");
            cropEntity.setChanged();

            try (var person = new SurvivalGameTests.Person(level, loc.spawn(), "m3_131_clock")) {
                level.addNewPlayer(person.player);
                var trackedFood = Tier0IntegrationGameTests.confirmedCookedFood("cooked_staple", 0L);
                person.player.setItemInHand(InteractionHand.MAIN_HAND, trackedFood);
                FoodStorageService.remember(person.player);
                FoodStorage.observe(level, person.player.getUUID(), loc.spawn(), trackedFood);
                ExposureGameTests.settle(h, fixture.inner, List.of(person), 0L);

                double waterBefore = person.runtime.data.body.water;
                double energyBefore = person.runtime.data.body.energy;
                double cropBefore = cropEntity.domainData().getDouble("progress");
                double gameSecBefore = gameSeconds(ClimateQuery.dayLengthHistory(level).orElseThrow(), 0L);
                double rotBefore = trackedFood.get(ItemProperties.ROT).referenceSeconds();

                // 1) /set time 相当（dayTimeのみ +48,000 tick = 2日分進める）: 全5時計系が進まないこと
                level.setDayTime(level.getDayTime() + 48_000L);
                ExposureGameTests.settle(h, fixture.inner, List.of(person), 0L);
                FoodStorageData.get(level).work();
                level.getBlockState(cropPos).tick(level, cropPos, level.random);

                h.assertTrue(gameSeconds(ClimateQuery.dayLengthHistory(level).orElseThrow(), 0L) == gameSecBefore,
                        "setDayTimeのみで日長履歴GAME秒が進んだ");
                h.assertTrue(person.runtime.data.body.water == waterBefore
                        && person.runtime.data.body.energy == energyBefore
                        && person.runtime.data.cursor == 0L,
                        "setDayTimeのみで生理が進んだ");
                h.assertTrue(cropEntity.domainData().getDouble("progress") == cropBefore,
                        "setDayTimeのみで栽培が進んだ");
                h.assertTrue(trackedFood.get(ItemProperties.ROT).referenceSeconds() == rotBefore,
                        "setDayTimeのみで食品腐敗が進んだ");

                // 2) 単調 gameTime を 0 -> 6,000 (dayLength=24000) -> 12,000 (dayLength=12000) へ進める
                advanceAllClocks(h, fixture.inner, List.of(person), cropPos, 6_000L);
                var getClock = ClimateClock.class.getDeclaredMethod("get", ServerLevel.class);
                getClock.setAccessible(true);
                var clockObj = getClock.invoke(null, level);
                var changeDay = ClimateClock.class.getDeclaredMethod("changeDayLength", long.class, long.class);
                changeDay.setAccessible(true);
                h.assertTrue((boolean) changeDay.invoke(clockObj, 6_000L, 12_000L), "tick=6000で日長変更を適用");
                var historyM = ClimateClock.class.getDeclaredMethod("history");
                historyM.setAccessible(true);
                var revM = ClimateClock.class.getDeclaredMethod("revision");
                revM.setAccessible(true);
                var weatherStoreCls = Class.forName("io.github.rs0325.ashenfrontier.climate.WeatherStore");
                var getStore = weatherStoreCls.getDeclaredMethod("get", ServerLevel.class);
                getStore.setAccessible(true);
                var syncClock = weatherStoreCls.getDeclaredMethod("clock", DayLengthHistory.class, long.class, long.class);
                syncClock.setAccessible(true);
                syncClock.invoke(getStore.invoke(null, level), historyM.invoke(clockObj), revM.invoke(clockObj), 6_000L);

                advanceAllClocks(h, fixture.inner, List.of(person), cropPos, 12_000L);
                // 期待GAME秒: 6000*(86400/24000) + 6000*(86400/12000) = 21600 + 43200 = 64800 GAME秒
                double expectedGameSec = 64_800.0;
                double actualGameSec = gameSeconds(ClimateQuery.dayLengthHistory(level).orElseThrow(), 12_000L);
                h.assertTrue(Math.abs(actualGameSec - expectedGameSec) < 1e-6,
                        "日長変更境界込みのGAME秒積算が一致: actual=" + actualGameSec);
                h.assertTrue(person.runtime.data.cursor == 12_000L
                        && person.runtime.data.body.water < waterBefore - 1.5
                        && person.runtime.data.body.energy < energyBefore - 5_000_000.0,
                        "生理が同一gameTime・日長境界で整合進行した: water=" + person.runtime.data.body.water
                                + " energy=" + person.runtime.data.body.energy);
                h.assertTrue(cropEntity.domainData().getDouble("progress") > cropBefore,
                        "栽培が同一gameTime・日長境界で整合進行した");
                var weatherSamples = EnvironmentQuery.samples(level, loc.spawn(), 0L, 12_000L);
                h.assertTrue(weatherSamples.isPresent()
                        && weatherSamples.get().stream().anyMatch(s -> s.startTick() == 6_000L && s.ticksPerDay() == 12_000L),
                        "気象・環境APIもtick=6000の日長変更境界を保持している");
            } finally {
                drainServerTasks(level);
            }
        }
        h.succeed();
    }

    /**
     * 重点反証: 共有API / 水収支 / 食品保存 / 研究 / 医療供給 / Tier・回収権限の横断整合を検証する。
     */
    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "m3_shelter_131_audit", timeoutTicks = 400)
    public static void focusedAuditCrossModuleContractsWaterFoodResearchMedicalAndTier(GameTestHelper h) throws Exception {
        try (var fixture = new ShelterFixture(h)) {
            var level = fixture.level;
            var generator = (FixedMapChunkGenerator) level.getChunkSource().getGenerator();
            DynamicWaterSources.newWorld(level);
            DynamicWaterSources.connect(level, generator);
            FixedShelter.initialize(level);
            var loc = FixedShelter.location(level);
            h.assertTrue(loc != null, "FixedShelter位置");

            // 1) 共有API・研究・バニラ迂回（#113公開ヘルパーを再利用）
            Tier0IntegrationGameTests.assertTier0ResearchAndRecipeConsistency(h, level);
            h.assertTrue(WorldRegionQuery.isProtectedSafeZone(level, loc.spawn()), "シェルター内は安全域");
            h.assertTrue(!WorldRegionQuery.isProtectedSafeZone(level, loc.spawn().offset(300, 0, 0)), "シェルター遠方は安全域外");
            h.assertTrue(SoilBedQuery.query(level, new BlockPos(-6680, 83, -8198)).origin() != null, "シェルター確認済み栽培床");
            h.assertTrue(SoilBedQuery.query(level, fixture.pos.below()).origin() == null, "未確認床にCONFIRMEDを捏造しない");

            // 2) 水収支: 共有水336kg + 個別配布15kg + earth_002動的有限水源台帳接続
            var sharedChest = (Container) level.getBlockEntity(FixedShelter.sharedWater());
            h.assertTrue(sharedChest != null && countWaterKg(sharedChest) == 336.0, "共有水336kg");
            h.assertTrue(WaterSources.accessProvider(level).isPresent(), "earth_002の有限水源プロバイダが接続済み");

            // 3) 食品保存: 初期配布の缶詰・保存食が本番摂取規則に適合し、保存期間>=5ゲーム日
            try (var person = new SurvivalGameTests.Person(level, loc.spawn(), "m3_131_audit")) {
                for (var entry : StarterPackage.data().items()) {
                    if (entry.key().equals("cans") || entry.key().equals("rations")) {
                        var stack = StarterPackage.issue(entry, loc, person.player.getUUID(), 0L);
                        h.assertTrue(IntakeService.check(person.player, stack, false).accepted(), "初期食品が本番摂取可能: " + entry.key());
                        h.assertTrue(IntakeRules.lifetime(entry.item()) >= 5 * 86_400.0, "初期食品の保存期間>=5日: " + entry.key());
                    }
                }

                // 4) 医療供給: Tier 0包帯レシピ4種がロード済みかつ上位Tier/研究ロックなし（自己ロック防止）
                var recipeMgr = level.getRecipeManager();
                for (String path : List.of("primitive/bandage_fiber_cloth", "primitive/bandage_salvaged_cloth",
                        "primitive/boil_bandage_fiber", "primitive/boil_bandage_salvaged")) {
                    var holder = recipeMgr.byKey(AshenFrontierCore.id(path));
                    h.assertTrue(holder.isPresent() && holder.get().value() instanceof CommonRecipe,
                            "Tier 0包帯レシピが存在する: " + path);
                    var common = (CommonRecipe) holder.get().value();
                    h.assertTrue(common.conditions().research().isEmpty(),
                            "基礎包帯レシピが上位研究で自己ロックされていない: " + path);
                }

                // 5) 研究条件: weather_observation（#129）が登録済みでサーバー報告を受理する
                ResearchManager.report(person.player, AshenFrontierCore.id("weather_observation"), "wind_vane");
                var team = TeamData.get(level.getServer()).ensurePersonalTeam(person.player);
                h.assertTrue(ResearchProgress.get(level.getServer()).conditions(team.id())
                        .contains("ashen_frontier:weather_observation:wind_vane"),
                        "weather_observation条件がサーバー実績として記録される");

                // 6) Tier・回収権限: 初期チームのUUID配布は別チーム移籍後も再配布されない
                int received = StarterLedger.get(level.getServer()).received(
                        person.player.getUUID(), StarterPackage.data().version(), "water");
                h.assertTrue(received == 15, "初回配布受領(ログイン経路): water=" + received);
                try (var other = new SurvivalGameTests.Person(level, loc.spawn(), "m3_131_audit_other")) {
                    var teams = TeamData.get(level.getServer());
                    teams.ensurePersonalTeam(other.player);
                    teams.invite(other.player.getUUID(), person.player.getUUID());
                    h.assertTrue(ResearchManager.acceptTeam(level.getServer(), person.player.getUUID()), "別チーム移籍");
                    h.assertTrue(Shelter.claim(person.player, loc, -1) == 0, "別チーム移籍後もUUID二重配布されない");
                }
            } finally {
                drainServerTasks(level);
            }
        }
        h.succeed();
    }

    /** D5地下連絡路(z=-8220付近)の空気連結を石で区画し、FixedShelter本体を有限室として評価できるようにする。 */
    private static void sealD5Passage(ServerLevel level) {
        var rooms = RoomAir.get(level);
        for (int x = -6700; x <= -6665; x++) {
            for (int y = 78; y <= 92; y++) {
                var p = new BlockPos(x, y, -8212);
                if (level.getBlockState(p).isAir()) {
                    level.setBlock(p, Blocks.STONE.defaultBlockState(), 3);
                    rooms.changed(p);
                }
            }
        }
    }

    private static void logShelterAirDiagnostic(ServerLevel level, BlockPos origin) {
        var q = new java.util.ArrayDeque<BlockPos>();
        var seen = new java.util.HashSet<Long>();
        q.add(origin);
        int air = 0;
        BlockPos firstUnloaded = null;
        while (!q.isEmpty() && air <= 4100) {
            var p = q.removeFirst();
            if (!seen.add(p.asLong())) continue;
            if (!level.hasChunkAt(p)) { firstUnloaded = p; break; }
            if (!level.getBlockState(p).isAir()) continue;
            if (p.getY() >= level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, p.getX(), p.getZ())) continue;
            air++;
            for (var d : Direction.values()) q.addLast(p.relative(d));
        }
        LOGGER.info("M3-131 shelter_bfs origin={} hasChunkAtOrigin={} airCells={} firstUnloaded={}",
                origin, level.hasChunkAt(origin), air, firstUnloaded);
    }

    /** シェルター周囲(9x9チャンク)を事前読込し、階段・D5接続・地上入口境界の未読込によるRoomAir停止を防ぐ。 */
    private static void preloadShelterChunks(ServerLevel level, BlockPos center) {
        int cx = center.getX() >> 4;
        int cz = center.getZ() >> 4;
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                level.getChunk(cx + dx, cz + dz);
            }
        }
    }

    /** 寝台等のPOI登録タスクをlevel.close()前に完了させ、閉鎖後のSectionStorage待機を防ぐ。 */
    private static void drainServerTasks(ServerLevel level) {
        var drained = new java.util.concurrent.atomic.AtomicBoolean();
        var server = level.getServer();
        server.tell(new net.minecraft.server.TickTask(server.getTickCount(), () -> drained.set(true)));
        server.managedBlock(drained::get);
    }

    private static BlockPos findOutdoorPos(ServerLevel level, BlockPos entrance) {
        level.getChunkAt(entrance);
        for (int r = 0; r <= 6; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    var p = entrance.offset(dx, 0, dz);
                    level.getChunkAt(p);
                    if (level.getBlockState(p).isAir() && level.getBlockState(p.above()).isAir()
                            && level.canSeeSky(p.above())) {
                        return p;
                    }
                }
            }
        }
        return entrance;
    }

    private static double gameSeconds(DayLengthHistory history, long to) {
        double sum = 0.0;
        for (var iv : history.intervals(0L, to)) {
            sum += GameTime.gameSeconds(iv.endTick() - iv.startTick(), iv.ticksPerDay());
        }
        return sum;
    }

    private static List<BlockPos> findShelterBeds(ServerLevel level, BlockPos spawn) {
        var beds = new ArrayList<BlockPos>();
        for (int dx = -12; dx <= 12; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -12; dz <= 12; dz++) {
                    var p = spawn.offset(dx, dy, dz);
                    var state = level.getBlockState(p);
                    if (state.getBlock() instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.HEAD) {
                        beds.add(p);
                    }
                }
            }
        }
        return beds;
    }

    private static void openVentilatedKitchen(ServerLevel level, RoomAir rooms, BlockPos center) {
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                if (Math.abs(x) == 2 || Math.abs(z) == 2) {
                    for (int y = 0; y <= 2; y++) {
                        var p = center.offset(x, y, z);
                        level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
                        rooms.changed(p);
                    }
                }
            }
        }
    }

    private static net.minecraft.world.level.block.entity.BlockEntity placeSimmerHearth(
            ServerLevel level, RoomAir rooms, BlockPos pos, long tick) throws Exception {
        var hearthBlock = BuiltInRegistries.BLOCK.get(AshenFrontierCore.id("hearth"));
        level.setBlock(pos, hearthBlock.defaultBlockState(), 3);
        rooms.changed(pos);
        var actor = level.getBlockEntity(pos);
        actor.onLoad();
        var placed = actor.getClass().getDeclaredMethod("placed");
        placed.setAccessible(true);
        placed.invoke(actor);
        var tag = actor.saveWithFullMetadata(level.registryAccess());
        tag.putString("selected", "ashen_frontier:agriculture/cooked_staple");
        tag.putDouble("temperature_k", 400.0);
        tag.putDouble("fuel_j", 32_000_000.0);
        tag.putString("fuel_profile", "ashen_frontier:dry_wood");
        tag.putDouble("heating_value", 16_000_000.0);
        tag.putLong("last_tick", tick);
        actor.loadWithComponents(tag, level.registryAccess());
        var setLit = actor.getClass().getDeclaredMethod("setLit", boolean.class);
        setLit.setAccessible(true);
        setLit.invoke(actor, true);
        return actor;
    }

    private static void movePlayer(SurvivalGameTests.Person person, BlockPos pos) {
        person.player.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        person.runtime.capture();
        FoodStorageService.player(new PlayerTickEvent.Post(person.player));
    }

    private static void advanceAllClocks(GameTestHelper h, EnvironmentConnectionGameTests.Fixture fixture,
            List<SurvivalGameTests.Person> people, BlockPos cropPos, long tick) {
        advanceAllClocks(h, fixture, people, cropPos, tick, true);
    }

    private static void advanceAllClocks(GameTestHelper h, EnvironmentConnectionGameTests.Fixture fixture,
            List<SurvivalGameTests.Person> people, BlockPos cropPos, long tick, boolean tickCrop) {
        var level = fixture.level;
        var storage = FoodStorageData.get(level);
        var provider = EnvironmentProvider.get(level);
        var rooms = RoomAir.get(level);
        long now = level.getGameTime();
        // 4人同室の呼吸イベントがRoomHistory.LIMIT(1024)を超えてFoodStorage未評価区間より先へ圧縮されないよう、
        // 時刻短縮でも最大2,400 tick刻みで生理・気象・室内空気・食品保管を同期進行させる。
        while (now < tick) {
            long step = Math.min(tick, now + 2_400L);
            EnvironmentBudget.beginTick(level.getServer());
            ExposureGameTests.settle(h, fixture, people, step);
            for (var person : people) {
                FoodStorageService.player(new PlayerTickEvent.Post(person.player));
            }
            for (int n = 0; n < 64; n++) {
                EnvironmentBudget.beginTick(level.getServer());
                provider.work(Long.MAX_VALUE, 8192);
                rooms.work();
                storage.work();
            }
            now = step;
        }
        if (tickCrop) {
            var cropState = level.getBlockState(cropPos);
            cropState.tick(level, cropPos, level.random);
            for (int n = 0; n < 8; n++) {
                rooms.work();
                provider.work(Long.MAX_VALUE, 8192);
            }
            cropState.tick(level, cropPos, level.random);
        }
    }

    private static void eatStarterFood(GameTestHelper h, SurvivalGameTests.Person person) {
        var rations = RelicContent.item("preserved_rations");
        var cans = RelicContent.item("canned_food");
        for (int eaten = 0; eaten < 3 && person.runtime.data.body.energy < 15_000_000.0; eaten++) {
            boolean ateAny = false;
            for (int i = 0; i < person.player.getInventory().items.size(); i++) {
                var stack = person.player.getInventory().items.get(i);
                if (stack.isEmpty() || (!stack.is(rations) && !stack.is(cans))) continue;
                var prev = person.player.getMainHandItem();
                if (i != person.player.getInventory().selected) {
                    person.player.getInventory().items.set(i, ItemStack.EMPTY);
                    person.player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                }
                if (FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.START)) {
                    int countBefore = person.player.getMainHandItem().getCount();
                    boolean finished = FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.FINISH);
                    var level = person.player.serverLevel();
                    for (int n = 0; n < 2000 && !finished && person.player.getMainHandItem().getCount() == countBefore; n++) {
                        EnvironmentBudget.beginTick(level.getServer());
                        EnvironmentProvider.get(level).work(Long.MAX_VALUE, 8192);
                        RoomAir.get(level).work();
                        FoodStorageData.get(level).work();
                        IntakeService.retry();
                        var probe = io.github.rs0325.ashenfrontier.core.food.FoodHistoryQuery.request(
                                person.player, person.player.getMainHandItem(), level.getGameTime());
                        if (probe.reason().isPresent()) {
                            h.fail("M2初期食品の保管履歴エラー: player=" + person.player.getGameProfile().getName()
                                    + " tick=" + level.getGameTime() + " item=" + person.player.getMainHandItem().getItem()
                                    + " reason=" + probe.reason().get());
                        }
                    }
                    var finalProbe = io.github.rs0325.ashenfrontier.core.food.FoodHistoryQuery.request(
                            person.player, person.player.getMainHandItem(), level.getGameTime());
                    var finalCheck = IntakeService.check(person.player, finalProbe.value().orElse(person.player.getMainHandItem()), false);
                    if (!finished && person.player.getMainHandItem().getCount() == countBefore) {
                        var dump = FoodStorageData.get(level).save(new CompoundTag(), level.registryAccess());
                        var holderInfo = new StringBuilder();
                        for (var hTag : dump.getList("holders", 10)) {
                            var row = (CompoundTag) hTag;
                            if (!row.getUUID("id").equals(person.player.getUUID())) continue;
                            var spans = row.getList("spans", 10);
                            holderInfo.append("spans=").append(spans.size());
                            if (!spans.isEmpty()) {
                                var s = spans.getCompound(0);
                                var sp = BlockPos.of(s.getLong("position"));
                                long th = s.getLong("through");
                                long to = Math.min(s.getLong("to"), th + 600);
                                var eq = EnvironmentQuery.query(level, sp, th, to);
                                holderInfo.append(" first=[pos=").append(sp)
                                        .append(" from=").append(s.getLong("from"))
                                        .append(" through=").append(th)
                                        .append(" to=").append(s.getLong("to"))
                                        .append(" target=").append(s.getLong("target"))
                                        .append(" closed=").append(s.getBoolean("closed"))
                                        .append(" eqVals=").append(eq.values().map(List::size).orElse(-1))
                                        .append(" eqReason=").append(eq.reason()).append("]");
                            }
                        }
                        h.fail("M2初期食品の実摂取確定: player=" + person.player.getGameProfile().getName()
                                + " tick=" + level.getGameTime() + " item=" + person.player.getMainHandItem().getItem()
                                + " count=" + person.player.getMainHandItem().getCount() + "/" + countBefore
                                + " probePresent=" + finalProbe.value().isPresent()
                                + " check=" + finalCheck.accepted() + ":" + finalCheck.reason()
                                + " " + holderInfo);
                    }
                    SurvivalGameTests.drain(h, person.runtime);
                    ateAny = true;
                }
                if (i != person.player.getInventory().selected) {
                    var remaining = person.player.getMainHandItem();
                    person.player.setItemInHand(InteractionHand.MAIN_HAND, prev);
                    if (!remaining.isEmpty()) person.player.getInventory().items.set(i, remaining);
                }
                break;
            }
            if (!ateAny) break;
        }
    }

    private static void drinkStarterWater(GameTestHelper h, SurvivalGameTests.Person person, double targetKg) {
        var waterItem = RelicContent.item("sealed_water_container");
        int sips = (int) Math.ceil(targetKg / 0.25);
        int taken = 0;
        for (int i = 0; i < person.player.getInventory().items.size() && taken < sips; i++) {
            var stack = person.player.getInventory().items.get(i);
            if (stack.isEmpty() || !stack.is(waterItem)) continue;
            if (stack.getOrDefault(RelicProperties.CONTENT_MASS, 0.0) <= 0.0) continue;
            var single = stack.split(1);
            var prev = person.player.getMainHandItem();
            person.player.setItemInHand(InteractionHand.MAIN_HAND, single);
            while (taken < sips && person.player.getMainHandItem().getOrDefault(RelicProperties.CONTENT_MASS, 0.0) > 0.0) {
                if (!FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.START)) break;
                h.assertTrue(FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.FINISH),
                        "M2初期水の飲水確定");
                taken++;
            }
            var left = person.player.getMainHandItem();
            person.player.setItemInHand(InteractionHand.MAIN_HAND, prev);
            if (!left.isEmpty()) person.player.getInventory().add(left);
        }
    }

    private static double countWaterKg(Container chest) {
        double sum = 0.0;
        for (int i = 0; i < chest.getContainerSize(); i++) {
            var s = chest.getItem(i);
            if (!s.isEmpty() && s.has(RelicProperties.CONTENT_MASS)) {
                sum += s.get(RelicProperties.CONTENT_MASS) * s.getCount();
            }
        }
        return sum;
    }

    private static void equipStandardClothing(SurvivalGameTests.Person person) {
        person.player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("padded_hood"))));
        person.player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("padded_work_coat"))));
        person.player.setItemSlot(EquipmentSlot.LEGS, new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("padded_trousers"))));
        person.player.setItemSlot(EquipmentSlot.FEET, new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("work_boots"))));
        HandEquipment.set(person.player, new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("protective_gloves"))));
        person.runtime.onEquipmentChanged();
    }

    private static void useItem32Ticks(GameTestHelper h, ServerLevel level, ServerPlayer player) {
        var stack = player.getMainHandItem();
        var res = stack.use(level, player, InteractionHand.MAIN_HAND);
        h.assertTrue(res.getResult() == InteractionResult.CONSUME, "アイテム使用開始: " + stack.getItem());
        for (int t = 0; t < 32; t++) player.doTick();
        h.assertFalse(player.isUsingItem(), "32 tick後に使用完了");
    }

    @SuppressWarnings("unchecked")
    private static void attachPlayer(ServerLevel level, ServerPlayer player) throws Exception {
        var list = level.getServer().getPlayerList();
        level.addNewPlayer(player);
        var players = PlayerList.class.getDeclaredField("players");
        players.setAccessible(true);
        var listPlayers = (List<ServerPlayer>) players.get(list);
        if (!listPlayers.contains(player)) listPlayers.add(player);
        var byId = PlayerList.class.getDeclaredField("playersByUUID");
        byId.setAccessible(true);
        ((Map<UUID, ServerPlayer>) byId.get(list)).put(player.getUUID(), player);
    }
}
