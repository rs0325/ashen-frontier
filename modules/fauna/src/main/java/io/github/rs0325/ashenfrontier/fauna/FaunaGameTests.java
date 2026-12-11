package io.github.rs0325.ashenfrontier.fauna;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.MaterialData;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.equipment.HandEquipment;
import io.github.rs0325.ashenfrontier.core.food.FoodUse;
import io.github.rs0325.ashenfrontier.core.food.FoodUseCancel;
import io.github.rs0325.ashenfrontier.core.medical.InfectionContactEvent;
import io.github.rs0325.ashenfrontier.core.world.WorldRegionQuery;
import io.github.rs0325.ashenfrontier.fauna.FaunaSpawnRules.Species;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

@GameTestHolder(AshenFrontierFauna.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FaunaGameTests {
    private FaunaGameTests() {}

    private static ServerPlayer createTestPlayer(ServerLevel level, BlockPos pos, String name) {
        ServerPlayer player = new ServerPlayer(level.getServer(), level,
                new GameProfile(UUID.randomUUID(), name), ClientInformation.createDefault());
        new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
            @Override public void send(Packet<?> packet) {}
            @Override public void send(Packet<?> packet, PacketSendListener listener) {}
            @Override public boolean hasChannel(ResourceLocation id) {
                return id.equals(FoodUseCancel.TYPE.id());
            }
        };
        player.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        for (int i = 0; i < 65; i++) {
            player.tick();
        }
        NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(player));
        return player;
    }

    private static void discardTestPlayer(ServerPlayer player) {
        NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedOutEvent(player));
        player.discard();
    }

    private static void setGameTime(ServerLevel level, long tick) {
        ((PrimaryLevelData) level.getLevelData()).setGameTime(tick);
    }

    private static void clearFauna(ServerLevel level) {
        for (var e : List.copyOf(level.getEntities(FaunaContent.INFECTED_STRAY_DOG.get(), x -> true))) e.discard();
        for (var e : List.copyOf(level.getEntities(FaunaContent.FERAL_BOAR.get(), x -> true))) e.discard();
        FaunaPopulationData.get(level).clear();
    }

    private static void prepareOutdoorPad(ServerLevel level, BlockPos surfacePos) {
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                BlockPos floor = surfacePos.offset(dx, -1, dz);
                level.getChunkAt(floor);
                level.setBlockAndUpdate(floor, Blocks.GRASS_BLOCK.defaultBlockState());
                level.setBlockAndUpdate(floor.above(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(floor.above(2), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(floor.above(3), Blocks.AIR.defaultBlockState());
            }
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierFauna.MOD_ID, batch = "fauna130", timeoutTicks = 200)
    public static void regionSpawnAndSafetyZones(GameTestHelper h) throws Exception {
        ServerLevel level = h.getLevel();
        long originalTime = level.getGameTime();
        clearFauna(level);
        BlockPos origin = h.absolutePos(new BlockPos(2, 2, 2));
        BlockPos spawnPos = origin.offset(40, 0, 0);
        prepareOutdoorPad(level, origin);
        prepareOutdoorPad(level, spawnPos);
        ServerPlayer player = createTestPlayer(level, origin, "fauna_safety");
        List<ServerPlayer> players = List.of(player);

        try {
            // 1. WorldRegionQuery未接続ではスポーンしない
            setGameTime(level, 30_000L);
            try (var ignored = WorldRegionQuery.overrideForTest(null)) {
                h.assertTrue(FaunaSpawner.trySpawnAt(level, spawnPos, Species.INFECTED_STRAY_DOG, players) == 0,
                        "WorldRegionQuery未接続ではスポーンしない");
            }

            // 2. 初日猶予（1 GAME日未満）ではスポーンしない
            setGameTime(level, 10_000L);
            try (var ignored = WorldRegionQuery.overrideForTest(fixedRegion(1, false, 20.0))) {
                h.assertTrue(FaunaSpawner.trySpawnAt(level, spawnPos, Species.INFECTED_STRAY_DOG, players) == 0,
                        "最初の1 GAME日未満はスポーンしない");
            }

            // 3. 1 GAME日経過後: 初期シェルター保護域・歩道4m・屋内・有効寝床24m・対象外地域で禁止
            setGameTime(level, 25_000L);
            try (var ignored = WorldRegionQuery.overrideForTest(fixedRegion(1, true, 20.0))) {
                h.assertTrue(FaunaSpawner.trySpawnAt(level, spawnPos, Species.INFECTED_STRAY_DOG, players) == 0,
                        "初期シェルター保護域ではスポーンしない");
            }
            try (var ignored = WorldRegionQuery.overrideForTest(fixedRegion(1, false, 3.5))) {
                h.assertTrue(FaunaSpawner.trySpawnAt(level, spawnPos, Species.INFECTED_STRAY_DOG, players) == 0,
                        "主要歩道4m以内ではスポーンしない");
            }
            try (var ignored = WorldRegionQuery.overrideForTest(fixedRegion(4, false, 20.0))) {
                h.assertTrue(FaunaSpawner.trySpawnAt(level, spawnPos, Species.INFECTED_STRAY_DOG, players) == 0,
                        "対象外地域4には野犬が湧かない");
                h.assertTrue(FaunaSpawner.trySpawnAt(level, spawnPos, Species.FERAL_BOAR, players) == 0,
                        "対象外地域4にはブタが湧かない");
            }

            // 屋根下（屋内）で禁止
            BlockPos roofPos = spawnPos.above(3);
            level.setBlockAndUpdate(roofPos, Blocks.STONE.defaultBlockState());
            try (var ignored = WorldRegionQuery.overrideForTest(fixedRegion(1, false, 20.0))) {
                h.assertTrue(FaunaSpawner.trySpawnAt(level, spawnPos, Species.INFECTED_STRAY_DOG, players) == 0,
                        "屋根下ではスポーンしない");
            }
            level.setBlockAndUpdate(roofPos, Blocks.AIR.defaultBlockState());

            // 有効寝床24m以内で禁止（リスポーン設定済み経路）
            BlockPos bedPos = spawnPos.offset(10, 0, 0);
            level.setBlockAndUpdate(bedPos.below(), Blocks.GRASS_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(bedPos, Blocks.RED_BED.defaultBlockState());
            player.setRespawnPosition(level.dimension(), bedPos, 0.0F, true, false);
            try (var ignored = WorldRegionQuery.overrideForTest(fixedRegion(1, false, 20.0))) {
                h.assertTrue(FaunaSpawner.trySpawnAt(level, spawnPos, Species.INFECTED_STRAY_DOG, players) == 0,
                        "有効寝床から24m以内ではスポーンしない");
            }
            level.setBlockAndUpdate(bedPos, Blocks.AIR.defaultBlockState());
            player.setRespawnPosition(level.dimension(), null, 0.0F, false, false);

            // 有効寝床24m以内で禁止（リスポーン未設定・BedPart.HEAD の PoiTypes.HOME 経路）
            level.setBlockAndUpdate(bedPos, Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.HEAD));
            try (var ignored = WorldRegionQuery.overrideForTest(fixedRegion(1, false, 20.0))) {
                h.assertTrue(FaunaSpawner.trySpawnAt(level, spawnPos, Species.INFECTED_STRAY_DOG, players) == 0,
                        "未設定でもBedPart.HEADの寝床POIから24m以内はスポーンしない");
            }
            level.setBlockAndUpdate(bedPos, Blocks.AIR.defaultBlockState());

            // 地域境界での2頭目スポーンが対象外地域4へはみ出さない
            var boundaryRegion = new WorldRegionQuery.Provider() {
                @Override public int regionId(ServerLevel lvl, BlockPos p) {
                    return p.getX() == spawnPos.getX() && p.getZ() == spawnPos.getZ() ? 1 : 4;
                }
                @Override public boolean isProtectedSafeZone(ServerLevel lvl, BlockPos p) { return false; }
                @Override public double walkwayDistance(ServerLevel lvl, BlockPos p) { return Double.POSITIVE_INFINITY; }
            };
            try (var ignored = WorldRegionQuery.overrideForTest(boundaryRegion)) {
                int spawned = FaunaSpawner.trySpawnAt(level, spawnPos, Species.INFECTED_STRAY_DOG, players);
                h.assertTrue(spawned == 1, "周囲が対象外地域のときは2頭目がはみ出さず1頭のみ出現: actual=" + spawned);
            }
            clearFauna(level);

            // 4. 条件を満たせば地域1で野犬、地域3でブタが出現する
            try (var ignored = WorldRegionQuery.overrideForTest(fixedRegion(1, false, Double.POSITIVE_INFINITY))) {
                h.assertTrue(FaunaSpawner.trySpawnAt(level, spawnPos, Species.INFECTED_STRAY_DOG, players) >= 1,
                        "条件を満たせば地域1に感染野犬が出現する");
            }
            try (var ignored = WorldRegionQuery.overrideForTest(fixedRegion(3, false, Double.POSITIVE_INFINITY))) {
                h.assertTrue(FaunaSpawner.trySpawnAt(level, spawnPos, Species.FERAL_BOAR, players) == 1,
                        "条件を満たせば地域3に野生化ブタが出現する");
            }

            h.succeed();
        } finally {
            clearFauna(level);
            discardTestPlayer(player);
            setGameTime(level, originalTime);
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierFauna.MOD_ID, batch = "fauna130", timeoutTicks = 200)
    public static void fourPlayersRespectRegionCap(GameTestHelper h) throws Exception {
        ServerLevel level = h.getLevel();
        long originalTime = level.getGameTime();
        clearFauna(level);
        BlockPos origin = h.absolutePos(new BlockPos(2, 2, 2));
        BlockPos spawnPos = origin.offset(45, 0, 0);
        prepareOutdoorPad(level, origin);
        prepareOutdoorPad(level, spawnPos);
        List<ServerPlayer> players = List.of(
                createTestPlayer(level, origin, "mp1"),
                createTestPlayer(level, origin.offset(1, 0, 0), "mp2"),
                createTestPlayer(level, origin.offset(0, 0, 1), "mp3"),
                createTestPlayer(level, origin.offset(1, 0, 1), "mp4")
        );

        try {
            setGameTime(level, 30_000L);
            try (var ignored = WorldRegionQuery.overrideForTest(fixedRegion(2, false, 20.0))) {
                for (int i = 0; i < 12; i++) {
                    FaunaSpawner.trySpawnAt(level, spawnPos, Species.INFECTED_STRAY_DOG, players);
                    FaunaSpawner.trySpawnAt(level, spawnPos, Species.FERAL_BOAR, players);
                }
                int dogs = FaunaSpawner.countInRegion(level, Species.INFECTED_STRAY_DOG, 2);
                int boars = FaunaSpawner.countInRegion(level, Species.FERAL_BOAR, 2);
                h.assertTrue(dogs == FaunaSpawnRules.DOG_REGION_CAP,
                        "4人時でも感染野犬の地域上限は4頭固定: actual=" + dogs);
                h.assertTrue(boars == FaunaSpawnRules.BOAR_REGION_CAP,
                        "4人時でも野生化ブタの地域上限は3頭固定: actual=" + boars);

                // アンロード済み個体が台帳に残っている場合も地域上限に計上され超過しない
                clearFauna(level);
                UUID unloaded1 = UUID.randomUUID();
                UUID unloaded2 = UUID.randomUUID();
                UUID unloaded3 = UUID.randomUUID();
                FaunaPopulationData.get(level).register(unloaded1, Species.FERAL_BOAR, 2);
                FaunaPopulationData.get(level).register(unloaded2, Species.FERAL_BOAR, 2);
                FaunaPopulationData.get(level).register(unloaded3, Species.FERAL_BOAR, 2);
                h.assertTrue(FaunaSpawner.trySpawnAt(level, spawnPos, Species.FERAL_BOAR, players) == 0,
                        "アンロード個体3頭が台帳にある地域2ではブタが追加スポーンしない");
                FaunaPopulationData.get(level).unregister(unloaded3);
                h.assertTrue(FaunaSpawner.trySpawnAt(level, spawnPos, Species.FERAL_BOAR, players) == 1,
                        "台帳解除で1枠空けば1頭だけスポーンする");
            }
            h.succeed();
        } finally {
            clearFauna(level);
            for (ServerPlayer p : players) discardTestPlayer(p);
            setGameTime(level, originalTime);
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierFauna.MOD_ID, batch = "fauna130", timeoutTicks = 200)
    public static void disengageByDistanceLeashAndLineOfSight(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        clearFauna(level);
        BlockPos origin = h.absolutePos(new BlockPos(4, 2, 4));
        prepareOutdoorPad(level, origin);
        ServerPlayer player = createTestPlayer(level, origin.offset(6, 0, 0), "fauna_chase");
        try {
            // 1. 野犬: 24m離脱で追跡終了・帰還
            InfectedStrayDogEntity dog = FaunaContent.INFECTED_STRAY_DOG.get().create(level);
            h.assertTrue(dog != null, "感染野犬を生成できる");
            dog.moveTo(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 0.0F);
            dog.setHomePos(origin);
            dog.setSpawnRegionId(1);
            level.addFreshEntity(dog);

            dog.setTarget(player);
            player.setPos(origin.getX() + 26.5, origin.getY(), origin.getZ() + 0.5);
            dog.customServerAiStep();
            h.assertTrue(dog.getTarget() == null && dog.isReturningHome(),
                    "野犬は24m以上離脱すると追跡を終了して帰還する");

            // 2. 野犬: 視線遮断10 REAL秒（200 tick）で追跡終了
            dog.moveTo(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 0.0F);
            dog.setHomePos(origin);
            dog.disengageAndReturnHome();
            dog.customServerAiStep(); // 発生点にいるので帰還完了
            h.assertTrue(!dog.isReturningHome(), "発生点到着で帰還完了");

            BlockPos wallBase = origin.offset(3, 0, 0);
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 0; dy <= 3; dy++) {
                    level.setBlockAndUpdate(wallBase.offset(0, dy, dz), Blocks.STONE.defaultBlockState());
                }
            }
            player.setPos(origin.getX() + 6.5, origin.getY(), origin.getZ() + 0.5);
            dog.setTarget(player);
            for (int tick = 0; tick < FaunaBehaviorRules.DOG_LOS_TIMEOUT_TICKS; tick++) {
                dog.getSensing().tick();
                dog.customServerAiStep();
            }
            h.assertTrue(dog.getTarget() == null && dog.isReturningHome(),
                    "野犬は視線遮断10REAL秒(200tick)で追跡を終了する");

            // 3. ブタ: 12m離隔は非敵対、発生点32m超で追跡終了
            FeralBoarEntity boar = FaunaContent.FERAL_BOAR.get().create(level);
            h.assertTrue(boar != null, "野生化ブタを生成できる");
            boar.moveTo(origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 0.0F);
            boar.setHomePos(origin);
            boar.setSpawnRegionId(2);
            level.addFreshEntity(boar);

            h.assertFalse(boar.canDetectPlayer(player, 12.0, true), "ブタは12m離隔歩行で敵対しない");
            h.assertTrue(boar.canDetectPlayer(player, 9.5, true), "ブタは10m以内で敵対する");

            boar.setTarget(player);
            boar.setPos(origin.getX() + 34.5, origin.getY(), origin.getZ() + 0.5);
            player.setPos(origin.getX() + 37.5, origin.getY(), origin.getZ() + 0.5);
            boar.customServerAiStep();
            h.assertTrue(boar.getTarget() == null && boar.isReturningHome(),
                    "ブタは発生点から32m超で追跡を終了して帰還する");

            h.succeed();
        } finally {
            clearFauna(level);
            discardTestPlayer(player);
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierFauna.MOD_ID, batch = "fauna130", timeoutTicks = 200)
    public static void biteAndContaminatedMeatContactAndIntakeRejection(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        clearFauna(level);
        BlockPos origin = h.absolutePos(new BlockPos(4, 2, 4));
        prepareOutdoorPad(level, origin);
        ServerPlayer player = createTestPlayer(level, origin, "fauna_contact");
        Difficulty originalDifficulty = level.getDifficulty();
        if (originalDifficulty == Difficulty.PEACEFUL) {
            level.getServer().setDifficulty(Difficulty.NORMAL, true);
        }

        List<InfectionContactEvent.Cause> observedCauses = new ArrayList<>();
        boolean[] lastHandled = {false};
        Consumer<InfectionContactEvent> listener = event -> {
            if (event.player() == player) {
                observedCauses.add(event.cause());
                if (event.handled()) {
                    lastHandled[0] = true;
                }
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, listener);

        try {
            // 1. 汚染肉の質量0.4kgと通常摂取拒否（右クリック実操作＋FoodUse経路）
            ItemStack meat = new ItemStack(FaunaContent.CONTAMINATED_MEAT.get(), 2);
            var mat = MaterialData.get(meat.getItem());
            h.assertTrue(mat.isPresent() && Math.abs(mat.get().massKg() - 0.4) < 1.0e-6,
                    "汚染肉の単位質量は0.4kg");

            player.setItemInHand(InteractionHand.MAIN_HAND, meat);
            // 空腹状態でも右クリック使用は拒否され消費されない
            player.getFoodData().setFoodLevel(6);
            var hungryUse = meat.use(level, player, InteractionHand.MAIN_HAND);
            h.assertTrue(hungryUse.getResult() == InteractionResult.FAIL, "空腹時の汚染肉右クリックはFAIL");
            h.assertTrue(player.getMainHandItem().getCount() == 2, "拒否時に汚染肉は消費されない");
            // 満腹状態でも同様に拒否
            player.getFoodData().setFoodLevel(20);
            var fullUse = meat.use(level, player, InteractionHand.MAIN_HAND);
            h.assertTrue(fullUse.getResult() == InteractionResult.FAIL, "満腹時の汚染肉右クリックもFAIL");
            h.assertFalse(FoodUse.request(player, InteractionHand.MAIN_HAND, FoodUse.Action.START),
                    "FoodUse.STARTでもFoodEvidence不在で確実に拒否される");

            // 2. 素手でのスタック拾得（実ItemEntity.playerTouch経路）は1イベント1回だけZOONOTIC_MEAT_BARE_HANDを通知し#127が受理
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            ItemStack droppedStack = new ItemStack(FaunaContent.CONTAMINATED_MEAT.get(), 3);
            ItemEntity realPickup = new ItemEntity(level, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, droppedStack.copy());
            realPickup.setNoPickUpDelay();
            lastHandled[0] = false;
            realPickup.playerTouch(player);
            h.assertTrue(observedCauses.equals(List.of(InfectionContactEvent.Cause.ZOONOTIC_MEAT_BARE_HAND)),
                    "3個スタック素手実拾得でも通知は1回のみ: " + observedCauses);
            h.assertTrue(lastHandled[0], "survival側がZOONOTIC_MEAT_BARE_HANDを受理している");

            // 3. WEAR付き非工具（革など）は素手扱い、実工具（stone_hammer）はZOONOTIC_MEAT_TOOL
            observedCauses.clear();
            ItemStack wearNonTool = new ItemStack(Items.LEATHER);
            wearNonTool.set(ItemProperties.WEAR.get(), ItemProperties.Wear.of(0, 16));
            player.setItemInHand(InteractionHand.MAIN_HAND, wearNonTool);
            ItemEntity itemEntity = new ItemEntity(level, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, droppedStack.copy());
            itemEntity.setItem(ItemStack.EMPTY);
            NeoForge.EVENT_BUS.post(new ItemEntityPickupEvent.Post(player, itemEntity, droppedStack.copy()));
            h.assertTrue(observedCauses.equals(List.of(InfectionContactEvent.Cause.ZOONOTIC_MEAT_BARE_HAND)),
                    "WEAR付き非工具は工具誤分類されずZOONOTIC_MEAT_BARE_HAND: " + observedCauses);

            observedCauses.clear();
            ItemStack tool = new ItemStack(RelicContent.item("stone_hammer"));
            player.setItemInHand(InteractionHand.MAIN_HAND, tool);
            NeoForge.EVENT_BUS.post(new ItemEntityPickupEvent.Post(player, itemEntity, droppedStack.copy()));
            h.assertTrue(observedCauses.equals(List.of(InfectionContactEvent.Cause.ZOONOTIC_MEAT_TOOL)),
                    "工具保持拾得はZOONOTIC_MEAT_TOOLが1回: " + observedCauses);

            // 4. 感染動物の近接攻撃命中（実ダメージ > 0）でZOONOTIC_BITEが1回発火し#127が受理
            observedCauses.clear();
            lastHandled[0] = false;
            InfectedStrayDogEntity dog = FaunaContent.INFECTED_STRAY_DOG.get().create(level);
            h.assertTrue(dog != null, "感染野犬を生成できる");
            dog.moveTo(origin.getX() + 1.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 0.0F);
            level.addFreshEntity(dog);
            player.invulnerableTime = 0;
            boolean hurt = player.hurt(level.damageSources().mobAttack(dog), (float) FaunaBehaviorRules.DOG_ATTACK_DAMAGE);
            h.assertTrue(hurt, "感染野犬の攻撃が命中する");
            h.assertTrue(observedCauses.equals(List.of(InfectionContactEvent.Cause.ZOONOTIC_BITE)),
                    "近接命中でZOONOTIC_BITEが1回だけ発火: " + observedCauses);
            h.assertTrue(lastHandled[0], "survival側がZOONOTIC_BITEを受理している");

            // 5. ダメージ0では追加発火しない
            observedCauses.clear();
            player.invulnerableTime = 0;
            player.hurt(level.damageSources().mobAttack(dog), 0.0F);
            h.assertTrue(observedCauses.isEmpty(), "ダメージ0では感染抽選しない: " + observedCauses);

            // 6. ルートテーブルで野犬は汚染肉1個、ブタは1〜2個ドロップする
            var dogLootTable = level.getServer().reloadableRegistries().getLootTable(dog.getLootTable());
            LootParams dogParams = new LootParams.Builder(level)
                    .withParameter(LootContextParams.THIS_ENTITY, dog)
                    .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(origin))
                    .withParameter(LootContextParams.DAMAGE_SOURCE, level.damageSources().generic())
                    .create(LootContextParamSets.ENTITY);
            List<ItemStack> dogDrops = dogLootTable.getRandomItems(dogParams);
            int dogMeatCount = dogDrops.stream().filter(s -> s.is(FaunaContent.CONTAMINATED_MEAT.get())).mapToInt(ItemStack::getCount).sum();
            h.assertTrue(dogMeatCount == 1, "感染野犬のloot tableドロップは汚染肉1個: actual=" + dogMeatCount);

            FeralBoarEntity boar = FaunaContent.FERAL_BOAR.get().create(level);
            h.assertTrue(boar != null, "野生化ブタを生成できる");
            boar.moveTo(origin.getX() + 2.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 0.0F);
            var boarLootTable = level.getServer().reloadableRegistries().getLootTable(boar.getLootTable());
            LootParams boarParams = new LootParams.Builder(level)
                    .withParameter(LootContextParams.THIS_ENTITY, boar)
                    .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(origin))
                    .withParameter(LootContextParams.DAMAGE_SOURCE, level.damageSources().generic())
                    .create(LootContextParamSets.ENTITY);
            List<ItemStack> boarDrops = boarLootTable.getRandomItems(boarParams);
            int boarMeatCount = boarDrops.stream().filter(s -> s.is(FaunaContent.CONTAMINATED_MEAT.get())).mapToInt(ItemStack::getCount).sum();
            h.assertTrue(boarMeatCount >= 1 && boarMeatCount <= 2, "野生化ブタのloot tableドロップは汚染肉1〜2個: actual=" + boarMeatCount);

            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
            if (level.getDifficulty() != originalDifficulty) {
                level.getServer().setDifficulty(originalDifficulty, true);
            }
            clearFauna(level);
            discardTestPlayer(player);
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierFauna.MOD_ID, batch = "fauna130", timeoutTicks = 200)
    public static void configDisableAndSaveReloadPersistence(GameTestHelper h) throws Exception {
        ServerLevel level = h.getLevel();
        long originalTime = level.getGameTime();
        clearFauna(level);
        BlockPos origin = h.absolutePos(new BlockPos(2, 2, 2));
        BlockPos spawnPos = origin.offset(40, 0, 0);
        prepareOutdoorPad(level, origin);
        prepareOutdoorPad(level, spawnPos);
        ServerPlayer player = createTestPlayer(level, origin, "fauna_cfg");

        try {
            // 1. spawnInfectedFauna=falseでスポーン完全停止
            setGameTime(level, 30_000L);
            try (var ignoredRegion = WorldRegionQuery.overrideForTest(fixedRegion(1, false, 20.0));
                 var ignoredCfg = AshenFrontierFauna.overrideSpawnEnabledForTest(false)) {
                h.assertTrue(FaunaSpawner.trySpawnAt(level, spawnPos, Species.INFECTED_STRAY_DOG, List.of(player)) == 0,
                        "spawnInfectedFauna=falseでは湧かない");
            }

            // 2. NBT保存・復元でhomePos/spawnRegionId/returningHomeが保持される
            InfectedStrayDogEntity dog = FaunaContent.INFECTED_STRAY_DOG.get().create(level);
            h.assertTrue(dog != null, "感染野犬を生成できる");
            BlockPos savedHome = new BlockPos(123, 70, -456);
            dog.setHomePos(savedHome);
            dog.setSpawnRegionId(5);
            dog.disengageAndReturnHome();
            CompoundTag nbt = dog.saveWithoutId(new CompoundTag());

            InfectedStrayDogEntity restored = FaunaContent.INFECTED_STRAY_DOG.get().create(level);
            h.assertTrue(restored != null, "復元先エンティティを生成できる");
            restored.load(nbt);
            h.assertTrue(restored.homePos().equals(savedHome), "発生点homePosが保存復元される");
            h.assertTrue(restored.spawnRegionId() == 5, "出現地域IDが保存復元される");
            h.assertTrue(restored.isReturningHome(), "帰還状態が保存復元される");

            h.succeed();
        } finally {
            clearFauna(level);
            discardTestPlayer(player);
            setGameTime(level, originalTime);
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierFauna.MOD_ID, batch = "fauna130", timeoutTicks = 200)
    public static void equipmentBarriersAndOrderingApplyToFaunaBiteAndMeatPickup(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        clearFauna(level);
        BlockPos origin = h.absolutePos(new BlockPos(2, 2, 2));
        prepareOutdoorPad(level, origin);
        Difficulty originalDifficulty = level.getDifficulty();
        if (originalDifficulty == Difficulty.PEACEFUL) {
            level.getServer().setDifficulty(Difficulty.NORMAL, true);
        }
        ServerPlayer player = createTestPlayer(level, origin, "fauna_equip250");
        try {
            // work_jacket(149/200=75%直前) + work_boots + protective_gloves を装着
            ItemStack jacket = new ItemStack(RelicContent.item("work_jacket"));
            jacket.set(ItemProperties.WEAR.get(), ItemProperties.Wear.of(149.0, 200.0));
            player.setItemSlot(EquipmentSlot.CHEST, jacket);
            NeoForge.EVENT_BUS.post(new LivingEquipmentChangeEvent(player, EquipmentSlot.CHEST, ItemStack.EMPTY, jacket));

            ItemStack boots = new ItemStack(RelicContent.item("work_boots"));
            player.setItemSlot(EquipmentSlot.FEET, boots);
            NeoForge.EVENT_BUS.post(new LivingEquipmentChangeEvent(player, EquipmentSlot.FEET, ItemStack.EMPTY, boots));

            ItemStack gloves = new ItemStack(RelicContent.item("protective_gloves"));
            HandEquipment.set(player, gloves);

            // 1. 感染野犬の実咬傷: η_cut=0.32で軽減され、Post(NORMAL)のanimalBiteがPost(LOW)の摩耗前に実行される
            InfectedStrayDogEntity dog = FaunaContent.INFECTED_STRAY_DOG.get().create(level);
            h.assertTrue(dog != null, "感染野犬を生成できる");
            dog.moveTo(origin.getX() + 1.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 0.0F);
            level.addFreshEntity(dog);
            player.setHealth(20.0F);
            player.invulnerableTime = 0;
            boolean hurt = player.hurt(level.damageSources().mobAttack(dog), (float) FaunaBehaviorRules.DOG_ATTACK_DAMAGE);
            h.assertTrue(hurt, "感染野犬の攻撃が命中する");
            float expectedAfterCut = (float) (FaunaBehaviorRules.DOG_ATTACK_DAMAGE * (1.0 - 0.32));
            float actualLost = 20.0F - player.getHealth();
            h.assertTrue(Math.abs(actualLost - expectedAfterCut) < 0.05F,
                    "感染野犬の咬傷ダメージがη_cutで軽減される expected=" + expectedAfterCut + " actual=" + actualLost);
            var wornJacket = player.getItemBySlot(EquipmentSlot.CHEST).get(ItemProperties.WEAR.get());
            h.assertTrue(wornJacket != null && wornJacket.value() == 150.0,
                    "咬傷被弾でwork_jacketが149->150(75%)へ摩耗");
            var wornGlovesAfterBite = HandEquipment.get(player).get(ItemProperties.WEAR.get());
            double gloveWearAfterBite = wornGlovesAfterBite == null ? 0.0 : wornGlovesAfterBite.value();
            h.assertTrue(gloveWearAfterBite == 1.0, "咬傷被弾でprotective_glovesが+1摩耗");

            // 2. 汚染肉の実拾得（素手・HANDSにprotective_gloves装着）で手袋がさらに+1摩耗
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            ItemStack droppedMeat = new ItemStack(FaunaContent.CONTAMINATED_MEAT.get(), 1);
            ItemEntity meatEntity = new ItemEntity(level, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, droppedMeat.copy());
            meatEntity.setNoPickUpDelay();
            meatEntity.playerTouch(player);
            var wornGlovesAfterMeat = HandEquipment.get(player).get(ItemProperties.WEAR.get());
            double gloveWearAfterMeat = wornGlovesAfterMeat == null ? 0.0 : wornGlovesAfterMeat.value();
            h.assertTrue(gloveWearAfterMeat == gloveWearAfterBite + 1.0,
                    "汚染肉実拾得でprotective_glovesが+1摩耗 before=" + gloveWearAfterBite + " after=" + gloveWearAfterMeat);

            h.succeed();
        } finally {
            if (level.getDifficulty() != originalDifficulty) {
                level.getServer().setDifficulty(originalDifficulty, true);
            }
            clearFauna(level);
            discardTestPlayer(player);
        }
    }

    private static WorldRegionQuery.Provider fixedRegion(int regionId, boolean safeZone, double walkwayDistance) {
        return new WorldRegionQuery.Provider() {
            @Override public int regionId(ServerLevel level, BlockPos pos) { return regionId; }
            @Override public boolean isProtectedSafeZone(ServerLevel level, BlockPos pos) { return safeZone; }
            @Override public double walkwayDistance(ServerLevel level, BlockPos pos) { return walkwayDistance; }
        };
    }
}
