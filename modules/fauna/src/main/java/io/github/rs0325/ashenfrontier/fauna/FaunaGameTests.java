package io.github.rs0325.ashenfrontier.fauna;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.MaterialData;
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
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.PrimaryLevelData;
import net.neoforged.neoforge.common.NeoForge;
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

            // 有効寝床24m以内で禁止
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

            // 4. 条件を満たせば地域1で野犬、地域3でブタが出現する
            try (var ignored = WorldRegionQuery.overrideForTest(fixedRegion(1, false, 20.0))) {
                h.assertTrue(FaunaSpawner.trySpawnAt(level, spawnPos, Species.INFECTED_STRAY_DOG, players) >= 1,
                        "条件を満たせば地域1に感染野犬が出現する");
            }
            try (var ignored = WorldRegionQuery.overrideForTest(fixedRegion(3, false, 20.0))) {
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
        Consumer<InfectionContactEvent> listener = event -> {
            if (event.player() == player) {
                observedCauses.add(event.cause());
            }
        };
        NeoForge.EVENT_BUS.addListener(listener);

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

            // 2. 素手でのスタック拾得は1イベント1回だけZOONOTIC_MEAT_BARE_HANDを通知
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            ItemStack droppedStack = new ItemStack(FaunaContent.CONTAMINATED_MEAT.get(), 3);
            ItemEntity itemEntity = new ItemEntity(level, origin.getX() + 0.5, origin.getY(), origin.getZ() + 0.5, droppedStack.copy());
            itemEntity.setItem(ItemStack.EMPTY);
            NeoForge.EVENT_BUS.post(new ItemEntityPickupEvent.Post(player, itemEntity, droppedStack.copy()));
            h.assertTrue(observedCauses.equals(List.of(InfectionContactEvent.Cause.ZOONOTIC_MEAT_BARE_HAND)),
                    "3個スタック素手拾得でも通知は1回のみ: " + observedCauses);

            // 3. 工具保持での拾得はZOONOTIC_MEAT_TOOLを1回通知
            observedCauses.clear();
            ItemStack tool = new ItemStack(Items.STONE_AXE);
            tool.set(ItemProperties.WEAR.get(), ItemProperties.Wear.of(0, 64));
            player.setItemInHand(InteractionHand.MAIN_HAND, tool);
            NeoForge.EVENT_BUS.post(new ItemEntityPickupEvent.Post(player, itemEntity, droppedStack.copy()));
            h.assertTrue(observedCauses.equals(List.of(InfectionContactEvent.Cause.ZOONOTIC_MEAT_TOOL)),
                    "工具保持拾得はZOONOTIC_MEAT_TOOLが1回: " + observedCauses);

            // 4. 感染動物の近接攻撃命中（実ダメージ > 0）でZOONOTIC_BITEが1回発火
            observedCauses.clear();
            InfectedStrayDogEntity dog = FaunaContent.INFECTED_STRAY_DOG.get().create(level);
            h.assertTrue(dog != null, "感染野犬を生成できる");
            dog.moveTo(origin.getX() + 1.5, origin.getY(), origin.getZ() + 0.5, 0.0F, 0.0F);
            level.addFreshEntity(dog);
            player.invulnerableTime = 0;
            boolean hurt = player.hurt(level.damageSources().mobAttack(dog), (float) FaunaBehaviorRules.DOG_ATTACK_DAMAGE);
            h.assertTrue(hurt, "感染野犬の攻撃が命中する");
            h.assertTrue(observedCauses.equals(List.of(InfectionContactEvent.Cause.ZOONOTIC_BITE)),
                    "近接命中でZOONOTIC_BITEが1回だけ発火: " + observedCauses);

            // 5. ダメージ0では追加発火しない
            observedCauses.clear();
            player.invulnerableTime = 0;
            player.hurt(level.damageSources().mobAttack(dog), 0.0F);
            h.assertTrue(observedCauses.isEmpty(), "ダメージ0では感染抽選しない: " + observedCauses);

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

    private static WorldRegionQuery.Provider fixedRegion(int regionId, boolean safeZone, double walkwayDistance) {
        return new WorldRegionQuery.Provider() {
            @Override public int regionId(ServerLevel level, BlockPos pos) { return regionId; }
            @Override public boolean isProtectedSafeZone(ServerLevel level, BlockPos pos) { return safeZone; }
            @Override public double walkwayDistance(ServerLevel level, BlockPos pos) { return walkwayDistance; }
        };
    }
}
