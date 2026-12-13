package io.github.rs0325.ashenfrontier.survival;

import com.mojang.logging.LogUtils;
import io.github.rs0325.ashenfrontier.climate.ClimateClock;
import io.github.rs0325.ashenfrontier.climate.ClimateQuery;
import io.github.rs0325.ashenfrontier.climate.EnvironmentConnectionGameTests;
import io.github.rs0325.ashenfrontier.climate.EnvironmentProvider;
import io.github.rs0325.ashenfrontier.climate.room.RoomAir;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.CultivatedCropEntity;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentBudget;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import io.github.rs0325.ashenfrontier.core.equipment.HandEquipment;
import io.github.rs0325.ashenfrontier.core.food.FoodHistoryQuery;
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
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.TickTask;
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
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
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
     * 本番M2（earth_002 FixedShelter・初期個別配布）/ M3（実気象・RoomAir・生理）/ M4（シェルター内実石囲い炉・通常播種灌水栽培）を接続し、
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

            var rooms = RoomAir.get(level);
            var shelterAir = rooms.sample(loc.spawn().above(), 0L);
            for (int n = 0; n < 200; n++) {
                if (shelterAir.status() != RoomAir.Status.SCANNING && shelterAir.status() != RoomAir.Status.MISSING_BOUNDARY) break;
                rooms.work();
                EnvironmentProvider.get(level).work(Long.MAX_VALUE, 8192);
                shelterAir = rooms.sample(loc.spawn().above(), 0L);
            }
            LOGGER.info("M3-131 shelter_spawn_room_air status={} ventilated={} volume={} flow={}",
                    shelterAir.status(), shelterAir.ventilated(), shelterAir.volumeM3(), shelterAir.flowM3S());
            h.assertTrue(shelterAir.confirmed(),
                    "本番FixedShelter.spawnのRoomAirが確定しない: status=" + shelterAir.status()
                            + " volume=" + shelterAir.volumeM3());
            h.assertTrue(WorldRegionQuery.isProtectedSafeZone(level, loc.spawn()), "シェルター初期位置が安全保護域に含まれる");

            var sharedWaterPos = FixedShelter.sharedWater();
            var sharedChest = (Container) level.getBlockEntity(sharedWaterPos);
            h.assertTrue(sharedChest != null && countWaterKg(sharedChest) == 336.0, "M2共有水336kgが配置されている");

            var beds = findShelterBeds(level, loc.spawn());
            h.assertTrue(beds.size() >= playerCount,
                    "FixedShelter内の実ベッド数が不足: found=" + beds.size() + " required=" + playerCount);

            var shelterSoilPos = new BlockPos(-6680, 83, -8198);
            var shelterCropPos = shelterSoilPos.above();
            var soilCheck = SoilBedQuery.query(level, shelterSoilPos);
            h.assertTrue(soilCheck.origin() != null
                    && soilCheck.origin().state() == FoodOrigin.State.CONFIRMED,
                    "FixedShelter栽培床がSoilBedQueryでCONFIRMEDを返す");

            // シェルター内の空き床へ実石囲い炉を通常設置（NBT/リフレクション注入なし）
            var hearthPos = findShelterHearthPos(level, loc.spawn());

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
                    int receivedTotal = StarterPackage.data().items().stream()
                            .mapToInt(e -> ledger.received(person.player.getUUID(), pkgVer, e.key())).sum();
                    h.assertTrue(receivedTotal == expectedClaimTotal,
                            "M2個別配布(ログイン経路)の受領総数が不一致: " + receivedTotal + "/" + expectedClaimTotal);
                    h.assertTrue(Shelter.claim(person.player, loc, -1) == 0, "受領済みの再claimで二重配布されない");
                    Shelter.read(person.player);
                    FoodStorageService.remember(person.player);
                    for (var s : person.player.getInventory().items) {
                        if (!s.isEmpty() && s.has(FoodProperties.EVIDENCE)) {
                            FoodStorage.observe(level, person.player.getUUID(), loc.spawn(), s);
                        }
                    }
                    people.add(person);
                }
                ExposureGameTests.settle(h, fixture.inner, people, 0L);

                // 通常操作（RightClickBlock）で初期栽培床へ播種し、M2共有水チェストから取り出した水で灌水する
                var lead = people.getFirst();
                sowAndWaterCrop(h, level, lead.player, shelterSoilPos, sharedChest, 4);
                placeHearthNormally(level, rooms, hearthPos, lead.player);

                long cursor = 0L;
                double maxVentCoPpm = 0.0;
                int sleepCredits = 0;

                // 仮5ゲーム日（120,000 tick = 5 × 24,000 tick）を全時計系整合で進行
                for (int day = 0; day < 5; day++) {
                    // 1) 朝（6,000 tick）: シェルター内で実M2配布の食品・水を摂取（Day 2に共有水から栽培床へ追加灌水）
                    if (day == 2) {
                        waterCropFromContainer(h, level, lead.player, shelterCropPos, sharedChest, 4);
                    }
                    for (var person : people) {
                        movePlayer(person, loc.spawn());
                        eatStarterFood(h, person);
                        drinkShelterWater(h, person, sharedChest, 1.25);
                    }
                    cursor += 6_000L;
                    advanceAllClocks(h, fixture.inner, people, shelterCropPos, cursor);

                    // 2) 昼（6,000 tick）: 地上入口へ探索移動して屋外気象に2,400 tick曝露後、シェルターへ帰還
                    for (var person : people) {
                        movePlayer(person, surfacePos);
                    }
                    cursor += 2_400L;
                    advanceAllClocks(h, fixture.inner, people, shelterCropPos, cursor);

                    for (var person : people) {
                        movePlayer(person, loc.spawn());
                        drinkShelterWater(h, person, sharedChest, 1.25);
                    }
                    cursor += 3_600L;
                    advanceAllClocks(h, fixture.inner, people, shelterCropPos, cursor);

                    // 3) 夕方（6,000 tick）: Day 0にシェルター内の実石囲い炉へ通常燃料投入・摩擦着火し、換気燃焼でCO安全域を確認
                    if (day == 0) {
                        cursor = igniteHearthNormally(h, fixture.inner, people, hearthPos, cursor, 2);
                        h.assertTrue(level.getBlockState(hearthPos).getValue(BlockStateProperties.LIT),
                                "シェルター内の実石囲い炉が摩擦着火で点火する");
                        for (int sec = 1; sec <= 30; sec++) {
                            cursor += 20L;
                            SurvivalGameTests.time(level, cursor);
                            EnvironmentBudget.beginTick(level.getServer());
                            level.getBlockState(hearthPos).tick(level, hearthPos, level.random);
                            ExposureGameTests.settle(h, fixture.inner, people, cursor);
                        }
                        for (int n = 0; n < 32 && !rooms.sample(hearthPos.above(), cursor).confirmed(); n++) {
                            rooms.work();
                            EnvironmentProvider.get(level).work(Long.MAX_VALUE, 8192);
                        }
                        var roomAtHearth = rooms.sample(hearthPos.above(), cursor);
                        h.assertTrue(roomAtHearth.confirmed() && roomAtHearth.state().isPresent(),
                                "換気燃焼後のシェルター内RoomAirが確定している");
                        double ventCoPpm = roomAtHearth.state().orElseThrow().co() * 1e6;
                        maxVentCoPpm = Math.max(maxVentCoPpm, ventCoPpm);
                        h.assertTrue(ventCoPpm < 205.0, "換気燃焼中にCOが急性域を超えた: ppm=" + ventCoPpm);
                        extinguishHearthNormally(level, lead.player, hearthPos);

                        for (var person : people) {
                            eatStarterFood(h, person);
                            drinkShelterWater(h, person, sharedChest, 1.25);
                        }
                        cursor = (day + 1) * 24_000L - 6_000L;
                        advanceAllClocks(h, fixture.inner, people, shelterCropPos, cursor);
                    } else {
                        for (var person : people) {
                            eatStarterFood(h, person);
                            drinkShelterWater(h, person, sharedChest, 1.25);
                        }
                        cursor += 6_000L;
                        advanceAllClocks(h, fixture.inner, people, shelterCropPos, cursor);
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
                    advanceAllClocks(h, fixture.inner, people, shelterCropPos, cursor);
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

                // Day 0夕方以降tickされていない実石囲い炉を5日後に復帰させ、大刻み経過後もreplaying停滞なくlast_tick>=cursorまで追いつくことを確認
                var hearthBe = level.getBlockEntity(hearthPos);
                h.assertTrue(hearthBe != null, "シェルター内の実石囲い炉BlockEntityが存在する");
                long hearthLastTick = hearthBe.saveWithoutMetadata(level.registryAccess()).getLong("last_tick");
                h.assertTrue(hearthLastTick < cursor - 50_000L,
                        "5日経過時点で実石囲い炉が休止状態(Day 0付近)である: last_tick=" + hearthLastTick);
                var resumedHearthAir = rooms.sample(hearthPos.above(), cursor);
                for (int n = 0; n < 4096 && (hearthLastTick < cursor || !resumedHearthAir.confirmed()); n++) {
                    EnvironmentBudget.beginTick(level.getServer());
                    EnvironmentProvider.get(level).work(Long.MAX_VALUE, 8192);
                    rooms.work();
                    level.getBlockState(hearthPos).tick(level, hearthPos, level.random);
                    hearthLastTick = hearthBe.saveWithoutMetadata(level.registryAccess()).getLong("last_tick");
                    resumedHearthAir = rooms.sample(hearthPos.above(), cursor);
                }
                h.assertTrue(hearthLastTick >= cursor && resumedHearthAir.confirmed(),
                        "5日大刻み経過後の休止設備復帰でreplaying停滞せずlast_tick>=cursorへ追いつく: last_tick="
                                + hearthLastTick + " cursor=" + cursor + " status=" + resumedHearthAir.status());

                // シェルター確認済み栽培床も5日間通して同一時計系で生育前進していることを確認
                var cropBe = (CultivatedCropEntity) level.getBlockEntity(shelterCropPos);
                var cropData = cropBe.domainData();
                h.assertTrue(cropData.getDouble("progress") > 0.0 && cropData.getLong("last_tick") >= 100_000L,
                        "シェルター確認済み栽培床が5日間通して生育前進: progress=" + cropData.getDouble("progress")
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
     * 悪条件の別シナリオで各症状（脱水・栄養不足・低体温・CO蓄積・感染発症）が実際に発生し、
     * それぞれ対策（清浄水/食事、防寒装備＋実炉加温屋内、換気＋消火、洗浄＋包帯予防/医療品治療）が機能することを検証する。
     */
    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "m3_shelter_131_adverse", timeoutTicks = 800)
    public static void adverseConditionsTriggerSymptomsAndCountermeasuresWork(GameTestHelper h) throws Exception {
        try (var fixture = new EnvironmentConnectionGameTests.Fixture(h)) {
            var level = fixture.level;
            var rooms = RoomAir.get(level);
            var coldHighPos = new BlockPos(fixture.pos.getX() + 16, 260, fixture.pos.getZ());
            var coldPoolPos = coldHighPos.east(2);
            level.setBlock(coldHighPos.below(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(coldPoolPos.below(), Blocks.STONE.defaultBlockState(), 3);
            for (var d : Direction.Plane.HORIZONTAL) {
                level.setBlock(coldPoolPos.relative(d), Blocks.STONE.defaultBlockState(), 3);
            }
            for (int y = coldHighPos.getY(); y < level.getMaxBuildHeight(); y++) {
                level.setBlock(new BlockPos(coldHighPos.getX(), y, coldHighPos.getZ()), Blocks.AIR.defaultBlockState(), 3);
            }
            level.setBlock(coldPoolPos, Blocks.WATER.defaultBlockState(), 3);

            try (var person = new SurvivalGameTests.Person(level, fixture.pos.offset(1, 0, 0), "m3_131_adverse")) {
                level.addNewPlayer(person.player);
                long cursor = 0L;
                ExposureGameTests.settle(h, fixture, List.of(person), cursor);

                // 1) 脱水・栄養不足の発症（生理値の直接上書きなし、無飲食2.5日） -> 飲食対策で回復
                for (int i = 0; i < 10; i++) {
                    cursor += 6_000L;
                    ExposureGameTests.settle(h, fixture, List.of(person), cursor);
                }
                double dehydratedWater = person.runtime.data.body.water;
                double hungryEnergy = person.runtime.data.body.energy;
                h.assertTrue(dehydratedWater < 38.5 && hungryEnergy < 5_000_000.0,
                        "無飲食2.5日で脱水・栄養不足が進行: water=" + dehydratedWater + " energy=" + hungryEnergy);

                feedAndHydrate(h, fixture, person, cursor, 12, 4);
                h.assertTrue(person.runtime.data.body.water > dehydratedWater + 2.0
                        && person.runtime.data.body.energy > hungryEnergy + 5_000_000.0,
                        "補水・食事で脱水/栄養不足が回復");

                // 2) 低体温（無装備・実水溜まり浸水・高所寒冷） -> 防寒装備＋実石囲い炉加温屋内で回復
                movePlayer(person, coldPoolPos);
                cursor += 60L;
                ExposureGameTests.settle(h, fixture, List.of(person), cursor);
                movePlayer(person, coldHighPos);
                for (int step = 0; step < 45; step++) {
                    cursor += 600L;
                    ExposureGameTests.settle(h, fixture, List.of(person), cursor);
                }
                double coldCore = person.runtime.data.body.core;
                double coldSkin = person.runtime.data.body.skin;
                h.assertTrue(coldCore < 309.8 && coldSkin < 288.15 && person.runtime.data.body.coldDanger > 0,
                        "無装備・実浸水・高所寒冷で低体温/寒冷危険症状が発症: core=" + coldCore + " skin=" + coldSkin
                                + " coldDanger=" + person.runtime.data.body.coldDanger);

                equipStandardClothing(person);
                movePlayer(person, fixture.pos.offset(1, 0, 0));
                placeHearthNormally(level, rooms, fixture.pos, person.player);
                cursor = igniteHearthNormally(h, fixture, List.of(person), fixture.pos, cursor, 8);
                h.assertTrue(level.getBlockState(fixture.pos).getValue(BlockStateProperties.LIT), "加温用の実石囲い炉が点火する");
                for (int step = 0; step < 48; step++) {
                    cursor += 600L;
                    SurvivalGameTests.time(level, cursor);
                    drainHearth(level, rooms, fixture.pos, cursor);
                    ExposureGameTests.settle(h, fixture, List.of(person), cursor);
                }
                h.assertTrue(person.runtime.data.body.skin > coldSkin + 5.0
                        && person.runtime.data.body.core > coldCore
                        && person.runtime.data.body.coldDanger == 0,
                        "防寒装備＋実炉加温屋内復帰で寒冷危険症状が解消し皮膚温・深部体温が回復: core " + coldCore + "->" + person.runtime.data.body.core
                                + " skin " + coldSkin + "->" + person.runtime.data.body.skin);

                // 3) 狭小・低換気室（27m³・単一煙突）での実炉燃焼によるCO蓄積 -> 消火＋開放換気でCO濃度・曝露負荷回復
                if (!level.getBlockState(fixture.pos).getValue(BlockStateProperties.LIT)) {
                    cursor = igniteHearthNormally(h, fixture, List.of(person), fixture.pos, cursor, 4);
                } else {
                    addFuelBranches(level, person.player, fixture.pos, 4);
                }
                h.assertTrue(level.getBlockState(fixture.pos).getValue(BlockStateProperties.LIT),
                        "狭小室CO検証用の実石囲い炉が燃焼中である");
                for (int sec = 1; sec <= 80; sec++) {
                    cursor += 20L;
                    SurvivalGameTests.time(level, cursor);
                    drainHearth(level, rooms, fixture.pos, cursor);
                    ExposureGameTests.settle(h, fixture, List.of(person), cursor);
                }
                double coAfterPoorVent = rooms.sample(fixture.pos.above(), cursor).state().orElseThrow().co();
                double coLoadAfterPoorVent = person.runtime.data.exposure.load[0];
                h.assertTrue(coAfterPoorVent > 5e-6 && coLoadAfterPoorVent > 0.0,
                        "狭小室の実炉燃焼でCO濃度と曝露負荷が上昇: co=" + coAfterPoorVent + " load=" + coLoadAfterPoorVent);

                extinguishHearthNormally(level, person.player, fixture.pos);
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        if (Math.abs(x) == 2 || Math.abs(z) == 2) {
                            for (int y = 0; y <= 2; y++) {
                                var wallPos = fixture.pos.offset(x, y, z);
                                level.setBlock(wallPos, Blocks.AIR.defaultBlockState(), 3);
                                rooms.changed(wallPos);
                            }
                        }
                    }
                }
                fixture.ready(h, cursor, cursor);
                for (int sec = 1; sec <= 60; sec++) {
                    cursor += 20L;
                    ExposureGameTests.settle(h, fixture, List.of(person), cursor);
                }
                h.assertTrue(person.runtime.data.exposure.load[0] < coLoadAfterPoorVent,
                        "消火＋開放換気でCO曝露負荷が減少: before=" + coLoadAfterPoorVent + " after=" + person.runtime.data.exposure.load[0]);

                // 4) 感染の発症と対策比較（未処置 vs 洗浄＋包帯予防、さらに発症後の医療品治療＋実飲食による重傷回復）
                // 同一初期状態・同一決定論シード（咬傷感染成立かつ洗浄＋包帯予防成立）で処置有無の差を公平に検証
                try (var treated = new SurvivalGameTests.Person(level, fixture.pos.offset(1, 0, 0), "m3_131_inf_treated");
                     var untreated = new SurvivalGameTests.Person(level, fixture.pos.offset(1, 0, 1), "m3_131_inf_untreated")) {
                    level.addNewPlayer(treated.player);
                    level.addNewPlayer(untreated.player);
                    ExposureGameTests.settle(h, fixture, List.of(treated, untreated), cursor);

                    // 実被弾(hit)で重傷 I >= 40 を付与した後に、両者へ同一決定論シードを設定して動物咬傷接触を発生
                    treated.runtime.hit(9.0, 0.0, 0.0);
                    SurvivalGameTests.drain(h, treated.runtime);
                    h.assertTrue(treated.runtime.data.body.injury >= 40.0, "実被弾で重傷 I >= 40 になる");
                    long infSeed = findSeedForBiteAndProphylaxis();
                    treated.runtime.data.infection.rngSeed = infSeed;
                    treated.runtime.data.infection.rollSequence = 0;
                    untreated.runtime.data.infection.rngSeed = infSeed;
                    untreated.runtime.data.infection.rollSequence = 0;
                    h.assertTrue(InfectionContactEvent.animalBite(treated.player, 2.0, 0.0), "処置側の動物咬傷接触");
                    h.assertTrue(InfectionContactEvent.animalBite(untreated.player, 2.0, 0.0), "未処置側の動物咬傷接触");
                    ExposureGameTests.settle(h, fixture, List.of(treated, untreated), cursor);
                    h.assertTrue(treated.runtime.data.infection.track(Infection.Type.ZOONOTIC).phase == Infection.Phase.INCUBATING
                            && untreated.runtime.data.infection.track(Infection.Type.ZOONOTIC).phase == Infection.Phase.INCUBATING,
                            "両者がZOONOTIC潜伏期に入る");

                    // 処置側のみ清浄水Shift洗浄＋Tier 0包帯を実施
                    var washWater = new ItemStack(RelicContent.item("sealed_water_container"), 1);
                    washWater.set(RelicProperties.CONTENT_MASS, 1.0);
                    washWater.set(NatureProperties.QUALITY, AshenFrontierCore.id("clean_water"));
                    treated.player.setItemInHand(InteractionHand.MAIN_HAND, washWater);
                    treated.player.setShiftKeyDown(true);
                    useItem32Ticks(h, level, treated.player);
                    treated.player.setShiftKeyDown(false);
                    treated.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RelicContent.item("bandage"), 1));
                    useItem32Ticks(h, level, treated.player);
                    ExposureGameTests.settle(h, fixture, List.of(treated, untreated), cursor);
                    h.assertTrue(treated.runtime.data.infection.washedAndBandaged(), "清浄水洗浄＋包帯が適用される");

                    // 潜伏期間（ZOONOTIC: 64,800 GAME秒 = 18,000 tick）を超えて20,000 tick経過（実飲食で支持療法を維持）
                    double beforeHeal = treated.runtime.data.body.injury;
                    for (int i = 0; i < 10; i++) {
                        feedAndHydrate(h, fixture, treated, cursor, 4, 2);
                        if (i % 3 == 0) {
                            feedAndHydrate(h, fixture, untreated, cursor, 8, 2);
                        }
                        cursor += 2_000L;
                        ExposureGameTests.settle(h, fixture, List.of(treated, untreated), cursor);
                    }

                    // 未処置側は発症（ACTIVE・severity>=1）、処置側は発症せず重傷からも回復
                    var untreatedTrack = untreated.runtime.data.infection.track(Infection.Type.ZOONOTIC);
                    h.assertTrue(untreatedTrack.phase == Infection.Phase.ACTIVE
                            && untreated.runtime.data.infection.hasActiveInfection()
                            && untreated.runtime.data.infection.severity() >= 1,
                            "未処置側は潜伏期間後にZOONOTIC感染を発症する: phase=" + untreatedTrack.phase
                                    + " severity=" + untreated.runtime.data.infection.severity());
                    h.assertTrue(treated.runtime.data.infection.track(Infection.Type.ZOONOTIC).phase == Infection.Phase.NONE
                            && !treated.runtime.data.infection.hasActiveInfection()
                            && treated.runtime.data.infection.severity() == 0,
                            "洗浄＋包帯予防でZOONOTIC感染の発症が防がれる");
                    h.assertTrue(treated.runtime.data.body.injury < 40.0 && treated.runtime.data.body.injury < beforeHeal - 5.0,
                            "洗浄＋包帯＋実飲食で重傷から回復する: before=" + beforeHeal + " after=" + treated.runtime.data.body.injury);

                    // 発症済み未処置側へ遺物医療品を使用すると残り発症期間が75%短縮される
                    double remainingBeforeMed = untreatedTrack.remainingGameSeconds;
                    untreated.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RelicContent.item("medical_supplies"), 1));
                    useItem32Ticks(h, level, untreated.player);
                    ExposureGameTests.settle(h, fixture, List.of(untreated), cursor);
                    h.assertTrue(untreatedTrack.remainingGameSeconds < remainingBeforeMed * 0.35,
                            "医療品使用で発症中感染の残り期間が短縮される: " + remainingBeforeMed + " -> " + untreatedTrack.remainingGameSeconds);
                }
            }
        }
        h.succeed();
    }

    /**
     * 気絶復帰・チーム回収権限（Part 1: PlayerList.respawn制約のためserver.overworld()上のモックShelter.Locationで検証）と、
     * 本番earth_002 FixedShelter上でのDay 2後入り・全ロスト再開・保存往復（Part 2）を検証する。
     */
    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "m3_shelter_131_recovery", timeoutTicks = 400)
    @SuppressWarnings("unchecked")
    public static void faintingRecoveryPermissionsAndRealShelterRestart(GameTestHelper h) throws Exception {
        // Part 1: PlayerList.respawnはserver.overworld()へ復帰するため、server.overworld()＋モックShelter.Locationで
        // 気絶復帰・単一遺留品・端末モジュール保持・別チーム拒否・同チーム回収成功・全ロスト知識回復を検証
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

            // 回収権限: 別チーム拒否 -> 同チーム回収成功
            var bags = mainLevel.getEntitiesOfClass(BelongingsEntity.class, box, b -> first.player.getUUID().equals(b.ownerId()));
            h.assertTrue(bags.size() == 1, "遺留品が1個だけ生成される");
            var bag = bags.getFirst();
            h.assertTrue(bag.claim(outsider.player) == BelongingsEntity.ClaimResult.DENIED, "別チームは遺留品回収を拒否される");
            teammate.player.getInventory().clearContent();
            var mateResult = bag.claim(teammate.player);
            h.assertTrue(mateResult == BelongingsEntity.ClaimResult.CLAIMED_ALL || mateResult == BelongingsEntity.ClaimResult.CLAIMED_PARTIAL,
                    "同チームは遺留品回収に成功する: result=" + mateResult);
            int mateItems = teammate.player.getInventory().items.stream().mapToInt(ItemStack::getCount).sum();
            h.assertTrue(mateItems > 0, "同チーム回収で実際にアイテムを取得した: count=" + mateItems);

            // 物資全ロスト（所持品空）でも再配布せず、固定点再閲覧で知識を回復できる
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

        // Part 2: 本番earth_002 FixedShelterのloc.spawn()での後入り（Day 2）と再起動（StarterLedger / ShelterSoil / FoodStorageData / 共有水）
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
            try (var late2 = new SurvivalGameTests.Person(level, loc.spawn(), "m3_131_recLate2")) {
                level.addNewPlayer(late2.player);
                ExposureGameTests.settle(h, fixture.inner, List.of(late2), 48_000L);
                int lateReceived = StarterPackage.data().items().stream()
                        .mapToInt(e -> starterLedger.received(late2.player.getUUID(), pkgVer, e.key())).sum();
                h.assertTrue(lateReceived == expectedTotal, "後入りプレイヤーがloc.spawn()で個別配布を受領: " + lateReceived);
                h.assertTrue(level.getGameTime() == 48_000L
                        && Math.abs(gameSeconds(ClimateQuery.dayLengthHistory(level).orElseThrow(), 48_000L) - 2 * 86_400.0) < 1e-6,
                        "後入りで全球時計・気象を巻き戻さない");

                // 後入りプレイヤーの配布食品をFoodStorageへ実登録し、保存往復で実エントリが保持されることを確認する
                FoodStorageService.remember(late2.player);
                int observedFoods = 0;
                for (var s : late2.player.getInventory().items) {
                    if (!s.isEmpty() && s.has(FoodProperties.EVIDENCE)) {
                        FoodStorage.observe(level, late2.player.getUUID(), loc.spawn(), s);
                        observedFoods++;
                    }
                }
                h.assertTrue(observedFoods > 0, "後入りプレイヤーの配布食品をFoodStorageへ実登録");

                // 全ロスト後に少し経過して渇きが生じた状態で共有水チェストから1本取り出して実飲水でき、再起動後も再補充されないことを確認
                ExposureGameTests.settle(h, fixture.inner, List.of(late2), 50_400L);
                FoodStorageService.player(new PlayerTickEvent.Post(late2.player));
                var takenWater = sharedChest.getItem(0).split(1);
                sharedChest.setChanged();
                late2.player.getInventory().clearContent();
                late2.player.setItemInHand(InteractionHand.MAIN_HAND, takenWater);
                h.assertTrue(FoodUse.request(late2.player, InteractionHand.MAIN_HAND, FoodUse.Action.START)
                        && FoodUse.request(late2.player, InteractionHand.MAIN_HAND, FoodUse.Action.FINISH),
                        "全ロスト後に共有水から実飲水できる");

                var ledgerTag = starterLedger.save(new CompoundTag(), level.registryAccess());
                var restoredLedger = StarterLedger.load(ledgerTag, level.registryAccess());
                h.assertTrue(restoredLedger.received(late2.player.getUUID(), pkgVer, "water") == 15,
                        "StarterLedger保存往復で後入り受領記録を保持");

                var soilTag = ShelterSoil.get(level).save(new CompoundTag(), level.registryAccess());
                var restoredSoil = ShelterSoil.load(soilTag, level.registryAccess());
                h.assertTrue(restoredSoil.initialized(), "ShelterSoil保存往復で初期化済み状態を保持");

                var foodTag = FoodStorageData.get(level).save(new CompoundTag(), level.registryAccess());
                int savedFoodsCount = foodTag.getList("foods", Tag.TAG_COMPOUND).size();
                var restoredFood = FoodStorageData.load(level.getServer(), foodTag, level.registryAccess());
                var restoredFoodTag = restoredFood.save(new CompoundTag(), level.registryAccess());
                var restoredHolders = restoredFoodTag.getList("holders", Tag.TAG_COMPOUND);
                var restoredFoods = restoredFoodTag.getList("foods", Tag.TAG_COMPOUND);
                boolean hasLateHolder = false;
                for (int i = 0; i < restoredHolders.size(); i++) {
                    if (late2.player.getUUID().equals(restoredHolders.getCompound(i).getUUID("id"))) {
                        hasLateHolder = true;
                        break;
                    }
                }
                int lateFoodCount = 0;
                for (int i = 0; i < restoredFoods.size(); i++) {
                    if (late2.player.getUUID().equals(restoredFoods.getCompound(i).getUUID("holder"))) {
                        lateFoodCount++;
                    }
                }
                h.assertTrue(restoredFoodTag.getInt("format") == 2 && savedFoodsCount > 0
                                && restoredFoods.size() == savedFoodsCount && hasLateHolder && lateFoodCount > 0,
                        "FoodStorageData保存往復でobserve済み実エントリを保持: holders=" + restoredHolders.size()
                                + " foods=" + restoredFoods.size() + "/" + savedFoodsCount + " lateFoods=" + lateFoodCount);

                FixedShelter.initialize(level);
                h.assertTrue(countWaterKg(sharedChest) == 335.0, "再起動後のFixedShelter.initializeで共有水を再補充しない");
            }
        }
        h.succeed();
    }

    /**
     * 時刻短縮試験の全時計系整合:
     * /set time 相当（level.setDayTime のみ変更）では気象・日長履歴・生理・食品腐敗（FoodStorageData.query経由）・栽培のいずれも積算されないこと、
     * および単調 gameTime を日長変更境界込みで進めたとき全5時計系が整合して進行することを検証する。
     */
    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "m3_shelter_131_clocks", timeoutTicks = 400)
    public static void clockIntegrityAcrossWeatherPhysiologyFoodRotAndCropsIgnoresDayTime(GameTestHelper h) throws Exception {
        try (var fixture = new ShelterFixture(h)) {
            var level = fixture.level;
            FixedShelter.initialize(level);
            var loc = FixedShelter.location(level);
            preloadShelterChunks(level, loc.spawn());
            var soilPos = new BlockPos(-6680, 83, -8198);
            var cropPos = soilPos.above();

            try (var person = new SurvivalGameTests.Person(level, loc.spawn(), "m3_131_clock")) {
                level.addNewPlayer(person.player);
                sowAndWaterCrop(h, level, person.player, soilPos, null, 4);
                var cropEntity = (CultivatedCropEntity) level.getBlockEntity(cropPos);

                var trackedFood = Tier0IntegrationGameTests.confirmedCookedFood("cooked_staple", 0L);
                person.player.setItemInHand(InteractionHand.MAIN_HAND, trackedFood);
                FoodStorageService.remember(person.player);
                FoodStorage.observe(level, person.player.getUUID(), loc.spawn(), trackedFood);
                ExposureGameTests.settle(h, fixture.inner, List.of(person), 0L);

                double waterBefore = person.runtime.data.body.water;
                double energyBefore = person.runtime.data.body.energy;
                double cropBefore = cropEntity.domainData().getDouble("progress");
                double gameSecBefore = gameSeconds(ClimateQuery.dayLengthHistory(level).orElseThrow(), 0L);
                double rotBefore = queryFoodRotSeconds(h, level, trackedFood, 0L);
                var weatherBefore = requireWeatherSample(h, level, loc.spawn(), 0L);

                // 1) /set time 相当（dayTimeのみ +48,000 tick = 2日分進める）: 全5時計系（気象・日長・生理・食品腐敗・栽培）が進まないこと
                level.setDayTime(level.getDayTime() + 48_000L);
                ExposureGameTests.settle(h, fixture.inner, List.of(person), 0L);
                FoodStorageData.get(level).work();
                level.getBlockState(cropPos).tick(level, cropPos, level.random);

                var weatherAfterDayTime = requireWeatherSample(h, level, loc.spawn(), 0L);
                h.assertTrue(Math.abs(weatherAfterDayTime.temperatureK() - weatherBefore.temperatureK()) < 1e-9
                        && Math.abs(weatherAfterDayTime.pressurePa() - weatherBefore.pressurePa()) < 1e-9
                        && Math.abs(weatherAfterDayTime.relativeHumidity() - weatherBefore.relativeHumidity()) < 1e-9,
                        "setDayTimeのみで気象状態が変化した");
                h.assertTrue(gameSeconds(ClimateQuery.dayLengthHistory(level).orElseThrow(), 0L) == gameSecBefore,
                        "setDayTimeのみで日長履歴GAME秒が進んだ");
                h.assertTrue(person.runtime.data.body.water == waterBefore
                        && person.runtime.data.body.energy == energyBefore
                        && person.runtime.data.cursor == 0L,
                        "setDayTimeのみで生理が進んだ");
                h.assertTrue(cropEntity.domainData().getDouble("progress") == cropBefore,
                        "setDayTimeのみで栽培が進んだ");
                double rotAfterDayTime = queryFoodRotSeconds(h, level, trackedFood, 0L);
                h.assertTrue(rotAfterDayTime == rotBefore,
                        "setDayTimeのみでFoodStorageData.queryの食品腐敗が進んだ: " + rotBefore + " -> " + rotAfterDayTime);

                // 2) 単調 gameTime を 0 -> 6,000 (dayLength=24000) -> 12,000 (dayLength=12000) へ進める
                advanceAllClocks(h, fixture.inner, List.of(person), cropPos, 6_000L);
                double rotAt6000 = queryFoodRotSeconds(h, level, trackedFood, 6_000L);
                h.assertTrue(rotAt6000 > rotBefore,
                        "gameTime=6000でFoodStorageData.queryの食品腐敗が進行する: " + rotBefore + " -> " + rotAt6000);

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
                double rotAt12000 = queryFoodRotSeconds(h, level, trackedFood, 12_000L);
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
                h.assertTrue((rotAt12000 - rotAt6000) > (rotAt6000 - rotBefore) * 1.4,
                        "食品腐敗(FoodStorageData.query)も日長半減(24000->12000)で2倍側へ整合進行した: d1="
                                + (rotAt6000 - rotBefore) + " d2=" + (rotAt12000 - rotAt6000));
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
        var drained = new AtomicBoolean();
        var server = level.getServer();
        server.tell(new TickTask(server.getTickCount(), () -> drained.set(true)));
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

    private static BlockPos findShelterHearthPos(ServerLevel level, BlockPos spawn) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (dx == 0 && dz == 0) continue;
                var p = spawn.offset(dx, 0, dz);
                if (level.getBlockState(p).isAir() && level.getBlockState(p.above()).isAir()
                        && !level.getBlockState(p.below()).isAir()) {
                    return p;
                }
            }
        }
        return spawn.east();
    }

    private static void placeHearthNormally(ServerLevel level, RoomAir rooms, BlockPos pos, ServerPlayer placer) {
        var hearthBlock = BuiltInRegistries.BLOCK.get(AshenFrontierCore.id("hearth"));
        var state = hearthBlock.defaultBlockState();
        level.setBlock(pos, state, 3);
        hearthBlock.setPlacedBy(level, pos, state, placer, new ItemStack(hearthBlock));
        rooms.changed(pos);
    }

    private static long igniteHearthNormally(GameTestHelper h, EnvironmentConnectionGameTests.Fixture fixture,
            List<SurvivalGameTests.Person> people, BlockPos hearthPos, long cursor, int branchCount) {
        var level = fixture.level;
        var player = people.getFirst().player;
        var prev = player.getMainHandItem();
        var hit = new BlockHitResult(Vec3.atCenterOf(hearthPos), Direction.UP, hearthPos, false);
        try {
            var tinder = new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("tinder")), 1);
            player.setItemInHand(InteractionHand.MAIN_HAND, tinder);
            level.getBlockState(hearthPos).useItemOn(tinder, level, player, InteractionHand.MAIN_HAND, hit);

            for (int i = 0; i < branchCount; i++) {
                var branch = new ItemStack(NatureContent.item("dry_branch"), 1);
                player.setItemInHand(InteractionHand.MAIN_HAND, branch);
                level.getBlockState(hearthPos).useItemOn(branch, level, player, InteractionHand.MAIN_HAND, hit);
            }

            // 石囲い炉設置に伴うRoomAir再確定を完了させてから摩擦着火を開始する
            var rooms = RoomAir.get(level);
            var provider = EnvironmentProvider.get(level);
            for (int n = 0; n < 200 && EnvironmentQuery.sample(level, hearthPos, cursor, cursor).isEmpty(); n++) {
                rooms.work();
                provider.work(Long.MAX_VALUE, 8192);
            }
            var envCheck = EnvironmentQuery.sample(level, hearthPos, cursor, cursor);
            h.assertTrue(envCheck.filter(e -> e.covered() && e.ventilated()).isPresent(),
                    "着火前の炉環境が屋根下・換気ありで確定する: env=" + envCheck);
            var drill = new ItemStack(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("fire_drill")), 1);
            player.setItemInHand(InteractionHand.MAIN_HAND, drill);
            level.getBlockState(hearthPos).useItemOn(drill, level, player, InteractionHand.MAIN_HAND, hit);

            // 摩擦着火の必要作業時間（30実秒 = 600 tick）を実tick進行で完了させる
            for (int step = 0; step < 35 && !level.getBlockState(hearthPos).getValue(BlockStateProperties.LIT); step++) {
                cursor += 20L;
                SurvivalGameTests.time(level, cursor);
                for (int attempt = 0; attempt < 4; attempt++) {
                    EnvironmentBudget.beginTick(level.getServer());
                    provider.work(Long.MAX_VALUE, 8192);
                    rooms.work();
                    level.getBlockState(hearthPos).tick(level, hearthPos, level.random);
                }
                ExposureGameTests.settle(h, fixture, people, cursor);
            }
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, prev);
        }
        return cursor;
    }

    private static void drainHearth(ServerLevel level, RoomAir rooms, BlockPos hearthPos, long targetTick) {
        var provider = EnvironmentProvider.get(level);
        var be = level.getBlockEntity(hearthPos);
        for (int attempt = 0; attempt < 64; attempt++) {
            EnvironmentBudget.beginTick(level.getServer());
            provider.work(Long.MAX_VALUE, 8192);
            rooms.work();
            level.getBlockState(hearthPos).tick(level, hearthPos, level.random);
            if (be != null && be.saveWithoutMetadata(level.registryAccess()).getLong("last_tick") >= targetTick) {
                break;
            }
        }
    }

    private static void addFuelBranches(ServerLevel level, ServerPlayer player, BlockPos hearthPos, int count) {
        var prev = player.getMainHandItem();
        var hit = new BlockHitResult(Vec3.atCenterOf(hearthPos), Direction.UP, hearthPos, false);
        try {
            for (int i = 0; i < count; i++) {
                var branch = new ItemStack(NatureContent.item("dry_branch"), 1);
                player.setItemInHand(InteractionHand.MAIN_HAND, branch);
                level.getBlockState(hearthPos).useItemOn(branch, level, player, InteractionHand.MAIN_HAND, hit);
            }
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, prev);
        }
    }

    private static void extinguishHearthNormally(ServerLevel level, ServerPlayer player, BlockPos hearthPos) {
        var prev = player.getMainHandItem();
        try {
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            var hit = new BlockHitResult(Vec3.atCenterOf(hearthPos), Direction.DOWN, hearthPos, false);
            level.getBlockState(hearthPos).useWithoutItem(level, player, hit);
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, prev);
        }
    }

    private static void sowAndWaterCrop(GameTestHelper h, ServerLevel level, ServerPlayer player,
            BlockPos soilPos, Container sharedChest, int waterClicks) {
        var prev = player.getMainHandItem();
        try {
            var seed = new ItemStack(NatureContent.item("preserved_seed"), 1);
            seed.set(FoodProperties.CROP_SPECIES.get(), AshenFrontierCore.id("barley"));
            player.setItemInHand(InteractionHand.MAIN_HAND, seed);
            var soilHit = new BlockHitResult(Vec3.atCenterOf(soilPos), Direction.UP, soilPos, false);
            NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, soilPos, soilHit));
            h.assertTrue(level.getBlockEntity(soilPos.above()) instanceof CultivatedCropEntity,
                    "通常播種操作(RightClickBlock)で大麦が播種される");
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, prev);
        }
        if (sharedChest != null) {
            waterCropFromContainer(h, level, player, soilPos.above(), sharedChest, waterClicks);
        } else {
            waterCropFromInventory(h, level, player, soilPos.above(), waterClicks);
        }
    }

    private static void waterCropFromContainer(GameTestHelper h, ServerLevel level, ServerPlayer player,
            BlockPos cropPos, Container chest, int clicks) {
        var waterItem = RelicContent.item("sealed_water_container");
        var hit = new BlockHitResult(Vec3.atCenterOf(cropPos), Direction.UP, cropPos, false);
        var prev = player.getMainHandItem();
        int done = 0;
        try {
            for (int slot = 0; slot < chest.getContainerSize() && done < clicks; slot++) {
                var stack = chest.getItem(slot);
                if (stack.isEmpty() || !stack.is(waterItem)) continue;
                while (done < clicks && !stack.isEmpty()) {
                    var bottle = stack.split(1);
                    chest.setChanged();
                    player.setItemInHand(InteractionHand.MAIN_HAND, bottle);
                    while (done < clicks && player.getMainHandItem().getOrDefault(RelicProperties.CONTENT_MASS, 0.0) > 0.0) {
                        NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, cropPos, hit));
                        done++;
                    }
                }
            }
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, prev);
        }
        var entity = (CultivatedCropEntity) level.getBlockEntity(cropPos);
        h.assertTrue(entity != null && entity.domainData().getDouble("water_kg") > 0.0,
                "共有水からの通常灌水操作(RightClickBlock)で栽培床に給水される");
    }

    private static void waterCropFromInventory(GameTestHelper h, ServerLevel level, ServerPlayer player, BlockPos cropPos, int clicks) {
        var waterItem = RelicContent.item("sealed_water_container");
        var hit = new BlockHitResult(Vec3.atCenterOf(cropPos), Direction.UP, cropPos, false);
        int done = 0;
        for (int i = 0; i < player.getInventory().items.size() && done < clicks; i++) {
            var stack = player.getInventory().items.get(i);
            if (stack.isEmpty() || !stack.is(waterItem)) continue;
            var prev = player.getMainHandItem();
            if (i != player.getInventory().selected) {
                player.getInventory().items.set(i, ItemStack.EMPTY);
                player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            }
            while (done < clicks && player.getMainHandItem().getOrDefault(RelicProperties.CONTENT_MASS, 0.0) > 0.0) {
                NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(player, InteractionHand.MAIN_HAND, cropPos, hit));
                done++;
            }
            if (i != player.getInventory().selected) {
                var rem = player.getMainHandItem();
                player.setItemInHand(InteractionHand.MAIN_HAND, prev);
                if (!rem.isEmpty()) player.getInventory().items.set(i, rem);
            }
        }
        var entity = (CultivatedCropEntity) level.getBlockEntity(cropPos);
        h.assertTrue(entity != null && entity.domainData().getDouble("water_kg") > 0.0,
                "通常灌水操作(RightClickBlock)で栽培床に給水される");
    }

    private static EnvironmentSample requireWeatherSample(
            GameTestHelper h, ServerLevel level, BlockPos pos, long tick) {
        var provider = EnvironmentProvider.get(level);
        var rooms = RoomAir.get(level);
        for (int n = 0; n < 200; n++) {
            var res = EnvironmentQuery.samples(level, pos, tick, tick);
            if (res.isPresent() && !res.get().isEmpty()) return res.get().getFirst();
            rooms.work();
            provider.work(Long.MAX_VALUE, 8192);
        }
        h.fail("気象サンプルが有限ステップで確定しない tick=" + tick);
        throw new AssertionError();
    }

    private static double queryFoodRotSeconds(GameTestHelper h, ServerLevel level, ItemStack stack, long targetTick) {
        var storage = FoodStorageData.get(level);
        var provider = EnvironmentProvider.get(level);
        var rooms = RoomAir.get(level);
        for (int n = 0; n < 256; n++) {
            EnvironmentBudget.beginTick(level.getServer());
            provider.work(Long.MAX_VALUE, 8192);
            rooms.work();
            var res = storage.query(stack, targetTick);
            if (res.isPresent()) {
                return res.get().get(ItemProperties.ROT).referenceSeconds();
            }
        }
        h.fail("FoodStorageData.queryが有限ステップで確定しない tick=" + targetTick);
        return -1.0;
    }

    private static long findSeedForBiteAndProphylaxis() {
        for (long seed = 1; seed < 100_000; seed++) {
            var s = new Infection.State(seed);
            double first = Infection.nextRoll(s);
            double second = Infection.nextRoll(s);
            if (first < 0.05 && second < 0.5) return seed;
        }
        throw new AssertionError("感染成立かつ予防成立となるテストシードが見つかりません");
    }

    private static void feedAndHydrate(GameTestHelper h, EnvironmentConnectionGameTests.Fixture fixture,
            SurvivalGameTests.Person person, long tick, int waterSips, int meals) {
        var cleanWater = IntakeGameTests.water(Math.max(1, (waterSips + 3) / 4));
        person.player.setItemInHand(InteractionHand.MAIN_HAND, cleanWater);
        for (int i = 0; i < waterSips; i++) {
            if (!FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.START)) break;
            h.assertTrue(FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.FINISH), "清浄水補水");
        }
        for (int i = 0; i < meals; i++) {
            var meal = Tier0IntegrationGameTests.confirmedCookedFood(i % 2 == 0 ? "cooked_staple" : "cooked_soy", tick);
            person.player.setItemInHand(InteractionHand.MAIN_HAND, meal);
            if (FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.START)) {
                h.assertTrue(FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.FINISH), "食事回復");
            }
        }
        ExposureGameTests.settle(h, fixture, List.of(person), tick);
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

    private static void movePlayer(SurvivalGameTests.Person person, BlockPos pos) {
        person.player.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        person.runtime.capture();
        FoodStorageService.player(new PlayerTickEvent.Post(person.player));
    }

    private static void advanceAllClocks(GameTestHelper h, EnvironmentConnectionGameTests.Fixture fixture,
            List<SurvivalGameTests.Person> people, BlockPos cropPos, long tick) {
        var level = fixture.level;
        var storage = FoodStorageData.get(level);
        var provider = EnvironmentProvider.get(level);
        var rooms = RoomAir.get(level);
        EnvironmentBudget.beginTick(level.getServer());
        ExposureGameTests.settle(h, fixture, people, tick);
        for (var person : people) {
            FoodStorageService.player(new PlayerTickEvent.Post(person.player));
        }
        for (int n = 0; n < 64; n++) {
            EnvironmentBudget.beginTick(level.getServer());
            provider.work(Long.MAX_VALUE, 8192);
            rooms.work();
            storage.work();
        }
        var cropState = level.getBlockState(cropPos);
        cropState.tick(level, cropPos, level.random);
        for (int n = 0; n < 8; n++) {
            rooms.work();
            provider.work(Long.MAX_VALUE, 8192);
        }
        cropState.tick(level, cropPos, level.random);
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
                        var probe = FoodHistoryQuery.request(
                                person.player, person.player.getMainHandItem(), level.getGameTime());
                        if (probe.reason().isPresent()) {
                            h.fail("M2初期食品の保管履歴エラー: player=" + person.player.getGameProfile().getName()
                                    + " tick=" + level.getGameTime() + " item=" + person.player.getMainHandItem().getItem()
                                    + " reason=" + probe.reason().get());
                        }
                    }
                    h.assertTrue(finished || person.player.getMainHandItem().getCount() < countBefore,
                            "M2初期食品の実摂取確定: player=" + person.player.getGameProfile().getName()
                                    + " tick=" + level.getGameTime() + " item=" + person.player.getMainHandItem().getItem());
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

    private static void drinkShelterWater(GameTestHelper h, SurvivalGameTests.Person person, Container sharedChest, double targetKg) {
        var waterItem = RelicContent.item("sealed_water_container");
        int sips = (int) Math.ceil(targetKg / 0.25);
        int taken = 0;
        for (int i = 0; i < person.player.getInventory().items.size() && taken < sips; i++) {
            var stack = person.player.getInventory().items.get(i);
            if (stack.isEmpty() || !stack.is(waterItem)) continue;
            if (stack.getOrDefault(RelicProperties.CONTENT_MASS, 0.0) <= 0.0) continue;
            var prev = person.player.getMainHandItem();
            if (i != person.player.getInventory().selected) {
                person.player.getInventory().items.set(i, ItemStack.EMPTY);
                person.player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            }
            while (taken < sips && person.player.getMainHandItem().getOrDefault(RelicProperties.CONTENT_MASS, 0.0) > 0.0) {
                if (!FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.START)) break;
                h.assertTrue(FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.FINISH), "M2初期水の飲水確定");
                taken++;
            }
            if (i != person.player.getInventory().selected) {
                var remaining = person.player.getMainHandItem();
                person.player.setItemInHand(InteractionHand.MAIN_HAND, prev);
                if (!remaining.isEmpty()) person.player.getInventory().items.set(i, remaining);
            }
        }
        // 個人配布水が尽きた分はFixedShelterの共有水チェスト(336kg)から補給して飲水する
        if (taken < sips && sharedChest != null) {
            var prev = person.player.getMainHandItem();
            try {
                for (int slot = 0; slot < sharedChest.getContainerSize() && taken < sips; slot++) {
                    var stack = sharedChest.getItem(slot);
                    if (stack.isEmpty() || !stack.is(waterItem)) continue;
                    while (taken < sips && !stack.isEmpty()) {
                        var bottle = stack.split(1);
                        sharedChest.setChanged();
                        person.player.setItemInHand(InteractionHand.MAIN_HAND, bottle);
                        while (taken < sips && person.player.getMainHandItem().getOrDefault(RelicProperties.CONTENT_MASS, 0.0) > 0.0) {
                            if (!FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.START)) break;
                            h.assertTrue(FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.FINISH), "M2共有水の飲水確定");
                            taken++;
                        }
                    }
                }
            } finally {
                person.player.setItemInHand(InteractionHand.MAIN_HAND, prev);
            }
        }
        SurvivalGameTests.drain(h, person.runtime);
    }

    private static double countWaterKg(Container chest) {
        double sum = 0.0;
        for (int i = 0; i < chest.getContainerSize(); i++) {
            var s = chest.getItem(i);
            if (!s.isEmpty()) sum += s.getCount() * s.getOrDefault(RelicProperties.CONTENT_MASS, 0.0);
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
        h.assertTrue(res.getResult() == InteractionResult.CONSUME, "医療アイテム使用開始: " + stack.getItem());
        for (int t = 0; t < 32; t++) {
            player.doTick();
        }
        h.assertFalse(player.isUsingItem(), "32 tick後に医療アイテム使用完了");
    }

    @SuppressWarnings("unchecked")
    private static void attachPlayer(ServerLevel level, ServerPlayer player) throws Exception {
        var list = level.getServer().getPlayerList();
        level.addNewPlayer(player);
        var playersField = PlayerList.class.getDeclaredField("players");
        playersField.setAccessible(true);
        var listPlayers = (List<ServerPlayer>) playersField.get(list);
        if (!listPlayers.contains(player)) listPlayers.add(player);
        var byIdField = PlayerList.class.getDeclaredField("playersByUUID");
        byIdField.setAccessible(true);
        ((Map<UUID, ServerPlayer>) byIdField.get(list)).put(player.getUUID(), player);
    }
}
