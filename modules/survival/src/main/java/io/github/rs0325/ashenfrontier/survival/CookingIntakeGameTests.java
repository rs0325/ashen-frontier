package io.github.rs0325.ashenfrontier.survival;

import io.github.rs0325.ashenfrontier.climate.EnvironmentConnectionGameTests;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentRetention;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import io.github.rs0325.ashenfrontier.core.food.FoodEvidence;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodUse;
import io.github.rs0325.ashenfrontier.core.food.IntakeRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/** #112 の6料理・未調理品と #125/#126 摂取・生理・経口曝露・実設備取出連携の統合 GameTest。 */
@GameTestHolder(AshenFrontierSurvival.MOD_ID)
@PrefixGameTestTemplate(false)
public final class CookingIntakeGameTests {
    private static final InteractionHand HAND = InteractionHand.MAIN_HAND;
    private CookingIntakeGameTests() {}

    private static void check(GameTestHelper h, boolean condition, String message) {
        if (!condition) h.fail(message);
    }

    private static ItemStack dish(String id, int count, long now, double rotSeconds) {
        var item = BuiltInRegistries.ITEM.get(AshenFrontierCore.id(id));
        var origin = new FoodOrigin("earth_002", "cooking112", "shelter_food_soil", UUID.randomUUID(), FoodOrigin.State.CONFIRMED);
        var stack = new ItemStack(item, count);
        stack.set(FoodProperties.ORIGIN, origin);
        stack.set(FoodProperties.EVIDENCE, new FoodEvidence(origin, "ashen_frontier:" + id, id, true, "cooking112", 1));
        stack.set(ItemProperties.ROT, new ItemProperties.Rot(now, now, rotSeconds));
        return stack;
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "intake112_cooking", timeoutTicks = 400)
    public static void cookedAndDriedDishesCommitOnceWithExposureAndRejectRawOrSpoiled(GameTestHelper h) {
        var level = h.getLevel();
        SurvivalRuntime.INPUTS.put(level, new SurvivalGameTests.Inputs(level.getGameTime()));
        try (var person = new SurvivalGameTests.Person(level, h.absolutePos(new BlockPos(0, 2, 0)), "cook112")) {
            long now = level.getGameTime();
            person.runtime.data.body.energy = 5_000_000.0;
            person.runtime.data.body.water = 40.0;
            person.runtime.data.body.protein = 0.0;
            person.runtime.data.body.fat = 0.0;

            // 1. 未調理収穫物と grain_meal は消費前に拒否（raw_food）
            for (String raw : new String[]{"barley_grain", "soybean", "leafy_greens", "oyster_mushroom", "grain_meal"}) {
                var rawStack = dish(raw, 2, now, 0.0);
                person.player.setItemInHand(HAND, rawStack);
                var res = IntakeService.check(person.player, rawStack, false);
                check(h, res.status() == IntakeRules.Status.INELIGIBLE && res.reason().equals("raw_food"), "未調理拒否: " + raw);
                check(h, !FoodUse.request(person.player, HAND, FoodUse.Action.START), "未調理START拒否: " + raw);
                check(h, person.player.getItemInHand(HAND).getCount() == 2, "未調理は未消費: " + raw);
            }

            // 2. 穀物粥を1回確定摂取し、二重FINISHが再付与しないこと・バニラ満腹度と二重付与されないこと
            var staple = dish("cooked_staple", 2, now, 0.0);
            person.player.setItemInHand(HAND, staple);
            var op = FoodUse.begin(person.player, HAND);
            check(h, op.isPresent(), "穀物粥START");
            check(h, FoodUse.request(person.player, HAND, op.getAsLong(), FoodUse.Action.FINISH).accepted(), "穀物粥FINISH");
            check(h, !FoodUse.request(person.player, HAND, op.getAsLong(), FoodUse.Action.FINISH).accepted(), "同一操作の二重FINISHは拒否");
            check(h, person.player.getItemInHand(HAND).getCount() == 1, "1個のみ消費");
            SurvivalGameTests.drain(h, person.runtime);
            check(h, Math.abs(person.runtime.data.body.energy - 8_500_000.0) < 1e-3, "穀物粥3.5MJ反映");
            check(h, Math.abs(person.runtime.data.body.water - 40.400) < 1e-6, "穀物粥の食中水0.4kg反映");
            check(h, person.player.getFoodData().getFoodLevel() == (int) Math.clamp(Math.round(person.runtime.data.body.energy / 1_000_000.0), 0, 20),
                    "満腹度は生理エネルギー写像のみ: food=" + person.player.getFoodData().getFoodLevel());

            // 3. 煮大豆・野菜汁・乾燥きのこ（微量鉛汚染付き）を摂取し、経口曝露も同時適用
            var soy = dish("cooked_soy", 1, now, 0.0);
            person.player.setItemInHand(HAND, soy);
            var opSoy = FoodUse.begin(person.player, HAND);
            check(h, opSoy.isPresent() && FoodUse.request(person.player, HAND, opSoy.getAsLong(), FoodUse.Action.FINISH).accepted(), "煮大豆摂取");
            SurvivalGameTests.drain(h, person.runtime);
            check(h, Math.abs(person.runtime.data.body.protein - 0.060) < 1e-6, "蛋白0.025+0.035=0.060kg");

            person.runtime.data.body.vitaminC = 12345;
            person.runtime.data.body.vitaminFat = 23456;
            var soup = dish("vegetable_soup", 1, now, 0.0);
            person.player.setItemInHand(HAND, soup);
            var opSoup = FoodUse.begin(person.player, HAND);
            check(h, opSoup.isPresent() && FoodUse.request(person.player, HAND, opSoup.getAsLong(), FoodUse.Action.FINISH).accepted(), "野菜汁摂取");
            SurvivalGameTests.drain(h, person.runtime);
            check(h, person.runtime.data.body.vitaminC == 0 && person.runtime.data.body.vitaminFat == 0, "Cと脂溶性ビタミン充足");

            var driedMushroom = dish("dried_mushrooms", 1, now, 0.0);
            driedMushroom.set(ItemProperties.CONTAMINATION, new ItemProperties.Contamination(Map.of("lead", 1.0e-7)));
            person.player.setItemInHand(HAND, driedMushroom);
            double leadBefore = person.runtime.data.exposure.oralLead;
            var opDry = FoodUse.begin(person.player, HAND);
            check(h, opDry.isPresent() && FoodUse.request(person.player, HAND, opDry.getAsLong(), FoodUse.Action.FINISH).accepted(), "乾燥きのこ摂取");
            SurvivalGameTests.drain(h, person.runtime);
            check(h, Math.abs((person.runtime.data.exposure.oralLead - leadBefore) - 0.04 * 1.0e-7) < 1e-18,
                    "経口曝露(鉛質量)が同時反映");

            // 4. 腐敗超過品(cooked_staple 20日以上)と汚染超過品(dried_vegetables 鉛超過)は消費前に拒否
            var spoiled = dish("cooked_staple", 1, now, 20 * 86400.0);
            person.player.setItemInHand(HAND, spoiled);
            check(h, !FoodUse.request(person.player, HAND, FoodUse.Action.START), "腐敗超過はSTART拒否");
            check(h, person.player.getItemInHand(HAND).getCount() == 1, "腐敗超過は未消費");

            var tainted = dish("dried_vegetables", 1, now, 0.0);
            tainted.set(ItemProperties.CONTAMINATION, new ItemProperties.Contamination(Map.of("lead", 5.0e-7)));
            person.player.setItemInHand(HAND, tainted);
            check(h, !FoodUse.request(person.player, HAND, FoodUse.Action.START), "汚染超過はSTART拒否");
            check(h, person.player.getItemInHand(HAND).getCount() == 1, "汚染超過は未消費");

            h.succeed();
        } finally {
            SurvivalRuntime.INPUTS.remove(level);
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID, batch = "intake112_station_32tick", timeoutTicks = 400)
    public static void stationWithdrawObservesStorageFor32TickIntakeAndCs137Exposure(GameTestHelper h) throws Exception {
        try (var fixture = new EnvironmentConnectionGameTests.Fixture(h)) {
            var level = fixture.level;
            try (var person = new SurvivalGameTests.Person(level, fixture.pos, "station112")) {
                long now = level.getGameTime();
                person.runtime.data.body.energy = 5_000_000.0;
                person.runtime.data.body.water = 40.0;

                // 1. 実台石へ確認済み料理を投入し、未登録古い ROT 食品の投入は拒否されることを確認
                var surfacePos = fixture.pos.east();
                var surfaceState = BuiltInRegistries.BLOCK.get(AshenFrontierCore.id("knapping_surface")).defaultBlockState();
                level.setBlock(surfacePos, surfaceState, 3);
                var upHit = new BlockHitResult(Vec3.atCenterOf(surfacePos), Direction.UP, surfacePos, false);
                var northHit = new BlockHitResult(Vec3.atCenterOf(surfacePos), Direction.NORTH, surfacePos, false);
                if (now > 0) {
                    var staleRaw = dish("cooked_staple", 1, Math.max(0, now - 100), 0.0);
                    person.player.setItemInHand(HAND, staleRaw);
                    surfaceState.useItemOn(person.player.getItemInHand(HAND), level, person.player, HAND, upHit);
                    check(h, person.player.getItemInHand(HAND).getCount() == 1, "未登録古いROT食品は設備投入を拒否");
                }

                // 2. 現在時刻で確定済みの料理を台石へ投入 → Shift側面回収で取り出すと FoodProperties.STORAGE が付く
                var freshStaple = dish("cooked_staple", 1, now, 0.0);
                person.player.setItemInHand(HAND, freshStaple);
                person.player.setShiftKeyDown(false);
                surfaceState.useItemOn(person.player.getItemInHand(HAND), level, person.player, HAND, upHit);
                check(h, person.player.getItemInHand(HAND).isEmpty(), "台石へ投入");

                person.player.setShiftKeyDown(true);
                surfaceState.useWithoutItem(level, person.player, northHit);
                person.player.setShiftKeyDown(false);
                ItemStack withdrawn = ItemStack.EMPTY;
                for (var s : person.player.getInventory().items) {
                    if (s.is(BuiltInRegistries.ITEM.get(AshenFrontierCore.id("cooked_staple")))) { withdrawn = s; break; }
                }
                check(h, !withdrawn.isEmpty() && withdrawn.has(FoodProperties.STORAGE), "設備取出でFoodProperties.STORAGEが付与される");

                // 3. 32 tick 経過させて実 C01/C06 + FoodStorageService 連携で実際に摂取完了できること（問題1回帰）
                person.player.setItemInHand(HAND, withdrawn);
                var op = FoodUse.begin(person.player, HAND);
                check(h, op.isPresent(), "取出食品START");
                SurvivalGameTests.time(level, now + 32);
                FoodStorageService.player(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(person.player));
                fixture.ready(h, now, now + 32);
                FoodUse.request(person.player, HAND, op.getAsLong(), FoodUse.Action.FINISH);
                for (int i = 0; i < 32 && !person.player.getItemInHand(HAND).isEmpty(); i++) {
                    FoodStorageData.get(level).work();
                    IntakeService.retry();
                }
                check(h, person.player.getItemInHand(HAND).isEmpty(), "32 tick後に取出食品が実摂取できる");
                SurvivalGameTests.drain(h, person.runtime);
                check(h, person.runtime.data.body.energy >= 8_400_000.0, "32 tick実摂取で3.5MJ反映");

                // 4. 乾燥きのこでの Cs-137 経口曝露テスト（日長履歴あり）
                long now2 = level.getGameTime();
                var radioMushroom = dish("dried_mushrooms", 1, now2, 0.0);
                radioMushroom.set(ItemProperties.RADIOACTIVITY, new ItemProperties.Radioactivity("ashen_frontier:cs137", 1.0, now2));
                person.player.setItemInHand(HAND, radioMushroom);
                var opRadio = FoodUse.begin(person.player, HAND);
                check(h, opRadio.isPresent() && FoodUse.request(person.player, HAND, opRadio.getAsLong(), FoodUse.Action.FINISH).accepted(),
                        "Cs-137付き乾燥きのこ摂取");
                SurvivalGameTests.drain(h, person.runtime);
                var nuclear = person.runtime.data.exposure.nuclearIntakes.get("ashen_frontier:cs137");
                check(h, nuclear != null && nuclear.oralLower() >= 0.99 && nuclear.oralUpper() >= 1.09,
                        "Cs-137経口曝露の上下端が同時反映");
                h.succeed();
            }
        }
    }
}
