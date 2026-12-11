package io.github.rs0325.ashenfrontier.survival;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.SoilContamination;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentProfile;
import io.github.rs0325.ashenfrontier.core.equipment.HandEquipment;
import io.github.rs0325.ashenfrontier.core.medical.InfectionContactEvent;
import io.github.rs0325.ashenfrontier.core.recipe.ProcessingCompletedEvent;
import io.github.rs0325.ashenfrontier.core.time.DayLengthHistory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@GameTestHolder(AshenFrontierSurvival.MOD_ID)
@PrefixGameTestTemplate(false)
public final class EquipmentSurvivalGameTests {
    private static Item item(String path) {
        var found = BuiltInRegistries.ITEM.get(AshenFrontierCore.id(path));
        if (found == Items.AIR) throw new IllegalStateException("装備アイテムが未登録です: " + path);
        return found;
    }

    private static ItemStack fresh(String path) {
        return new ItemStack(item(path));
    }

    private static double wearValue(ItemStack stack) {
        var wear = stack.get(ItemProperties.WEAR);
        return wear == null ? 0.0 : wear.value();
    }

    private static void equipVanilla(ServerPlayer player, EquipmentSlot slot, ItemStack stack) {
        ItemStack previous = player.getItemBySlot(slot).copy();
        player.setItemSlot(slot, stack);
        NeoForge.EVENT_BUS.post(new LivingEquipmentChangeEvent(player, slot, previous, stack));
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

    private static final class CustomInputs implements SurvivalRuntime.Inputs {
        final DayLengthHistory clock;
        double kelvin = 295.15;
        double wind = 0.5;
        double rain = 0.0;
        double dust = 0.0;
        boolean covered = true;
        boolean indoor = true;

        CustomInputs(long start) {
            this.clock = new DayLengthHistory(start, 24000);
        }

        @Override
        public Optional<DayLengthHistory> clock(ServerLevel level) {
            return Optional.of(clock);
        }

        @Override
        public Optional<SurvivalRuntime.Observation> sample(ServerLevel level, BlockPos pos, long from, long to, boolean submerged) {
            var interval = clock.intervals(from, to).getFirst();
            long end = Math.min(to, interval.endTick());
            return Optional.of(new SurvivalRuntime.Observation(
                    from, end, interval.ticksPerDay(),
                    new Physiology.Air(kelvin, 0.5, wind, 0.0, 101325.0, 21200.0, rain, covered, submerged),
                    new Exposure.Air(0.0, 420e-6, 21200.0, dust, indoor),
                    false, false
            ));
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "equipment_250", timeoutTicks = 400)
    public static void rightClickEquipSplitsSpanAndVanillaArmorGivesZeroProtection(GameTestHelper h) {
        var level = h.getLevel();
        long start = level.getGameTime();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        var inputs = new CustomInputs(start);
        inputs.kelvin = 263.15;
        inputs.wind = 5.0;
        inputs.covered = false;
        inputs.indoor = false;
        SurvivalRuntime.INPUTS.put(level, inputs);
        try (var person = new SurvivalGameTests.Person(level, pos, "equip250_span")) {
            // バニラ防具は装着しても全防護0
            equipVanilla(person.player, EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
            h.assertTrue(person.runtime.protection().equals(EquipmentProtection.NONE),
                    "バニラ防具はEquipmentProtectionが常にNONE");
            equipVanilla(person.player, EquipmentSlot.CHEST, ItemStack.EMPTY);

            // 未装備で200tick進行（まだworkしない）
            SurvivalGameTests.time(level, start + 200);

            // 実プレイ経路: 手持ち右クリックで work_jacket と protective_gloves を装着
            person.player.setItemInHand(InteractionHand.MAIN_HAND, fresh("work_jacket"));
            var jacketUse = person.player.getMainHandItem().use(level, person.player, InteractionHand.MAIN_HAND);
            h.assertTrue(jacketUse.getResult().consumesAction(), "work_jacketを右クリックで装着できる");
            h.assertTrue(person.player.getItemBySlot(EquipmentSlot.CHEST).is(item("work_jacket")), "CHESTにwork_jacketが装着される");
            // バニラtickの防具変更検知と同等のイベント発火
            NeoForge.EVENT_BUS.post(new LivingEquipmentChangeEvent(
                    person.player, EquipmentSlot.CHEST, ItemStack.EMPTY, person.player.getItemBySlot(EquipmentSlot.CHEST)));

            person.player.setItemInHand(InteractionHand.MAIN_HAND, fresh("protective_gloves"));
            var gloveUse = person.player.getMainHandItem().use(level, person.player, InteractionHand.MAIN_HAND);
            h.assertTrue(gloveUse.getResult().consumesAction(), "protective_glovesを右クリックでHANDSへ装着できる");
            h.assertTrue(HandEquipment.get(person.player).is(item("protective_gloves")), "HANDSにprotective_glovesが装着される");

            // 装着後さらに200tick進行してcaptureし、SPAN分割を確認
            SurvivalGameTests.time(level, start + 400);
            person.runtime.capture();

            var spans = person.runtime.data.frames.stream().filter(f -> f.kind == PhysiologyData.Kind.SPAN).toList();
            h.assertTrue(spans.size() >= 2, "装備変更tickでSPAN区間が分割される count=" + spans.size());
            h.assertTrue(spans.getFirst().protection.equals(EquipmentProtection.NONE),
                    "過去区間へ装備防護が遡及適用されない");
            h.assertTrue(spans.getLast().protection.extraThermalResistanceM2KW() > 0.06,
                    "変更後区間へ新装備防護が適用される");

            // 未評価SPANを含むPhysiologyDataの保存・復元でprotectionが保持される
            var saved = person.runtime.data.save();
            var restored = PhysiologyData.load(saved);
            var restoredSpans = restored.frames.stream().filter(f -> f.kind == PhysiologyData.Kind.SPAN).toList();
            h.assertTrue(restoredSpans.getLast().protection.equals(spans.getLast().protection),
                    "保存復元でSPANの装備防護が保持される");

            SurvivalGameTests.drain(h, person.runtime);
        } finally {
            SurvivalRuntime.INPUTS.remove(level);
            SurvivalGameTests.time(level, start);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "equipment_250", timeoutTicks = 400)
    public static void wearTriggersForMiningProcessingDistanceStormAndIndoorZero(GameTestHelper h) {
        var level = h.getLevel();
        long start = level.getGameTime();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        var inputs = new CustomInputs(start);
        SurvivalRuntime.INPUTS.put(level, inputs);
        boolean originalEffects = AshenFrontierSurvival.EFFECTS.get();
        try (var person = new SurvivalGameTests.Person(level, pos, "equip250_wear")) {
            equipVanilla(person.player, EquipmentSlot.HEAD, fresh("cloth_dust_mask"));
            equipVanilla(person.player, EquipmentSlot.CHEST, fresh("padded_work_coat"));
            equipVanilla(person.player, EquipmentSlot.LEGS, fresh("padded_trousers"));
            equipVanilla(person.player, EquipmentSlot.FEET, fresh("work_boots"));
            HandEquipment.set(person.player, fresh("protective_gloves"));

            // 1. 平常屋内生活120実秒（2400tick）では摩耗0
            long t = start + 2400;
            SurvivalGameTests.time(level, t);
            person.runtime.capture();
            SurvivalGameTests.drain(h, person.runtime);
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.HEAD)) == 0.0, "平常屋内でマスク摩耗0");
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.CHEST)) == 0.0, "平常屋内で上着摩耗0");
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.LEGS)) == 0.0, "平常屋内でズボン摩耗0");
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.FEET)) == 0.0, "平常屋内で靴摩耗0");
            h.assertTrue(wearValue(HandEquipment.get(person.player)) == 0.0, "平常屋内で手袋摩耗0");

            // 2. 発じん対象採掘: マスク+1、手袋+1
            AshenFrontierSurvival.blockMined(person.player, true, new SoilContamination(1e-4, 0, 0.05, 6.5, 100, 0));
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.HEAD)) == 1.0, "発じん採掘でマスク+1");
            h.assertTrue(wearValue(HandEquipment.get(person.player)) == 1.0, "採掘で手袋+1");

            // 3. 非発じん採掘: 手袋+1、マスクは増えない
            AshenFrontierSurvival.blockMined(person.player, false, null);
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.HEAD)) == 1.0, "非発じん採掘ではマスク摩耗しない");
            h.assertTrue(wearValue(HandEquipment.get(person.player)) == 2.0, "非発じん採掘でも手袋+1");

            // 4. 台石加工完了: 手袋+1
            NeoForge.EVENT_BUS.post(new ProcessingCompletedEvent(
                    person.player, AshenFrontierCore.id("knapping_surface"), AshenFrontierCore.id("fiberworking"), 1.0));
            h.assertTrue(wearValue(HandEquipment.get(person.player)) == 3.0, "台石加工完了で手袋+1");

            // 5. 水平移動250mで靴+1
            double x = person.player.getX();
            for (int step = 0; step < 50; step++) {
                t += 1;
                SurvivalGameTests.time(level, t);
                x += 5.0;
                person.player.setPos(x, person.player.getY(), person.player.getZ());
                person.runtime.capture();
            }
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.FEET)) == 1.0, "水平移動250mで靴+1");

            // 6. 高粉じん屋外暴風（180実秒 = 3600tick）: マスク+3（60sごと）、上着+1、ズボン+1（180sごと）
            inputs.covered = false;
            inputs.indoor = false;
            inputs.wind = 12.0;
            inputs.dust = 300e-9; // 0.25 * 300e-9 = 75e-9 > 45e-9
            t += 3600;
            SurvivalGameTests.time(level, t);
            person.runtime.capture();
            SurvivalGameTests.drain(h, person.runtime);
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.HEAD)) == 4.0, "高粉じん180sでマスク+3 (計4)");
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.CHEST)) == 1.0, "暴風屋外180sで上着+1");
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.LEGS)) == 1.0, "暴風屋外180sでズボン+1");

            // 7. physiologyEffects=false 時は環境過酷摩耗も停止
            AshenFrontierSurvival.EFFECTS.set(false);
            person.runtime.capture();
            t += 3600;
            SurvivalGameTests.time(level, t);
            person.runtime.capture();
            SurvivalGameTests.drain(h, person.runtime);
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.HEAD)) == 4.0, "physiologyEffects=false時は粉じん摩耗停止");
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.CHEST)) == 1.0, "physiologyEffects=false時は荒天摩耗停止");
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.LEGS)) == 1.0, "physiologyEffects=false時は荒天摩耗停止");
            AshenFrontierSurvival.EFFECTS.set(true);

            // 8. 摩耗75%で性能50%、100%で性能0%かつアイテム非消滅
            person.runtime.wearSlot(EquipmentProfile.Slot.HEAD, 44.0); // 4 -> 48 / 64 (75%)
            h.assertTrue(Math.abs(person.runtime.protection().dustReduction() - 0.20) < 1e-9,
                    "75%損耗で布マスク防じん軽減が0.40->0.20へ半減");
            person.runtime.wearSlot(EquipmentProfile.Slot.HEAD, 20.0); // 48 -> 64 / 64 (100%クランプ)
            h.assertTrue(person.runtime.protection().dustReduction() == 0.0, "100%破断で追加性能0%");
            h.assertTrue(person.player.getItemBySlot(EquipmentSlot.HEAD).is(item("cloth_dust_mask")),
                    "100%破断でもアイテムは消滅せず保持される");
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.HEAD)) == 64.0, "摩耗上限でクランプ");
        } finally {
            AshenFrontierSurvival.EFFECTS.set(originalEffects);
            SurvivalRuntime.INPUTS.remove(level);
            SurvivalGameTests.time(level, start);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "equipment_250", timeoutTicks = 400)
    public static void cutFallDamageAndInfectionBarriersWithGloveWear(GameTestHelper h) {
        var level = h.getLevel();
        long start = level.getGameTime();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        SurvivalRuntime.INPUTS.put(level, new CustomInputs(start));
        try (var person = new SurvivalGameTests.Person(level, pos, "equip250_combat")) {
            person.player.setGameMode(GameType.SURVIVAL);
            person.player.getAbilities().invulnerable = false;
            person.player.setInvulnerable(false);
            for (int t = 0; t < 65; t++) person.player.tick();

            equipVanilla(person.player, EquipmentSlot.CHEST, fresh("work_jacket"));
            equipVanilla(person.player, EquipmentSlot.FEET, fresh("work_boots"));
            HandEquipment.set(person.player, fresh("protective_gloves"));
            // η_cut = 0.18 + 0.08 + 0.06 = 0.32
            h.assertTrue(Math.abs(person.runtime.protection().cutReduction() - 0.32) < 1e-9, "合計裂傷軽減0.32");

            float hpBefore = person.player.getHealth();
            person.player.invulnerableTime = 0;
            h.assertTrue(person.player.hurt(level.damageSources().cactus(), 4.0f), "接触物理ダメージが成立する");
            float expectedAfterCut = (float) (4.0 * (1.0 - 0.32)); // 2.72
            float actualLost = hpBefore - person.player.getHealth();
            h.assertTrue(Math.abs(actualLost - expectedAfterCut) < 0.05f,
                    "接触物理ダメージがη_cutで軽減される expected=" + expectedAfterCut + " actual=" + actualLost);
            SurvivalGameTests.drain(h, person.runtime);
            h.assertTrue(Math.abs(person.runtime.data.body.injury - 5.0 * actualLost) < 0.25,
                    "負傷ΔIは軽減後ダメージを参照する injury=" + person.runtime.data.body.injury);
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.CHEST)) == 2.0, "強打(>=4HP)で上着+2");
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.FEET)) == 2.0, "強打(>=4HP)で靴+2");
            h.assertTrue(wearValue(HandEquipment.get(person.player)) == 2.0, "強打(>=4HP)で手袋+2");

            // 軽落下軽減: work_boots 20% (5.0 -> 4.0) かつ靴+1
            person.player.setHealth(20.0f);
            person.player.invulnerableTime = 0;
            person.player.hurt(level.damageSources().fall(), 5.0f);
            float fallLost = 20.0f - person.player.getHealth();
            h.assertTrue(Math.abs(fallLost - 4.0f) < 0.05f, "作業靴で落下5HPが4HPへ軽減 actual=" + fallLost);
            h.assertTrue(wearValue(person.player.getItemBySlot(EquipmentSlot.FEET)) == 3.0, "軽落下軽減発動で靴+1");

            // 汚染生肉の手接触: 保護手袋で手袋+1、かつ感染確率が素手(0.15)より大幅低減(0.015)
            h.assertTrue(InfectionContactEvent.contaminatedMeatContact(person.player, false, 0.0), "手接触感染イベント受理");
            h.assertTrue(wearValue(HandEquipment.get(person.player)) == 3.0, "汚染物手接触防護で手袋+1");

            // 多数試行で素手 vs 保護手袋の感染率差を確認（決定論的シード）
            int bareHits = 0, glovedHits = 0;
            for (int seed = 1; seed <= 200; seed++) {
                var bareState = new Infection.State(seed * 97L);
                if (Infection.expose(bareState, Infection.Type.ZOONOTIC, Infection.P0_ZOONOTIC_MEAT_BARE_HAND, 0.0)) bareHits++;
                var glovedState = new Infection.State(seed * 97L);
                if (Infection.expose(glovedState, Infection.Type.ZOONOTIC, Infection.P0_ZOONOTIC_MEAT_BARE_HAND,
                        person.runtime.protection().handContactReduction())) glovedHits++;
            }
            h.assertTrue(bareHits > glovedHits * 3 && bareHits >= 15,
                    "保護手袋で汚染肉手接触感染率が大幅低下 bare=" + bareHits + " gloved=" + glovedHits);
        } finally {
            SurvivalRuntime.INPUTS.remove(level);
            SurvivalGameTests.time(level, start);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "equipment_250", timeoutTicks = 400)
    public static void faintingStoresAllFiveSlotsInBelongingsAndRecovers(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        long start = level.getGameTime();
        var pos = h.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        SurvivalRuntime.INPUTS.put(level, new CustomInputs(start));
        var list = level.getServer().getPlayerList();
        boolean prevKeep = level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(false, level.getServer());
        ServerPlayer respawned = null;
        try (var person = new SurvivalGameTests.Person(level, pos, "equip250_faint")) {
            attachPlayer(level, person.player);
            person.player.setRespawnPosition(level.dimension(), pos, 0, true, false);
            equipVanilla(person.player, EquipmentSlot.HEAD, fresh("cloth_dust_mask"));
            equipVanilla(person.player, EquipmentSlot.CHEST, fresh("work_jacket"));
            equipVanilla(person.player, EquipmentSlot.LEGS, fresh("padded_trousers"));
            equipVanilla(person.player, EquipmentSlot.FEET, fresh("work_boots"));
            HandEquipment.set(person.player, fresh("protective_gloves"));

            person.player.hurt(level.damageSources().genericKill(), Float.MAX_VALUE);
            h.assertTrue(person.player.isDeadOrDying(), "気絶（死亡）する");
            respawned = list.respawn(person.player, false, Entity.RemovalReason.KILLED);
            respawned.connection.player = respawned;

            // リスポーン後は5部位すべて空
            h.assertTrue(respawned.getItemBySlot(EquipmentSlot.HEAD).isEmpty(), "復帰後HEADは空");
            h.assertTrue(respawned.getItemBySlot(EquipmentSlot.CHEST).isEmpty(), "復帰後CHESTは空");
            h.assertTrue(respawned.getItemBySlot(EquipmentSlot.LEGS).isEmpty(), "復帰後LEGSは空");
            h.assertTrue(respawned.getItemBySlot(EquipmentSlot.FEET).isEmpty(), "復帰後FEETは空");
            h.assertTrue(HandEquipment.get(respawned).isEmpty(), "復帰後HANDSは空");

            var found = level.getEntitiesOfClass(BelongingsEntity.class, new AABB(pos).inflate(4));
            h.assertTrue(found.size() == 1, "遺留品エンティティが1体生成される count=" + found.size());
            var belongings = found.getFirst();
            h.assertTrue(belongings.totalItemCount() == 5, "5部位すべてが一体格納される count=" + belongings.totalItemCount());

            // 実プレイ経路: 遺留品を右クリック回収
            var result = belongings.interact(respawned, InteractionHand.MAIN_HAND);
            h.assertTrue(result.consumesAction(), "右クリックで遺留品を回収できる");
            h.assertTrue(belongings.isRemoved(), "全回収後に遺留品は消滅する");
            for (String id : List.of("cloth_dust_mask", "work_jacket", "padded_trousers", "work_boots", "protective_gloves")) {
                boolean has = false;
                for (int i = 0; i < respawned.getInventory().getContainerSize(); i++) {
                    if (respawned.getInventory().getItem(i).is(item(id))) { has = true; break; }
                }
                h.assertTrue(has, "回収後に装備を所持している: " + id);
            }
        } finally {
            if (respawned != null) {
                NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent(respawned));
                list.remove(respawned);
            }
            level.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(prevKeep, level.getServer());
            SurvivalRuntime.INPUTS.remove(level);
            SurvivalGameTests.time(level, start);
        }
        h.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "equipment_250", timeoutTicks = 400)
    public static void handsRadioactiveGlovesDetectedByRadiationFieldAndClearedOnUnequip(GameTestHelper h) throws Exception {
        try (var fixture = new io.github.rs0325.ashenfrontier.climate.EnvironmentConnectionGameTests.Fixture(h)) {
            var level = fixture.level;
            var pos = fixture.pos;
            ExposureGameTests.flatFloor(level, pos);
            try (var person = new SurvivalGameTests.Person(level, pos, "equip250_rad")) {
                long now = level.getGameTime();
                // 放射性付着物を持つ手袋をHANDSへ装着 + カートリッジ式マスクをHEADへ装着
                ItemStack hotGloves = fresh("protective_gloves");
                hotGloves.set(ItemProperties.RADIOACTIVITY, new ItemProperties.Radioactivity("ashen_frontier:cs137", 1.0e6, now));
                HandEquipment.set(person.player, hotGloves);
                equipVanilla(person.player, EquipmentSlot.HEAD, fresh("cartridge_respirator"));

                try (var point = ExposureGameTests.measured(person)) {
                    double expected = 9.27e-14 / 3600.0 * 1.0e6 / 0.25;
                    double actual = point.rates.isEmpty() ? -1.0 : point.rates.getFirst().lower();
                    h.assertTrue(point.done && point.known && point.rates.size() == 1
                                    && Math.abs(actual - expected) < expected * 1e-12,
                            "HANDSの放射性付着物がRadiationFieldで検出され、マスク併用でも外部ガンマ線0%非軽減 done="
                                    + point.done + " known=" + point.known + " rates=" + point.rates.size()
                                    + " actual=" + actual + " expected=" + expected);

                    // HANDSを外すとExposureSourcesが即座に既存PointのvalidUntilを閉じる
                    long unequipTick = now + 20;
                    SurvivalGameTests.time(level, unequipTick);
                    HandEquipment.clear(person.player);
                    h.assertTrue(point.validUntil() <= unequipTick,
                            "HANDS取り外しでExposureSourcesが既存線源観測を閉じる validUntil=" + point.validUntil());
                }

                // 取り外し後の再観測では線源が消えている
                try (var cleared = ExposureGameTests.measured(person)) {
                    h.assertTrue(cleared.done && cleared.known && cleared.rates.isEmpty(),
                            "HANDS取り外し後は携帯線源が0になる");
                }
            }
        }
        h.succeed();
    }
}
