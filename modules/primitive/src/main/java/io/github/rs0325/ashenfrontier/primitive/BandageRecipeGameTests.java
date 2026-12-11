package io.github.rs0325.ashenfrontier.primitive;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

@GameTestHolder(AshenFrontierPrimitive.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BandageRecipeGameTests {
    private static void useTable(KnappingSurfaceEntity table, ServerPlayer player, ItemStack item, boolean shift, Direction face) {
        player.setItemInHand(InteractionHand.MAIN_HAND, item);
        player.setShiftKeyDown(shift);
        table.interact(player, InteractionHand.MAIN_HAND, face);
        player.setShiftKeyDown(false);
    }

    private static void useHearth(ThermalStationEntity hearth, ServerPlayer player, ItemStack item, boolean shift, Direction face) {
        player.setItemInHand(InteractionHand.MAIN_HAND, item);
        player.setShiftKeyDown(shift);
        hearth.interact(player, InteractionHand.MAIN_HAND, face);
        player.setShiftKeyDown(false);
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierPrimitive.MOD_ID, batch = "bandage_recipes", timeoutTicks = 400)
    public static void knappingAndHearthBandageRecipesExecuteWithoutResearch(GameTestHelper h) {
        var level = h.getLevel();
        long original = level.getGameTime();
        var data = level.getServer().getWorldData().overworldData();
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "bandage_crafter"));
        level.addNewPlayer(player);
        var tablePos = h.absolutePos(new BlockPos(2, 2, 2));
        var hearthPos = h.absolutePos(new BlockPos(6, 2, 2));

        Consumer<EnvironmentQuery> envProvider = event -> {
            if (event.level() == level && event.position().equals(hearthPos)) {
                event.provide(List.of(new EnvironmentSample(event.startTick(), event.endTick(), 24000,
                        293.15, 101325, 0.5, 0, 0, Optional.empty(), true, true)));
            }
        };
        NeoForge.EVENT_BUS.addListener(envProvider);
        try {
            // 1. 台石裁断: 前提研究なしで fiber_cloth + stone_flake -> bandage x4 + tinder x4（摩耗1）
            level.setBlockAndUpdate(tablePos, PrimitiveContent.SURFACE.get().defaultBlockState());
            var table = (KnappingSurfaceEntity) level.getBlockEntity(tablePos);
            player.setPos(tablePos.getX() + 0.5, tablePos.getY(), tablePos.getZ() + 0.5);

            useTable(table, player, new ItemStack(PrimitiveContent.item("stone_flake")), false, Direction.UP);
            useTable(table, player, new ItemStack(PrimitiveContent.item("fiber_cloth")), false, Direction.UP);
            boolean selectedCut = false;
            for (int i = 0; i < 40; i++) {
                if (table.saveWithoutMetadata(player.registryAccess()).getString("selected")
                        .equals(AshenFrontierCore.id("primitive/bandage_fiber_cloth").toString())) {
                    selectedCut = true;
                    break;
                }
                useTable(table, player, ItemStack.EMPTY, true, Direction.UP);
            }
            h.assertTrue(selectedCut, "台石でbandage_fiber_clothを選択できる");
            useTable(table, player, ItemStack.EMPTY, false, Direction.UP);
            h.assertTrue(table.station().active(), "研究なしで包帯裁断を開始できる");
            data.setGameTime(original + 320); // 16実秒 (> 15秒)
            table.work();
            h.assertTrue(table.station().output(0).is(RelicContent.item("bandage")) && table.station().output(0).getCount() == 4,
                    "bandage 4個が出力される");
            h.assertTrue(table.station().output(1).is(PrimitiveContent.item("tinder")) && table.station().output(1).getCount() == 4,
                    "端材 tinder 4個が出力される");
            h.assertTrue(table.station().tool().get(ItemProperties.WEAR).value() == 1, "stone_flakeの摩耗が1増える");

            // 2. 炉上煮沸消毒: 前提研究なしで clean_water 0.5 kg + fiber_cloth -> bandage x4（60実秒）
            long hearthStart = original + 400;
            data.setGameTime(hearthStart);
            level.setBlockAndUpdate(hearthPos, PrimitiveContent.HEARTH.get().defaultBlockState());
            var hearth = (ThermalStationEntity) level.getBlockEntity(hearthPos);
            player.setPos(hearthPos.getX() + 0.5, hearthPos.getY(), hearthPos.getZ() + 0.5);

            var cleanPot = new ItemStack(PrimitiveContent.item("ceramic_pot"));
            cleanPot.set(RelicProperties.CONTENT_MASS, 1.0);
            cleanPot.set(NatureProperties.QUALITY, AshenFrontierCore.id("clean_water"));
            useHearth(hearth, player, cleanPot, false, Direction.UP);
            useHearth(hearth, player, new ItemStack(PrimitiveContent.item("fiber_cloth")), false, Direction.UP);
            boolean selectedBoil = false;
            for (int i = 0; i < 20; i++) {
                if (hearth.saveWithoutMetadata(player.registryAccess()).getString("selected")
                        .equals(AshenFrontierCore.id("primitive/boil_bandage_fiber").toString())) {
                    selectedBoil = true;
                    break;
                }
                useHearth(hearth, player, ItemStack.EMPTY, true, Direction.UP);
            }
            h.assertTrue(selectedBoil, "炉でboil_bandage_fiberを選択できる");

            var tag = hearth.saveWithFullMetadata(player.registryAccess());
            tag.putBoolean("lit", true);
            tag.putDouble("fuel_j", 64_000_000);
            tag.putDouble("heating_value", 16_000_000);
            tag.putDouble("temperature_k", 1000);
            tag.putDouble("water_temperature_k", 373.15);
            tag.putLong("last_tick", hearthStart);
            tag.putString("fuel_profile", AshenFrontierCore.id("dry_wood").toString());
            level.removeBlockEntity(hearthPos);
            hearth = (ThermalStationEntity) BlockEntity.loadStatic(hearthPos, hearth.getBlockState(), tag, player.registryAccess());
            level.setBlockEntity(hearth);

            useHearth(hearth, player, ItemStack.EMPTY, false, Direction.UP);
            h.assertTrue(hearth.station().active(), "研究なしで包帯煮沸を開始できる");
            data.setGameTime(hearthStart + 1300); // 65実秒 (> 60秒)
            hearth.work();
            h.assertTrue(hearth.station().output(0).is(RelicContent.item("bandage")) && hearth.station().output(0).getCount() == 4,
                    "炉上煮沸でbandage 4個が出力される");
            h.assertTrue(Math.abs(hearth.waterTank().contents().massKg() - 0.5) < 1e-6, "clean_water 0.5 kgが消費される");

            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(envProvider);
            level.removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
            data.setGameTime(original);
        }
    }
}
