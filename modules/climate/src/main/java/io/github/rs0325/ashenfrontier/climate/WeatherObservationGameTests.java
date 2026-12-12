package io.github.rs0325.ashenfrontier.climate;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import io.github.rs0325.ashenfrontier.climate.room.RoomAir;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.MaterialData;
import io.github.rs0325.ashenfrontier.core.catalog.CoreCreativeTab;
import io.github.rs0325.ashenfrontier.core.research.ResearchProgress;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import io.github.rs0325.ashenfrontier.core.time.DayLengthHistory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder(AshenFrontierClimate.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WeatherObservationGameTests {
    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID)
    public static void instrumentsMetadataAndCodecRoundTrip(GameTestHelper helper) {
        var level = helper.getLevel();
        ItemStack vane = new ItemStack(ClimateContent.WIND_VANE_ITEM.get());
        ItemStack gauge = new ItemStack(ClimateContent.RAIN_GAUGE_ITEM.get());

        var vaneMat = MaterialData.get(vane.getItem()).orElseThrow();
        var gaugeMat = MaterialData.get(gauge.getItem()).orElseThrow();
        helper.assertTrue(Math.abs(vaneMat.massKg() - 1.2) < 1e-6, "wind_vane 質量 1.2 kg");
        helper.assertTrue(Math.abs(gaugeMat.massKg() - 3.1) < 1e-6, "rain_gauge 質量 3.1 kg");

        var params = new CreativeModeTab.ItemDisplayParameters(FeatureFlags.VANILLA_SET, true, level.registryAccess());
        var tab = CoreCreativeTab.FUNCTIONAL_BLOCKS.get();
        tab.buildContents(params);
        helper.assertTrue(tab.getDisplayItems().stream().anyMatch(s -> ItemStack.isSameItem(s, vane)),
                "wind_vane が functional_blocks タブに含まれる");
        helper.assertTrue(tab.getDisplayItems().stream().anyMatch(s -> ItemStack.isSameItem(s, gauge)),
                "rain_gauge が functional_blocks タブに含まれる");

        // WeatherMemoUpdate STREAM_CODEC 往復
        var memo = new WeatherMemoUpdate(true, 1200L, 14, 315, 2, true, 600L, 1200L, 2.5, true, WeatherEvent.ACID_RAIN.bit());
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess(), net.neoforged.neoforge.network.connection.ConnectionType.NEOFORGE);
        WeatherMemoUpdate.CODEC.encode(buf, memo);
        var decodedMemo = WeatherMemoUpdate.CODEC.decode(buf);
        helper.assertTrue(memo.equals(decodedMemo), "WeatherMemoUpdate 往復一致");

        // ClimateClockSyncPayload STREAM_CODEC 往復
        var clockPayload = new ClimateClockSyncPayload(List.of(
                new DayLengthHistory.Change(0L, 24000L),
                new DayLengthHistory.Change(5000L, 12000L)));
        var buf2 = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess(), net.neoforged.neoforge.network.connection.ConnectionType.NEOFORGE);
        ClimateClockSyncPayload.CODEC.encode(buf2, clockPayload);
        var decodedClock = ClimateClockSyncPayload.CODEC.decode(buf2);
        helper.assertTrue(clockPayload.equals(decodedClock), "ClimateClockSyncPayload 往復一致");

        // WeatherClientState 双線形補間と未受信セル空応答
        WeatherClientState.clear();
        var dim = net.minecraft.resources.ResourceLocation.parse("minecraft:overworld");
        helper.assertTrue(WeatherClientState.sample(dim, 0, 0).isEmpty(), "未受信セルは空");
        var s0 = new WeatherState(0, 0, 5, 2.0, 0.0, 0.2, 0.0, 0.0, 0, 0, 0, 0);
        var s1 = new WeatherState(0, 0, 5, 6.0, 0.0, 0.8, 0.0, 0.0, 0, 0, WeatherEvent.FOG.bit(), 0.5);
        WeatherClientState.accept(new WeatherCellsPayload(
                dim, new io.github.rs0325.ashenfrontier.world.MapVersion("earth_003", 1, "test"),
                100L, new WeatherSettings(0, 600, 0x1FF, true),
                List.of(new WeatherCellsPayload.Cell(32 * 64 + 32, s0), new WeatherCellsPayload.Cell(32 * 64 + 33, s1))));
        var mid = WeatherClientState.sample(dim, 512.0, 256.0).orElseThrow();
        helper.assertTrue(Math.abs(mid.windXMps() - 4.0) < 1e-6, "風速の双線形補間");
        helper.assertTrue(Math.abs(mid.cloudFraction() - 0.5) < 1e-6, "雲量の双線形補間");
        helper.assertTrue((mid.events() & WeatherEvent.FOG.bit()) != 0, "イベントビット合成");
        WeatherClientState.clear();

        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID)
    public static void windVaneAndRainGaugeOutdoorIndoorAndReset(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "obs-tester"));
        player.setGameMode(GameType.SURVIVAL);

        BlockPos vanePos = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos gaugePos = helper.absolutePos(new BlockPos(4, 2, 2));
        level.setBlockAndUpdate(vanePos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(gaugePos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(vanePos, ClimateContent.WIND_VANE.get().defaultBlockState());
        level.setBlockAndUpdate(gaugePos, ClimateContent.RAIN_GAUGE.get().defaultBlockState());

        // C06保持登録が増えないことを確認
        int retentionBefore = RoomAir.get(level).retentionUsage().registeredPositions();

        // 屋根を置いた屋内状態では観測を拒否する（研究報告もされない）
        level.setBlockAndUpdate(vanePos.above(2), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(gaugePos.above(2), Blocks.STONE.defaultBlockState());
        rightClickBlock(player, vanePos, false);
        rightClickBlock(player, gaugePos, false);
        var memo = player.getData(ClimateContent.WEATHER_MEMO);
        helper.assertTrue(!memo.hasWind, "遮蔽下では風向計が記録されない");
        helper.assertTrue(!memo.hasRain, "遮蔽下では雨量計が記録されない");

        // 屋根を外して露天にする
        level.setBlockAndUpdate(vanePos.above(2), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(gaugePos.above(2), Blocks.AIR.defaultBlockState());

        // 簡易雨量計の fromTick が自動初期化されていること
        var gaugeEntity = (RainGaugeEntity) level.getBlockEntity(gaugePos);
        helper.assertTrue(gaugeEntity != null && gaugeEntity.fromTick() >= 0L, "RainGaugeEntity.fromTick が初期化済み");

        // 固定マップOverworldなら実観測・メモ保存・研究条件報告が動作する
        if (ClimateQuery.mapVersion(level).isPresent()) {
            rightClickBlock(player, vanePos, false);
            helper.assertTrue(memo.hasWind, "屋外右クリックで風向メモが記録される");

            rightClickBlock(player, gaugePos, false);
            helper.assertTrue(memo.hasRain, "露天右クリックで雨量メモが記録される");

            var team = TeamData.get(server).teamFor(player.getUUID()).orElseThrow();
            var conds = ResearchProgress.get(server).conditions(team.id());
            helper.assertTrue(conds.contains("ashen_frontier:weather_observation/wind_vane"), "wind_vane 研究条件が報告される");
            helper.assertTrue(conds.contains("ashen_frontier:weather_observation/rain_gauge"), "rain_gauge 研究条件が報告される");
        }

        // Shift+右クリックでリセット動作
        gaugeEntity.setFromTick(0L);
        rightClickBlock(player, gaugePos, true);
        helper.assertTrue(gaugeEntity.fromTick() == level.getGameTime(), "Shift+右クリックで fromTick がリセットされる");

        int retentionAfter = RoomAir.get(level).retentionUsage().registeredPositions();
        helper.assertTrue(retentionAfter == retentionBefore, "観測器はC06保持登録を増やさない");
        helper.succeed();
    }

    private static void rightClickBlock(ServerPlayer player, BlockPos pos, boolean shift) {
        player.setShiftKeyDown(shift);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        var state = player.serverLevel().getBlockState(pos);
        var itemRes = state.useItemOn(player.getMainHandItem(), player.serverLevel(), player, InteractionHand.MAIN_HAND, hit);
        if (itemRes == net.minecraft.world.ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION) {
            state.useWithoutItem(player.serverLevel(), player, hit);
        }
        player.setShiftKeyDown(false);
    }
}
