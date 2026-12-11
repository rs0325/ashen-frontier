package io.github.rs0325.ashenfrontier.survival;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.MaterialData;
import io.github.rs0325.ashenfrontier.core.SoilContamination;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodUseCancel;
import io.github.rs0325.ashenfrontier.core.medical.InfectionContactEvent;
import io.github.rs0325.ashenfrontier.core.medical.MedicalItem;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import io.github.rs0325.ashenfrontier.world.BlockContamination;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder(AshenFrontierSurvival.MOD_ID)
@PrefixGameTestTemplate(false)
public final class InfectionGameTests {
    /** 実プレイと同じく ItemStack.use -> 32 tick の player.doTick() で使用完了まで進める。 */
    private static void useForFullDurationByTicks(GameTestHelper h, ServerPlayer player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        var result = stack.use(player.level(), player, hand);
        h.assertTrue(result.getResult() == InteractionResult.CONSUME, "アイテム使用開始に成功する: " + stack.getItem());
        h.assertTrue(player.isUsingItem(), "使用中状態に入る");
        h.assertTrue(stack.getUseDuration(player) == 32, "使用時間は32 tick");
        // 使用中の重複 use は PASS で弾かれる
        var dup = stack.use(player.level(), player, hand);
        h.assertTrue(dup.getResult() == InteractionResult.PASS, "使用中の重複useはPASS");
        for (int t = 0; t < 32; t++) {
            player.doTick();
        }
        h.assertFalse(player.isUsingItem(), "32 tick の doTick 後に使用完了する");
    }

    private static long findSeedForFirstRollBelow(double threshold) {
        for (long seed = 1; seed < 10_000; seed++) {
            var s = new Infection.State(seed);
            if (Infection.nextRoll(s) < threshold) return seed;
        }
        throw new AssertionError("適切なテストseedが見つかりません");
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

    private static final class CancelObserver implements AutoCloseable {
        final ServerPlayer player;
        final SurvivalRuntime runtime;
        int cancels;

        CancelObserver(ServerLevel level, BlockPos pos, String name) {
            player = new ServerPlayer(level.getServer(), level,
                    new com.mojang.authlib.GameProfile(UUID.randomUUID(), name), ClientInformation.createDefault());
            new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player,
                    CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
                @Override public void send(Packet<?> packet) { record(packet); }
                @Override public void send(Packet<?> packet, PacketSendListener listener) { record(packet); }
                @Override public boolean hasChannel(ResourceLocation id) {
                    return id.equals(PhysiologyUpdate.TYPE.id()) || id.equals(FoodUseCancel.TYPE.id());
                }
            };
            player.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(player));
            runtime = AshenFrontierSurvival.ACTIVE.get(player);
        }

        private void record(Packet<?> packet) {
            if (packet instanceof ClientboundCustomPayloadPacket p && p.payload() instanceof FoodUseCancel) {
                cancels++;
            }
        }

        @Override public void close() {
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedOutEvent(player));
            FoodStorageData.get(player.serverLevel()).reconcile(player.getUUID(), Map.of());
            player.discard();
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "infection127", timeoutTicks = 400)
    public static void realItemUseWashBandageAndMedicalSuppliesAtFullHunger(GameTestHelper h) {
        var level = h.getLevel();
        long original = level.getGameTime();
        SurvivalRuntime.INPUTS.put(level, new SurvivalGameTests.Inputs(original));
        try (var obs = new CancelObserver(level, h.absolutePos(new BlockPos(1, 2, 1)), "inf_use")) {
            var player = obs.player;
            var runtime = obs.runtime;

            var bandageItem = RelicContent.item("bandage");
            h.assertTrue(Math.abs(MaterialData.get(bandageItem).orElseThrow().massKg() - 0.1) < 1e-9, "bandage質量は0.1 kg");

            // 満腹・満水状態
            player.getFoodData().setFoodLevel(20);
            runtime.data.body.water = 42.0;
            runtime.data.body.energy = 20_000_000.0;

            // 傷なし状態で bandage を右クリックするとサーバー拒否＋FoodUseCancel送信
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(bandageItem, 1));
            var noWoundRes = player.getMainHandItem().use(level, player, InteractionHand.MAIN_HAND);
            h.assertTrue(noWoundRes.getResult() == InteractionResult.FAIL, "傷なしでは包帯使用拒否");
            h.assertTrue(obs.cancels == 1, "サーバー拒否時にFoodUseCancelが送信される");

            // 重傷 (I = 45) を付与
            runtime.hit(9.0, 0.0, 0.0);
            SurvivalGameTests.drain(h, runtime);
            h.assertTrue(runtime.data.body.injury >= 40.0, "重傷 I >= 40");

            // 濃縮残水フラグ付きの容器はクライアント事前判定・サーバー両方で拒否
            var potItem = BuiltInRegistries.ITEM.get(AshenFrontierCore.id("ceramic_pot"));
            var residuePot = new ItemStack(potItem);
            residuePot.set(RelicProperties.CONTENT_MASS, 1.0);
            residuePot.set(NatureProperties.QUALITY, AshenFrontierCore.id("clean_water"));
            residuePot.set(NatureProperties.CONCENTRATED_RESIDUE, true);
            h.assertFalse(MedicalItem.canClientStartWash(residuePot), "濃縮残水はクライアント事前判定で拒否");
            player.setItemInHand(InteractionHand.MAIN_HAND, residuePot);
            player.setShiftKeyDown(true);
            h.assertTrue(residuePot.use(level, player, InteractionHand.MAIN_HAND).getResult() == InteractionResult.FAIL,
                    "濃縮残水はサーバー洗浄も拒否");
            h.assertTrue(obs.cancels == 2, "洗浄拒否時もFoodUseCancel送信");

            // 1. sealed_water_container 通常右クリック(Shiftなし)は飲水経路で満水拒否され、洗浄されない
            var cleanBottle = RelicProperties.container("sealed_water_container", AshenFrontierCore.id("clean_water"), 1.0);
            player.setItemInHand(InteractionHand.MAIN_HAND, cleanBottle);
            player.setShiftKeyDown(false);
            var normalRes = cleanBottle.use(level, player, InteractionHand.MAIN_HAND);
            h.assertTrue(normalRes.getResult() == InteractionResult.FAIL, "Shiftなし満水時は飲水失敗し洗浄しない");
            h.assertFalse(runtime.data.infection.washed(), "Shiftなしでは洗浄されない");

            // 2. sealed_water_container Shift+右クリック 32 tick (doTick) で洗浄（0.25 kg消費、飲水量増加なし）
            h.assertTrue(MedicalItem.canClientStartWash(cleanBottle), "EVIDENCEなし清浄水でも洗浄のクライアント事前判定を通る");
            player.setShiftKeyDown(true);
            useForFullDurationByTicks(h, player, InteractionHand.MAIN_HAND);
            SurvivalGameTests.drain(h, runtime);
            h.assertTrue(runtime.data.infection.washed(), "sealed_water_containerで洗浄完了");
            double leftBottle = player.getMainHandItem().getOrDefault(RelicProperties.CONTENT_MASS, 0.0);
            h.assertTrue(Math.abs(leftBottle - 0.75) < 1e-6, "0.25 kg消費して0.75 kg残る: " + leftBottle);
            h.assertTrue(Math.abs(runtime.data.body.water - 42.0) < 1e-9, "洗浄で飲水量を増やさない");

            // 3. ceramic_pot でも Shift+右クリック 32 tick (doTick) で洗浄可能
            runtime.data.infection.washRemainingGameSeconds = 0;
            var cleanPot = new ItemStack(potItem);
            cleanPot.set(RelicProperties.CONTENT_MASS, 2.0);
            cleanPot.set(NatureProperties.QUALITY, AshenFrontierCore.id("clean_water"));
            player.setItemInHand(InteractionHand.MAIN_HAND, cleanPot);
            player.setShiftKeyDown(true);
            useForFullDurationByTicks(h, player, InteractionHand.MAIN_HAND);
            SurvivalGameTests.drain(h, runtime);
            h.assertTrue(runtime.data.infection.washed(), "ceramic_potでも洗浄完了");
            double leftPot = player.getMainHandItem().getOrDefault(RelicProperties.CONTENT_MASS, 0.0);
            h.assertTrue(Math.abs(leftPot - 1.75) < 1e-6, "土鍋も0.25 kg消費して1.75 kg残る: " + leftPot);
            player.setShiftKeyDown(false);

            // 4. bandage 右クリック 32 tick (doTick) で1個消費・包帯処置付与（満腹でも使用可能）
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(bandageItem, 2));
            useForFullDurationByTicks(h, player, InteractionHand.MAIN_HAND);
            SurvivalGameTests.drain(h, runtime);
            h.assertTrue(runtime.data.infection.bandaged(), "包帯処置が付与される");
            h.assertTrue(player.getMainHandItem().getCount() == 1, "包帯を1個消費");

            // 5. 洗浄＋包帯中の安静で重傷 I >= 40 が I < 40 まで回復する
            double beforeInjury = runtime.data.body.injury;
            long now = original;
            for (int i = 0; i < 6; i++) {
                now += 1000;
                SurvivalGameTests.time(level, now);
                runtime.capture();
                SurvivalGameTests.drain(h, runtime);
                runtime.data.body.water = 42.0;
                runtime.data.body.energy = 18_000_000.0;
            }
            h.assertTrue(runtime.data.body.injury < 40.0 && runtime.data.body.injury < beforeInjury - 5.0,
                    "洗浄＋包帯で重傷からI<40へ回復: " + runtime.data.body.injury);

            // 6. 発症中に medical_supplies 右クリック 32 tick (doTick) で残り発症75%短縮＋包帯処置付与
            runtime.data.infection.bandageRemainingGameSeconds = 0;
            var track = runtime.data.infection.track(Infection.Type.ENTERIC);
            track.phase = Infection.Phase.ACTIVE;
            track.remainingGameSeconds = 100_000.0;
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RelicContent.item("medical_supplies"), 1));
            useForFullDurationByTicks(h, player, InteractionHand.MAIN_HAND);
            SurvivalGameTests.drain(h, runtime);
            h.assertTrue(player.getMainHandItem().isEmpty(), "医薬品を1個消費");
            h.assertTrue(Math.abs(track.remainingGameSeconds - 25_000.0) < 1e-3, "残り発症期間が75%短縮: " + track.remainingGameSeconds);
            h.assertTrue(runtime.data.infection.bandaged(), "医薬品で包帯処置も付与");

            h.succeed();
        } finally {
            SurvivalRuntime.INPUTS.remove(level);
            SurvivalGameTests.time(level, original);
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "infection127", timeoutTicks = 400)
    public static void realWaterAndMudDamageTriggerContaminatedProbabilities(GameTestHelper h) {
        var level = h.getLevel();
        long original = level.getGameTime();
        SurvivalRuntime.INPUTS.put(level, new SurvivalGameTests.Inputs(original));
        var waterPos = h.absolutePos(new BlockPos(2, 3, 2));
        var mudPos = h.absolutePos(new BlockPos(6, 2, 2));
        var bioPos = h.absolutePos(new BlockPos(9, 2, 2));
        try (var person = new SurvivalGameTests.Person(level, waterPos, "inf_env")) {
            var player = person.player;
            var runtime = person.runtime;
            player.setGameMode(GameType.SURVIVAL);
            player.getAbilities().invulnerable = false;
            player.setInvulnerable(false);
            for (int t = 0; t < 65; t++) player.tick();

            // 1. 自Mod水流体 (ashen_frontier:raw_water) 内での実被弾 -> enteric 0.25 かつ wound 0.30
            level.setBlockAndUpdate(waterPos.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(waterPos, NatureContent.fluids().get("raw_water").block().get().defaultBlockState());
            player.setPos(waterPos.getX() + 0.5, waterPos.getY(), waterPos.getZ() + 0.5);
            player.invulnerableTime = 0;
            h.assertTrue(player.hurt(level.damageSources().generic(), 2.0f), "自Mod水域で実被弾");
            var hitWater = runtime.data.frames.stream().filter(f -> f.kind == PhysiologyData.Kind.HIT).reduce((a, b) -> b).orElseThrow();
            h.assertTrue(Math.abs(hitWater.b - Infection.P0_WOUND_CONTAMINATED) < 1e-9, "自Mod水域の創傷確率は0.30: " + hitWater.b);
            h.assertTrue(Math.abs(hitWater.c - Infection.P0_ENTERIC_DROWNING) < 1e-9, "自Mod汚染水域の誤飲確率は0.25: " + hitWater.c);
            SurvivalGameTests.drain(h, runtime);
            player.setHealth(player.getMaxHealth());

            // 2. 自Mod泥 (ashen_frontier:tidal_mud、高さ14/16) 上での屋外実被弾 -> wound 0.30
            level.setBlockAndUpdate(mudPos, NatureContent.block("tidal_mud").defaultBlockState());
            level.setBlockAndUpdate(mudPos.above(), Blocks.AIR.defaultBlockState());
            player.setPos(mudPos.getX() + 0.5, mudPos.getY() + 0.875, mudPos.getZ() + 0.5);
            player.invulnerableTime = 0;
            h.assertTrue(player.hurt(level.damageSources().generic(), 2.0f), "自Mod泥上で実被弾");
            var hitMud = runtime.data.frames.stream().filter(f -> f.kind == PhysiologyData.Kind.HIT).reduce((a, b) -> b).orElseThrow();
            h.assertTrue(Math.abs(hitMud.b - Infection.P0_WOUND_CONTAMINATED) < 1e-9, "自Mod泥上の創傷確率は0.30: " + hitMud.b);
            h.assertTrue(hitMud.c == 0.0, "泥上では誤飲なし");
            SurvivalGameTests.drain(h, runtime);
            player.setHealth(player.getMaxHealth());

            // 3. 生物汚染段階1以上の土壌上での屋外実被弾 -> wound 0.30、非外傷(FREEZE)は0
            level.setBlockAndUpdate(bioPos, Blocks.DIRT.defaultBlockState());
            BlockContamination.set(level, bioPos, new SoilContamination(0, 0, 0.05, 6.5, 0, 1e7));
            player.setPos(bioPos.getX() + 0.5, bioPos.getY() + 1.0, bioPos.getZ() + 0.5);
            player.invulnerableTime = 0;
            h.assertTrue(player.hurt(level.damageSources().generic(), 2.0f), "生物汚染土壌上で実被弾");
            var hitBio = runtime.data.frames.stream().filter(f -> f.kind == PhysiologyData.Kind.HIT).reduce((a, b) -> b).orElseThrow();
            h.assertTrue(Math.abs(hitBio.b - Infection.P0_WOUND_CONTAMINATED) < 1e-9, "生物汚染土壌上の創傷確率は0.30: " + hitBio.b);
            SurvivalGameTests.drain(h, runtime);
            player.setHealth(player.getMaxHealth());

            player.invulnerableTime = 0;
            h.assertTrue(player.hurt(level.damageSources().freeze(), 2.0f), "非外傷(FREEZE)被弾");
            var hitFreeze = runtime.data.frames.stream().filter(f -> f.kind == PhysiologyData.Kind.HIT).reduce((a, b) -> b).orElseThrow();
            h.assertTrue(hitFreeze.b == 0.0, "FREEZEでは創傷感染を抽選しない");

            h.succeed();
        } finally {
            level.setBlockAndUpdate(waterPos, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(mudPos, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(bioPos, Blocks.AIR.defaultBlockState());
            SurvivalRuntime.INPUTS.remove(level);
            SurvivalGameTests.time(level, original);
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "infection127", timeoutTicks = 400)
    public static void woundProphylaxisAndZoonoticSingleRollContactApi(GameTestHelper h) {
        var level = h.getLevel();
        long original = level.getGameTime();
        SurvivalRuntime.INPUTS.put(level, new SurvivalGameTests.Inputs(original));
        try (var person = new SurvivalGameTests.Person(level, h.absolutePos(new BlockPos(4, 2, 1)), "inf_contact")) {
            var player = person.player;
            var runtime = person.runtime;

            runtime.data.infection.rngSeed = findSeedForFirstRollBelow(Infection.P0_WOUND_TRAUMA);
            runtime.data.infection.rollSequence = 0;

            runtime.hit(2.0, Infection.P0_WOUND_TRAUMA, 0.0);
            SurvivalGameTests.drain(h, runtime);
            h.assertTrue(runtime.data.infection.track(Infection.Type.WOUND).phase == Infection.Phase.INCUBATING, "被弾で創傷感染が潜伏開始");
            h.assertTrue(runtime.data.infection.rollSequence == 1, "単発抽選は1回のみ");

            SurvivalGameTests.time(level, original + 2000);
            runtime.treatWash();
            runtime.treatBandage();
            SurvivalGameTests.drain(h, runtime);
            h.assertTrue(runtime.data.infection.track(Infection.Type.WOUND).phase == Infection.Phase.NONE, "0.25 GAME日以内の処置で潜伏解除");

            runtime.data.infection.rngSeed = findSeedForFirstRollBelow(Infection.P0_ZOONOTIC_BITE);
            runtime.data.infection.rollSequence = 0;
            h.assertTrue(InfectionContactEvent.animalBite(player, 3.0, 0.0), "動物咬傷APIが受理される");
            SurvivalGameTests.drain(h, runtime);
            h.assertTrue(runtime.data.infection.track(Infection.Type.ZOONOTIC).phase == Infection.Phase.INCUBATING, "咬傷で潜伏開始");
            long seqAfterBite = runtime.data.infection.rollSequence;
            h.assertTrue(seqAfterBite == 1, "単発抽選連番が1");

            CompoundTag saved = runtime.data.save();
            h.assertTrue(saved.getInt("format") == 4, "format=4で保存される");
            var loaded = PhysiologyData.load(saved);
            h.assertTrue(loaded.infection.rollSequence == seqAfterBite, "復元後も連番が維持され再抽選しない");
            h.assertTrue(loaded.infection.track(Infection.Type.ZOONOTIC).phase == Infection.Phase.INCUBATING, "潜伏状態が復元される");

            h.assertFalse(InfectionContactEvent.animalBite(player, 0.0, 0.0), "実ダメージ0は抽選しない");

            h.succeed();
        } finally {
            SurvivalRuntime.INPUTS.remove(level);
            SurvivalGameTests.time(level, original);
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "infection127", timeoutTicks = 400)
    public static void entericRejectionMaintainedAndExplicitExposureRecovers(GameTestHelper h) {
        var level = h.getLevel();
        long original = level.getGameTime();
        SurvivalRuntime.INPUTS.put(level, new SurvivalGameTests.Inputs(original));
        try (var person = new SurvivalGameTests.Person(level, h.absolutePos(new BlockPos(7, 2, 1)), "inf_enteric")) {
            var player = person.player;
            var runtime = person.runtime;

            runtime.data.body.water = 40.0;
            var rawWater = RelicProperties.container("sealed_water_container", AshenFrontierCore.id("raw_water"), 1.0);
            player.setItemInHand(InteractionHand.MAIN_HAND, rawWater);
            player.setShiftKeyDown(false);
            var res = rawWater.use(level, player, InteractionHand.MAIN_HAND);
            h.assertTrue(res.getResult() == InteractionResult.FAIL, "汚染水の通常飲用は拒否を維持");

            runtime.data.body.water = 42.0;
            runtime.data.body.energy = 18_000_000.0;
            runtime.data.infection.rngSeed = findSeedForFirstRollBelow(Infection.P0_ENTERIC_CONTAMINATED_INTAKE);
            runtime.data.infection.rollSequence = 0;
            h.assertTrue(InfectionContactEvent.contaminatedIntake(player), "明示汚染曝露が受理される");
            SurvivalGameTests.drain(h, runtime);
            h.assertTrue(runtime.data.infection.track(Infection.Type.ENTERIC).phase == Infection.Phase.INCUBATING, "腸管感染が潜伏開始");

            long now = original + 12_000;
            SurvivalGameTests.time(level, now);
            runtime.capture();
            SurvivalGameTests.drain(h, runtime);
            h.assertTrue(runtime.data.infection.track(Infection.Type.ENTERIC).phase == Infection.Phase.ACTIVE, "0.5 GAME日で発症");
            h.assertTrue(person.packets.stream().anyMatch(p -> p.stage(17) > 0), "発症中は主観段階が同期される");

            for (int i = 0; i < 4; i++) {
                runtime.data.body.water = 42.0;
                runtime.data.body.energy = 18_000_000.0;
                now += 6_000;
                SurvivalGameTests.time(level, now);
                runtime.capture();
                SurvivalGameTests.drain(h, runtime);
            }
            h.assertTrue(runtime.data.infection.track(Infection.Type.ENTERIC).phase == Infection.Phase.IMMUNE, "支持療法で回復し免疫へ遷移");

            h.succeed();
        } finally {
            SurvivalRuntime.INPUTS.remove(level);
            SurvivalGameTests.time(level, original);
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "infection127", timeoutTicks = 400)
    public static void formatV4CorruptionFaintingAndTeamTransferPreserveInfection(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        long original = level.getGameTime();
        SurvivalRuntime.INPUTS.put(level, new SurvivalGameTests.Inputs(original));
        try (var person = new SurvivalGameTests.Person(level, h.absolutePos(new BlockPos(10, 2, 1)), "inf_faint")) {
            var player = person.player;
            attachPlayer(level, player);
            var runtime = person.runtime;

            // format=3 の旧タグは破損停止し原文保全される
            CompoundTag oldFormat = runtime.data.save();
            oldFormat.putInt("format", 3);
            h.assertTrue(PhysiologyAttachment.read(oldFormat).blocked(), "format=3は破損停止扱い");

            // INFECTION_CONTACT の不正な generation/確率も load で弾かれ原文保全停止
            runtime.infectionContact(Infection.Type.ZOONOTIC, 0.35, 0.0);
            CompoundTag badContact = runtime.data.save();
            ListTag frames = badContact.getList("frames", 10);
            frames.getCompound(frames.size() - 1).putLong("generation", 99);
            h.assertTrue(PhysiologyAttachment.read(badContact).blocked(), "不正なINFECTION_CONTACTは原文保全停止");
            SurvivalGameTests.drain(h, runtime);

            // 発症＋免疫＋負傷をセット
            var enteric = runtime.data.infection.track(Infection.Type.ENTERIC);
            enteric.phase = Infection.Phase.ACTIVE;
            enteric.remainingGameSeconds = 120_000.0;
            var wound = runtime.data.infection.track(Infection.Type.WOUND);
            wound.phase = Infection.Phase.IMMUNE;
            wound.remainingGameSeconds = 100_000.0;
            runtime.data.body.injury = 45.0;

            var teams = TeamData.get(level.getServer());
            teams.ensurePersonalTeam(player);
            UUID otherOwner = UUID.randomUUID();
            teams.create(otherOwner, "inf_team_b");
            h.assertTrue(teams.invite(otherOwner, player.getUUID()), "別チームへ招待");
            h.assertTrue(teams.accept(player.getUUID()), "別チームへ移籍");
            h.assertTrue(runtime.data.infection.track(Infection.Type.ENTERIC).phase == Infection.Phase.ACTIVE, "チーム移籍で発症が消えない");
            h.assertTrue(runtime.data.infection.track(Infection.Type.WOUND).phase == Infection.Phase.IMMUNE, "チーム移籍で免疫が消えない");

            player.hurt(level.damageSources().genericKill(), Float.MAX_VALUE);
            var respawned = level.getServer().getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
            respawned.connection.player = respawned;
            var afterData = respawned.getData(AshenFrontierSurvival.DATA);
            h.assertTrue(afterData.infection.track(Infection.Type.ENTERIC).phase == Infection.Phase.ACTIVE, "気絶後も発症を保持");
            h.assertTrue(afterData.infection.track(Infection.Type.WOUND).phase == Infection.Phase.IMMUNE, "気絶後も免疫を保持");
            h.assertTrue(afterData.body.injury >= 45.0, "気絶後も重傷を保持");

            respawned.discard();
            h.succeed();
        } finally {
            SurvivalRuntime.INPUTS.remove(level);
            SurvivalGameTests.time(level, original);
        }
    }
}
