package io.github.rs0325.ashenfrontier.survival;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.SoilContamination;
import io.github.rs0325.ashenfrontier.core.food.FoodStorage;
import io.github.rs0325.ashenfrontier.core.food.FoodUse;
import io.github.rs0325.ashenfrontier.core.shelter.Shelter;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import io.github.rs0325.ashenfrontier.core.terminal.TerminalAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

@GameTestHolder(AshenFrontierSurvival.MOD_ID)
@PrefixGameTestTemplate(false)
public final class FaintingGameTests {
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

    private static ServerPlayer killAndRespawn(GameTestHelper h, ServerLevel level, ServerPlayer player) {
        player.hurt(level.damageSources().genericKill(), Float.MAX_VALUE);
        h.assertTrue(player.isDeadOrDying(), "実際の死亡を経由する");
        var respawned = level.getServer().getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
        respawned.connection.player = respawned;
        return respawned;
    }

    private static int countItem(ServerPlayer player, net.minecraft.world.item.Item item) {
        int total = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            var stack = player.getInventory().getItem(i);
            if (stack.is(item)) total += stack.getCount();
        }
        return total;
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "fainting128", timeoutTicks = 400)
    public static void faintingPreservesLongTermStateAndRescuesLethalValues(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        long originalTime = level.getGameTime();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        var inputs = new SurvivalGameTests.Inputs(originalTime);
        SurvivalRuntime.INPUTS.put(level, inputs);
        var list = level.getServer().getPlayerList();
        ServerPlayer respawned = null;
        try (var person = new SurvivalGameTests.Person(level, pos, "faint128_health")) {
            attachPlayer(level, person.player);
            person.player.setRespawnPosition(level.dimension(), pos, 0, true, false);
            var data = person.player.getData(AshenFrontierSurvival.DATA);
            // 致命値と保持すべき長期状態を設定
            data.body.core = 306.0;
            data.body.skin = 286.0;
            data.body.wet = 1.0;
            data.body.water = 35.0;
            data.body.energy = 0;
            data.body.emptyEnergy = 100_000;
            data.body.stamina = 0;
            data.body.exhausted = true;
            data.body.damage = 3.5;
            data.body.fatigue = 82;
            data.body.sleepDebt = 50_000;
            data.body.injury = 45;
            data.body.mental = 30;
            data.body.wearFraction = 0.5;
            Physiology.refresh(data.body);

            data.exposure.load[0] = 1.4;
            data.exposure.load[1] = 1.3;
            data.exposure.load[2] = 1.2;
            data.exposure.load[4] = 1.2e-6;
            data.exposure.load[6] = 0.4;
            data.exposure.externalLower = 0.015;
            data.exposure.externalUpper = 0.02;
            data.exposure.committedLower = 0.005;
            data.exposure.committedUpper = 0.008;
            data.exposure.damage = 2.0;
            data.exposure.grace = 0;
            Exposure.refresh(data.exposure);

            respawned = killAndRespawn(h, level, person.player);
            var runtime = AshenFrontierSurvival.ACTIVE.get(respawned);
            h.assertTrue(runtime != null, "リスポーン後に生理ランタイムが稼働する");
            SurvivalGameTests.drain(h, runtime);
            var after = respawned.getData(AshenFrontierSurvival.DATA);

            // 救命補正されている
            h.assertTrue(after.body.core >= Fainting.RESCUE_CORE_MIN && after.body.core <= Fainting.RESCUE_CORE_MAX, "深部体温が救命域にある");
            h.assertTrue(after.body.water >= Fainting.RESCUE_WATER_MIN, "体水分が救命域にある");
            h.assertTrue(after.body.energy >= Fainting.RESCUE_ENERGY_MIN, "エネルギーが救命域にある");
            h.assertTrue(after.body.emptyEnergy == 0 && after.body.damage == 0 && !after.body.exhausted, "致命カウンタと端数がリセットされる");
            h.assertTrue(after.exposure.load[0] <= Fainting.RESCUE_ACUTE_GAS_MAX && after.exposure.damage == 0, "急性ガス負荷と端数が救命域へ戻る");

            // 長期状態・累積Sv・デバフは保持される
            h.assertTrue(Math.abs(after.body.fatigue - 82) < 1e-6, "疲労を保持する");
            h.assertTrue(Math.abs(after.body.sleepDebt - 50_000) < 1e-6, "睡眠負債を保持する");
            h.assertTrue(after.body.injury >= 45, "負傷を保持する");
            h.assertTrue(Math.abs(after.exposure.externalLower - 0.015) < 1e-9, "累積外部Svを保持する");
            h.assertTrue(Math.abs(after.exposure.committedUpper - 0.008) < 1e-9, "累積内部Svを保持する");
            h.assertTrue(Math.abs(after.exposure.load[4] - 1.2e-6) < 1e-12, "化学物質負荷を保持する");

            // 復帰直後の快適環境で連続気絶（追加ダメージ）しない
            float hpBefore = respawned.getHealth();
            long now = level.getGameTime();
            SurvivalGameTests.time(level, now + 120);
            SurvivalGameTests.drain(h, runtime);
            h.assertTrue(respawned.getHealth() >= hpBefore && after.body.damage == 0 && after.exposure.damage == 0,
                    "復帰直後の連続気絶を防ぐ");

            // 破損データは死亡クローンでも自動初期化せず原文を保全する
            var corruptTag = new CompoundTag();
            corruptTag.putInt("format", 999);
            var blocked = PhysiologyData.failed(corruptTag);
            respawned.setData(AshenFrontierSurvival.DATA, blocked);
            var second = killAndRespawn(h, level, respawned);
            list.remove(respawned);
            respawned = second;
            h.assertTrue(respawned.getData(AshenFrontierSurvival.DATA).blocked(), "破損データは死亡後も原文保全で停止を維持する");
            var saved = respawned.serializeAttachments(respawned.registryAccess());
            h.assertTrue(saved.getCompound(AshenFrontierSurvival.id("physiology").toString()).getInt("format") == 999,
                    "破損原文が変化しない");
        } finally {
            if (respawned != null) list.remove(respawned);
            SurvivalGameTests.time(level, originalTime);
            SurvivalRuntime.INPUTS.remove(level);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "fainting128", timeoutTicks = 400)
    public static void deathDropsIntoSingleBelongingsAndPreservesTerminalModules(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        boolean oldKeep = level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(false, level.getServer());
        SurvivalRuntime.INPUTS.put(level, new SurvivalGameTests.Inputs(level.getGameTime()));
        var list = level.getServer().getPlayerList();
        ServerPlayer respawned = null;
        var box = new AABB(pos).inflate(4);
        try (var person = new SurvivalGameTests.Person(level, pos, "faint128_drop")) {
            attachPlayer(level, person.player);
            person.player.setRespawnPosition(level.dimension(), pos, 0, true, false);

            // 所持品＋防具＋オフハンド＋個人端末モジュール
            person.player.getInventory().add(new ItemStack(Items.COBBLESTONE, 32));
            person.player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            person.player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TORCH, 5));
            ResourceLocation moduleId = AshenFrontierCore.id("test_module_128");
            person.player.getData(TerminalAttachments.MODULES).add(moduleId);

            // 死亡
            person.player.hurt(level.damageSources().genericKill(), Float.MAX_VALUE);
            h.assertTrue(person.player.isDeadOrDying(), "死亡状態になる");

            // 同じ死亡インスタンスに対する重複ドロップイベントでも二重生成しない
            var duplicateDrop = new ArrayList<ItemEntity>();
            duplicateDrop.add(new ItemEntity(level, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, new ItemStack(Items.DIAMOND, 1)));
            NeoForge.EVENT_BUS.post(new LivingDropsEvent(person.player, level.damageSources().genericKill(), duplicateDrop, false));

            var groundItems = level.getEntitiesOfClass(ItemEntity.class, box);
            h.assertTrue(groundItems.isEmpty(), "地面に通常ItemEntityが散らばらない");

            var belongings = level.getEntitiesOfClass(BelongingsEntity.class, box, b -> person.player.getUUID().equals(b.ownerId()));
            h.assertTrue(belongings.size() == 1, "遺留品が1つだけ生成される: actual=" + belongings.size());
            var bag = belongings.getFirst();
            h.assertTrue(bag.totalItemCount() == 38, "全所持品(32+1+5=38)が格納され重複しない: actual=" + bag.totalItemCount());
            h.assertTrue(BelongingsLedger.get(level.getServer()).entry(bag.belongingsId()).isPresent(), "台帳に記録される");

            // リスポーン後に端末装着物が保持され、二重生成されていない
            respawned = list.respawn(person.player, false, Entity.RemovalReason.KILLED);
            respawned.connection.player = respawned;
            var modules = respawned.getData(TerminalAttachments.MODULES);
            h.assertTrue(modules.size() == 1 && modules.contains(moduleId), "個人端末の装着モジュールが保持され二重化しない");

            // 本人が回収できる
            var result = bag.claim(respawned);
            h.assertTrue(result == BelongingsEntity.ClaimResult.CLAIMED_ALL, "本人が全回収できる: actual=" + result);
            h.assertTrue(bag.isRemoved(), "全回収後に遺留品が除去される");
            h.assertTrue(countItem(respawned, Items.COBBLESTONE) == 32
                    && countItem(respawned, Items.IRON_HELMET) == 1
                    && countItem(respawned, Items.TORCH) == 5, "全アイテムが戻る");
        } finally {
            level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(oldKeep, level.getServer());
            if (respawned != null) list.remove(respawned);
            SurvivalRuntime.INPUTS.remove(level);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "fainting128", timeoutTicks = 400)
    public static void multipleDeathsKeepPreviousBelongingsIntact(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        boolean oldKeep = level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(false, level.getServer());
        SurvivalRuntime.INPUTS.put(level, new SurvivalGameTests.Inputs(level.getGameTime()));
        var list = level.getServer().getPlayerList();
        ServerPlayer second = null;
        ServerPlayer third = null;
        var box = new AABB(pos).inflate(4);
        try (var person = new SurvivalGameTests.Person(level, pos, "faint128_multi")) {
            attachPlayer(level, person.player);
            person.player.setRespawnPosition(level.dimension(), pos, 0, true, false);
            person.player.getInventory().add(new ItemStack(Items.COAL, 12));
            second = killAndRespawn(h, level, person.player);
            second.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);

            // 1回目の遺留品を回収せずに同じ場所で2回目の死亡
            second.getInventory().add(new ItemStack(Items.IRON_INGOT, 7));
            third = killAndRespawn(h, level, second);
            list.remove(second);
            second = null;

            var belongings = level.getEntitiesOfClass(BelongingsEntity.class, box, b -> person.player.getUUID().equals(b.ownerId()));
            h.assertTrue(belongings.size() == 2, "再死亡で前の遺留品を上書き・消去しない: actual=" + belongings.size());
            for (var bag : belongings) {
                h.assertTrue(bag.claim(third) == BelongingsEntity.ClaimResult.CLAIMED_ALL, "各遺留品を回収できる");
            }
            h.assertTrue(countItem(third, Items.COAL) == 12 && countItem(third, Items.IRON_INGOT) == 7,
                    "1回目と2回目の両方のアイテムを回収できる");
        } finally {
            level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(oldKeep, level.getServer());
            if (second != null) list.remove(second);
            if (third != null) list.remove(third);
            SurvivalRuntime.INPUTS.remove(level);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "fainting128", timeoutTicks = 400)
    public static void teamRecoveryAndOutsiderDenied(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        boolean oldKeep = level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(false, level.getServer());
        SurvivalRuntime.INPUTS.put(level, new SurvivalGameTests.Inputs(level.getGameTime()));
        var list = level.getServer().getPlayerList();
        var box = new AABB(pos).inflate(4);
        try (var owner = new SurvivalGameTests.Person(level, pos, "faint128_owner");
             var mate = new SurvivalGameTests.Person(level, pos, "faint128_mate");
             var outsider = new SurvivalGameTests.Person(level, pos, "faint128_out")) {
            attachPlayer(level, owner.player);
            try {
                var teams = TeamData.get(level.getServer());
                teams.ensurePersonalTeam(owner.player);
                teams.ensurePersonalTeam(mate.player);
                teams.ensurePersonalTeam(outsider.player);
                h.assertTrue(teams.invite(owner.player.getUUID(), mate.player.getUUID()), "招待できる");
                h.assertTrue(teams.accept(mate.player.getUUID()), "同チームへ参加できる");

                owner.player.getInventory().add(new ItemStack(Items.COPPER_INGOT, 15));
                owner.player.hurt(level.damageSources().genericKill(), Float.MAX_VALUE);
                var bag = level.getEntitiesOfClass(BelongingsEntity.class, box, b -> owner.player.getUUID().equals(b.ownerId())).getFirst();

                // 無関係プレイヤーは拒否される
                h.assertTrue(bag.claim(outsider.player) == BelongingsEntity.ClaimResult.DENIED, "別チームは拒否される");
                h.assertTrue(!bag.isRemoved() && bag.totalItemCount() == 15 && countItem(outsider.player, Items.COPPER_INGOT) == 0,
                        "拒否時に遺留品は減らず渡らない");

                // 同チームメンバーは回収できる
                h.assertTrue(bag.claim(mate.player) == BelongingsEntity.ClaimResult.CLAIMED_ALL, "同チームメンバーは回収できる");
                h.assertTrue(bag.isRemoved() && countItem(mate.player, Items.COPPER_INGOT) == 15, "全アイテムが同チームへ渡る");
                var entry = BelongingsLedger.get(level.getServer()).entry(bag.belongingsId()).orElseThrow();
                h.assertTrue(entry.claimed && entry.claims.size() == 1 && entry.claims.getFirst().actorId().equals(mate.player.getUUID()),
                        "回収履歴にチームメンバーの回収が記録される");
            } finally {
                list.remove(owner.player);
                for (var e : level.getEntitiesOfClass(BelongingsEntity.class, box, b -> owner.player.getUUID().equals(b.ownerId()))) e.discard();
            }
        } finally {
            level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(oldKeep, level.getServer());
            SurvivalRuntime.INPUTS.remove(level);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "fainting128", timeoutTicks = 400)
    public static void fullInventoryAllowsPartialAndLaterFullRecovery(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        boolean oldKeep = level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(false, level.getServer());
        SurvivalRuntime.INPUTS.put(level, new SurvivalGameTests.Inputs(level.getGameTime()));
        var list = level.getServer().getPlayerList();
        ServerPlayer respawned = null;
        var box = new AABB(pos).inflate(4);
        try (var person = new SurvivalGameTests.Person(level, pos, "faint128_full")) {
            attachPlayer(level, person.player);
            person.player.setRespawnPosition(level.dimension(), pos, 0, true, false);
            person.player.getInventory().add(new ItemStack(Items.STONE, 64));
            person.player.getInventory().add(new ItemStack(Items.STICK, 10));
            respawned = killAndRespawn(h, level, person.player);

            var bag = level.getEntitiesOfClass(BelongingsEntity.class, box, b -> person.player.getUUID().equals(b.ownerId())).getFirst();
            // インベントリ36枠を別アイテムで満杯にする
            for (int i = 0; i < respawned.getInventory().items.size(); i++) {
                respawned.getInventory().items.set(i, new ItemStack(Items.DIRT, 64));
            }
            h.assertTrue(bag.claim(respawned) == BelongingsEntity.ClaimResult.FULL, "満杯時は回収できず残る");
            h.assertTrue(!bag.isRemoved() && bag.totalItemCount() == 74, "満杯時に遺留品が消えない");

            // 1枠だけ空けると部分回収できる
            respawned.getInventory().items.set(0, ItemStack.EMPTY);
            h.assertTrue(bag.claim(respawned) == BelongingsEntity.ClaimResult.CLAIMED_PARTIAL, "1枠空くと部分回収できる");
            h.assertTrue(!bag.isRemoved() && bag.totalItemCount() == 10 && countItem(respawned, Items.STONE) == 64,
                    "1スタックだけ移り残りが保持される");

            // さらに1枠空けて残りも回収完了
            respawned.getInventory().items.set(1, ItemStack.EMPTY);
            h.assertTrue(bag.claim(respawned) == BelongingsEntity.ClaimResult.CLAIMED_ALL, "残りも全回収できる");
            h.assertTrue(bag.isRemoved() && countItem(respawned, Items.STICK) == 10, "全回収完了後に除去される");
        } finally {
            level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(oldKeep, level.getServer());
            if (respawned != null) list.remove(respawned);
            SurvivalRuntime.INPUTS.remove(level);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "fainting128", timeoutTicks = 400)
    public static void simultaneousClaimInSameTickClaimsOnlyOnce(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        boolean oldKeep = level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(false, level.getServer());
        SurvivalRuntime.INPUTS.put(level, new SurvivalGameTests.Inputs(level.getGameTime()));
        var list = level.getServer().getPlayerList();
        ServerPlayer respawned = null;
        var box = new AABB(pos).inflate(4);
        try (var owner = new SurvivalGameTests.Person(level, pos, "faint128_simA");
             var mate = new SurvivalGameTests.Person(level, pos, "faint128_simB")) {
            attachPlayer(level, owner.player);
            owner.player.setRespawnPosition(level.dimension(), pos, 0, true, false);
            var teams = TeamData.get(level.getServer());
            teams.ensurePersonalTeam(owner.player);
            teams.ensurePersonalTeam(mate.player);
            teams.invite(owner.player.getUUID(), mate.player.getUUID());
            teams.accept(mate.player.getUUID());

            owner.player.getInventory().add(new ItemStack(Items.GOLD_INGOT, 9));
            respawned = killAndRespawn(h, level, owner.player);
            var bag = level.getEntitiesOfClass(BelongingsEntity.class, box, b -> owner.player.getUUID().equals(b.ownerId())).getFirst();

            // 同tickで生存中の2人（リスポーン後の本人とチームメンバー）が同時に回収
            var first = bag.claim(respawned);
            var second = bag.claim(mate.player);
            h.assertTrue(first == BelongingsEntity.ClaimResult.CLAIMED_ALL
                    && second == BelongingsEntity.ClaimResult.ALREADY_CLAIMED,
                    "同時回収は1回だけ成功する: first=" + first + " second=" + second);
            h.assertTrue(countItem(respawned, Items.GOLD_INGOT) + countItem(mate.player, Items.GOLD_INGOT) == 9,
                    "アイテム総数が二重生成されない");
            var entry = BelongingsLedger.get(level.getServer()).entry(bag.belongingsId()).orElseThrow();
            h.assertTrue(entry.claimed && entry.claims.size() == 1, "台帳の回収履歴も1回のみ");
        } finally {
            level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(oldKeep, level.getServer());
            if (respawned != null) list.remove(respawned);
            SurvivalRuntime.INPUTS.remove(level);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "fainting128", timeoutTicks = 400)
    @SuppressWarnings("unchecked")
    public static void respawnWithoutBedOrBrokenBedFallsBackToShelter(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var deathPos = h.absolutePos(new BlockPos(1, 2, 1));
        var bedPos = h.absolutePos(new BlockPos(3, 2, 1));
        var shelterPos = h.absolutePos(new BlockPos(5, 2, 5));
        for (var p : List.of(deathPos, bedPos, bedPos.east(), shelterPos)) {
            level.setBlock(p.below(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(p.above(), Blocks.AIR.defaultBlockState(), 3);
        }
        var providerField = Shelter.class.getDeclaredField("provider");
        providerField.setAccessible(true);
        var previousProvider = (Function<ServerLevel, Shelter.Location>) providerField.get(null);
        var testLocation = new Shelter.Location("test_128", "manifest_128", shelterPos, shelterPos.east(), shelterPos.west());
        Shelter.locations(l -> l == level.getServer().overworld() ? testLocation : null);
        SurvivalRuntime.INPUTS.put(level, new SurvivalGameTests.Inputs(level.getGameTime()));
        var list = level.getServer().getPlayerList();
        ServerPlayer r1 = null;
        ServerPlayer r2 = null;
        try (var person = new SurvivalGameTests.Person(level, deathPos, "faint128_shelter")) {
            attachPlayer(level, person.player);
            // 1) 寝床なし -> 初期シェルターへ復帰
            person.player.setRespawnPosition(level.dimension(), null, 0, false, false);
            r1 = killAndRespawn(h, level, person.player);
            h.assertTrue(r1.blockPosition().equals(shelterPos),
                    "寝床なしではShelter.locationへ復帰する: actual=" + r1.blockPosition() + " expected=" + shelterPos);

            // 2) ベッドを設置して設定した後に破壊 -> 初期シェルターへ復帰
            level.setBlock(bedPos, Blocks.RED_BED.defaultBlockState()
                    .setValue(BedBlock.FACING, Direction.EAST).setValue(BedBlock.PART, BedPart.FOOT), 3);
            level.setBlock(bedPos.east(), Blocks.RED_BED.defaultBlockState()
                    .setValue(BedBlock.FACING, Direction.EAST).setValue(BedBlock.PART, BedPart.HEAD), 3);
            r1.setRespawnPosition(level.dimension(), bedPos, 0, false, false);
            level.setBlock(bedPos, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(bedPos.east(), Blocks.AIR.defaultBlockState(), 3);

            r2 = killAndRespawn(h, level, r1);
            list.remove(r1);
            r1 = null;
            h.assertTrue(r2.blockPosition().equals(shelterPos),
                    "寝床破壊でもShelter.locationへ復帰する: actual=" + r2.blockPosition() + " expected=" + shelterPos);
        } finally {
            Shelter.locations(previousProvider);
            if (r1 != null) list.remove(r1);
            if (r2 != null) list.remove(r2);
            SurvivalRuntime.INPUTS.remove(level);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "fainting128", timeoutTicks = 400)
    public static void saveAndReloadPreservesBelongingsAndLedger(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        var box = new AABB(pos).inflate(4);
        try (var person = new SurvivalGameTests.Person(level, pos, "faint128_save")) {
            var teams = TeamData.get(level.getServer());
            var team = teams.ensurePersonalTeam(person.player);

            var bag = AshenFrontierSurvival.BELONGINGS.get().create(level);
            h.assertTrue(bag != null, "遺留品エンティティを生成できる");
            UUID id = UUID.randomUUID();
            bag.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            bag.initialize(id, person.player.getUUID(), person.player.getGameProfile().getName(), team.id(),
                    level.getGameTime(), List.of(new ItemStack(Items.STONE, 20), new ItemStack(Items.ARROW, 12)));
            level.addFreshEntity(bag);
            BelongingsLedger.get(level.getServer()).register(id, person.player.getUUID(), team.id(),
                    level.dimension().location().toString(), pos, level.getGameTime(), 32);

            // 1枠だけ空けて部分回収し、その状態を保存
            for (int i = 0; i < person.player.getInventory().items.size(); i++) {
                person.player.getInventory().items.set(i, new ItemStack(Items.DIRT, 64));
            }
            person.player.getInventory().items.set(0, ItemStack.EMPTY);
            h.assertTrue(bag.claim(person.player) == BelongingsEntity.ClaimResult.CLAIMED_PARTIAL, "部分回収する");

            var entityTag = new CompoundTag();
            bag.saveWithoutId(entityTag);
            bag.discard();

            var ledgerTag = BelongingsLedger.get(level.getServer()).save(new CompoundTag(), level.registryAccess());
            var restoredLedger = BelongingsLedger.load(ledgerTag, level.registryAccess());
            var restoredEntry = restoredLedger.entry(id).orElseThrow();
            h.assertTrue(!restoredEntry.claimed && restoredEntry.remainingCount == 12 && restoredEntry.claims.size() == 1,
                    "台帳の保存・復元で残数と回収履歴を保持する");

            var reloaded = AshenFrontierSurvival.BELONGINGS.get().create(level);
            reloaded.load(entityTag);
            level.addFreshEntity(reloaded);
            h.assertTrue(reloaded.belongingsId().equals(id) && reloaded.ownerId().equals(person.player.getUUID())
                    && reloaded.totalItemCount() == 12 && reloaded.claimHistory().size() == 1,
                    "エンティティの保存・復元で所有・残アイテム・回収履歴を保持する");

            person.player.getInventory().items.set(1, ItemStack.EMPTY);
            h.assertTrue(reloaded.claim(person.player) == BelongingsEntity.ClaimResult.CLAIMED_ALL,
                    "再起動復元後も残りを回収完了できる");
            h.assertTrue(countItem(person.player, Items.ARROW) == 12, "残アイテムが正しく戻る");
        } finally {
            for (var e : level.getEntitiesOfClass(BelongingsEntity.class, box)) e.discard();
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "fainting128", timeoutTicks = 400)
    public static void rescuePhysiologyResetsWithoutGivingItems(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        SurvivalRuntime.INPUTS.put(level, new SurvivalGameTests.Inputs(level.getGameTime()));
        var list = level.getServer().getPlayerList();
        try (var person = new SurvivalGameTests.Person(level, pos, "faint128_rescue")) {
            attachPlayer(level, person.player);
            try {
                var data = person.player.getData(AshenFrontierSurvival.DATA);
                data.body.injury = 60;
                data.body.water = 38.0;
                data.exposure.externalUpper = 0.05;
                // 保留摂取ありの状態でもクラッシュしないこと
                var can = IntakeGameTests.food("canned_food", 1, level.getGameTime());
                person.player.setItemInHand(InteractionHand.MAIN_HAND, can);
                FoodUse.request(person.player, InteractionHand.MAIN_HAND, FoodUse.Action.START);

                int result = level.getServer().getCommands().getDispatcher().execute(
                        "ashenfrontier rescue physiology " + person.player.getGameProfile().getName(),
                        level.getServer().createCommandSourceStack());
                h.assertTrue(result == 1, "rescue physiology コマンドが成功する");
                IntakeService.retry();
                var reset = person.player.getData(AshenFrontierSurvival.DATA);
                h.assertTrue(!reset.blocked() && reset.body.injury == 0 && reset.body.water == 42.0
                        && reset.exposure.externalUpper == 0, "生理状態が初期化される");
                int items = 0;
                for (int i = 0; i < person.player.getInventory().getContainerSize(); i++) {
                    items += person.player.getInventory().getItem(i).getCount();
                }
                h.assertTrue(items == 1, "rescueを通常の食料・資料配布にしない（元の1個のみ）");

                // 死亡中プレイヤーには拒否される
                person.player.hurt(level.damageSources().genericKill(), Float.MAX_VALUE);
                int deadResult = level.getServer().getCommands().getDispatcher().execute(
                        "ashenfrontier rescue physiology " + person.player.getGameProfile().getName(),
                        level.getServer().createCommandSourceStack());
                h.assertTrue(deadResult == 0 && !AshenFrontierSurvival.ACTIVE.containsKey(person.player),
                        "死亡中プレイヤーへの rescue physiology は拒否される");
            } finally {
                list.remove(person.player);
            }
        } finally {
            SurvivalRuntime.INPUTS.remove(level);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "fainting128_pending", timeoutTicks = 400)
    public static void pendingFramesBeforeDeathAreEvaluatedAndRoomRetentionIsReleased(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        long originalTime = level.getGameTime();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        SurvivalRuntime.INPUTS.put(level, new SurvivalGameTests.Inputs(originalTime));
        var list = level.getServer().getPlayerList();
        ServerPlayer respawned = null;
        try (var person = new SurvivalGameTests.Person(level, pos, "faint128_pend")) {
            attachPlayer(level, person.player);
            person.player.setRespawnPosition(level.dimension(), pos, 0, true, false);
            var runtime = person.runtime;
            // 未評価の SPAN・MINING・SPAN・HIT を積んだまま死亡させる
            SurvivalGameTests.time(level, originalTime + 20);
            runtime.mining(new SoilContamination(0.01, 0, 0, 7.0, 0, 0));
            SurvivalGameTests.time(level, originalTime + 40);
            runtime.hit(4.0);
            runtime.data.body.core = 306.0;
            runtime.data.body.damage = 3.0;
            h.assertTrue(!runtime.data.frames.isEmpty(), "死亡前に未評価フレームが存在する");

            person.player.hurt(level.damageSources().genericKill(), Float.MAX_VALUE);
            h.assertTrue(person.player.isDeadOrDying(), "死亡状態になる");
            h.assertTrue(!AshenFrontierSurvival.ACTIVE.containsKey(person.player), "死亡画面中はACTIVEから外れて生理更新が停止する");

            SurvivalGameTests.time(level, originalTime + 80);
            respawned = list.respawn(person.player, false, Entity.RemovalReason.KILLED);
            respawned.connection.player = respawned;
            var newRuntime = AshenFrontierSurvival.ACTIVE.get(respawned);
            h.assertTrue(newRuntime != null && newRuntime.data.hasPendingFaint(), "未評価フレームの後ろにFAINT境界が積まれる");

            float hpBefore = respawned.getHealth();
            SurvivalGameTests.drain(h, newRuntime);
            // retire を確実に完了させる
            newRuntime.work(System.nanoTime() + 10_000_000, 32);

            var after = newRuntime.data;
            h.assertTrue(!after.hasPendingFaint(), "FAINT境界が評価完了する");
            h.assertTrue(after.body.injury >= 20.0, "死亡前の未評価HIT負傷が失われず保持される: injury=" + after.body.injury);
            h.assertTrue(after.exposure.inhaledLead > 0 || after.exposure.integral[3] > 0, "死亡前の未評価MINING粉じん・鉛が失われない");
            h.assertTrue(after.body.core >= Fainting.RESCUE_CORE_MIN, "FAINT境界で救命補正が適用される");
            h.assertTrue(respawned.getHealth() >= hpBefore && after.body.damage == 0, "死亡前のダメージがリスポーン後に適用されない");
            h.assertTrue(after.leases.size() == 1 && after.leases.containsKey(after.currentLease),
                    "死亡前の古いRoomAir保持リースが解放されリークしない: leases=" + after.leases.size());
        } finally {
            if (respawned != null) list.remove(respawned);
            SurvivalGameTests.time(level, originalTime);
            SurvivalRuntime.INPUTS.remove(level);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "fainting128", timeoutTicks = 400)
    public static void futureObservedBlockedDataPreservedAcrossDeathClone(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        var list = level.getServer().getPlayerList();
        ServerPlayer respawned = null;
        try (var person = new SurvivalGameTests.Person(level, pos, "faint128_future")) {
            attachPlayer(level, person.player);
            person.player.setRespawnPosition(level.dimension(), pos, 0, true, false);
            // 未来時刻の保存データを作成して実Attachment復元 -> blocked() にする
            var futureData = new PhysiologyData();
            long futureTick = level.getGameTime() + 5000;
            futureData.observed = futureTick;
            futureData.cursor = futureTick;
            var savedPlayer = new CompoundTag();
            person.player.saveWithoutId(savedPlayer);
            savedPlayer.getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY)
                    .put(AshenFrontierSurvival.id("physiology").toString(), futureData.save());
            var rawExpected = savedPlayer.getCompound(AttachmentHolder.ATTACHMENTS_NBT_KEY)
                    .getCompound(AshenFrontierSurvival.id("physiology").toString()).copy();

            person.logout();
            person.player.removeData(AshenFrontierSurvival.DATA);
            person.player.load(savedPlayer);
            h.assertTrue(person.player.getData(AshenFrontierSurvival.DATA).blocked(), "未来時刻データでblockedになる");

            respawned = killAndRespawn(h, level, person.player);
            h.assertTrue(respawned.getData(AshenFrontierSurvival.DATA).blocked(), "未来時刻blockedデータが死亡クローン後も停止維持する");
            h.assertTrue(!AshenFrontierSurvival.ACTIVE.containsKey(respawned), "クラッシュせずACTIVEへ登録されない");
            var afterRaw = respawned.serializeAttachments(respawned.registryAccess())
                    .getCompound(AshenFrontierSurvival.id("physiology").toString());
            h.assertTrue(afterRaw.equals(rawExpected), "未来時刻の破損原文が改変されず保全される");
        } finally {
            if (respawned != null) list.remove(respawned);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "fainting128_food", timeoutTicks = 400)
    public static void foodInBelongingsPreservesStorageHistoryThroughRecoveryAndIntake(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        long originalTime = level.getGameTime();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        boolean oldKeep = level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(false, level.getServer());
        SurvivalRuntime.INPUTS.put(level, new SurvivalGameTests.Inputs(originalTime));
        var list = level.getServer().getPlayerList();
        ServerPlayer respawned = null;
        var box = new AABB(pos).inflate(4);
        try (var person = new SurvivalGameTests.Person(level, pos, "faint128_food")) {
            attachPlayer(level, person.player);
            person.player.setRespawnPosition(level.dimension(), pos, 0, true, false);
            var cans = IntakeGameTests.food("canned_food", 2, originalTime);
            person.player.setItemInHand(InteractionHand.MAIN_HAND, cans);
            FoodStorageService.remember(person.player);
            FoodStorage.observe(level, person.player.getUUID(), pos, cans);
            h.assertTrue(cans.has(io.github.rs0325.ashenfrontier.core.food.FoodProperties.STORAGE), "食品が保管台帳に登録される");

            respawned = killAndRespawn(h, level, person.player);
            var bag = level.getEntitiesOfClass(BelongingsEntity.class, box, b -> person.player.getUUID().equals(b.ownerId())).getFirst();
            // interact() 経由で回収
            var interactResult = bag.interact(respawned, InteractionHand.MAIN_HAND);
            h.assertTrue(interactResult == InteractionResult.CONSUME && bag.isRemoved(), "interact経由で遺留品を全回収できる");

            // 回収した食品をそのまま通常摂取できる（保管履歴が破損していない）
            ItemStack recovered = ItemStack.EMPTY;
            for (int i = 0; i < respawned.getInventory().getContainerSize(); i++) {
                var stack = respawned.getInventory().getItem(i);
                if (!stack.isEmpty()) {
                    recovered = stack;
                    respawned.setItemInHand(InteractionHand.MAIN_HAND, stack);
                    break;
                }
            }
            h.assertTrue(!recovered.isEmpty() && recovered.getCount() == 2, "回収した缶詰2個が手元にある");
            var newRuntime = AshenFrontierSurvival.ACTIVE.get(respawned);
            newRuntime.data.body.energy = 2_000_000;
            h.assertTrue(FoodUse.request(respawned, InteractionHand.MAIN_HAND, FoodUse.Action.START), "回収後の食品を使用開始できる");
            h.assertTrue(FoodUse.request(respawned, InteractionHand.MAIN_HAND, FoodUse.Action.FINISH), "回収後の食品を摂取完了できる");
            SurvivalGameTests.drain(h, newRuntime);
            h.assertTrue(respawned.getItemInHand(InteractionHand.MAIN_HAND).getCount() == 1, "食品1個が正常消費される");
        } finally {
            if (respawned != null) list.remove(respawned);
            SurvivalGameTests.time(level, originalTime);
            level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(oldKeep, level.getServer());
            SurvivalRuntime.INPUTS.remove(level);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "fainting128", timeoutTicks = 400)
    public static void corruptedLedgerPreservesRawNbtAndTeamLeaveRevokesAccess(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);

        // 1) 破損台帳は空台帳にフォールバックせず原文を保全する
        var broken = new CompoundTag();
        broken.putInt("format", 1);
        broken.putString("corrupt_marker", "keep_me");
        var loaded = BelongingsLedger.load(broken, level.registryAccess());
        h.assertTrue(loaded.isCorrupted(), "必須entries欠落の台帳を破損停止として扱う");
        loaded.register(UUID.randomUUID(), UUID.randomUUID(), "", "minecraft:overworld", pos, 10, 5);
        var resaved = loaded.save(new CompoundTag(), level.registryAccess());
        h.assertTrue("keep_me".equals(resaved.getString("corrupt_marker")), "破損台帳の原文が無言上書きされず保全される");

        // 2) チーム脱退後の元メンバーは脱退前の遺留品を回収できない
        var box = new AABB(pos).inflate(4);
        try (var owner = new SurvivalGameTests.Person(level, pos, "faint128_lvA");
             var exMate = new SurvivalGameTests.Person(level, pos, "faint128_lvB")) {
            var teams = TeamData.get(level.getServer());
            teams.ensurePersonalTeam(owner.player);
            teams.ensurePersonalTeam(exMate.player);
            teams.invite(owner.player.getUUID(), exMate.player.getUUID());
            h.assertTrue(teams.accept(exMate.player.getUUID()), "同チームへ参加する");

            var bag = AshenFrontierSurvival.BELONGINGS.get().create(level);
            UUID id = UUID.randomUUID();
            String teamId = teams.teamFor(owner.player.getUUID()).orElseThrow().id();
            bag.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            bag.initialize(id, owner.player.getUUID(), owner.player.getGameProfile().getName(), teamId,
                    level.getGameTime(), List.of(new ItemStack(Items.IRON_INGOT, 4)));
            level.addFreshEntity(bag);
            BelongingsLedger.get(level.getServer()).register(id, owner.player.getUUID(), teamId,
                    level.dimension().location().toString(), pos, level.getGameTime(), 4);

            // 元メンバーがチームから脱退
            teams.leave(exMate.player.getUUID(), exMate.player.getGameProfile().getName());
            h.assertTrue(bag.claim(exMate.player) == BelongingsEntity.ClaimResult.DENIED,
                    "チーム脱退後の元メンバーは回収拒否される");
            h.assertTrue(bag.claim(owner.player) == BelongingsEntity.ClaimResult.CLAIMED_ALL,
                    "本人は脱退後も回収できる");
        } finally {
            for (var e : level.getEntitiesOfClass(BelongingsEntity.class, box)) {
                if (e.isRemoved()) continue;
                e.discard();
            }
        }
        h.succeed();
    }
}
