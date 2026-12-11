package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.climate.room.RoomAir;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/**
 * Issue #252: 実EnvironmentProviderから露天時の屋外水平風ベクトルが供給され、
 * 屋内(RoomAir.Status.INDOOR)で0.0 m/sへ遮蔽されること、および実windmillブロックとの接続を検証する。
 */
@GameTestHolder(AshenFrontierClimate.MOD_ID)
@PrefixGameTestTemplate(false)
public final class WindEnvironmentGameTests {
    private static List<EnvironmentSample> queryReady(ServerLevel level, BlockPos pos, long from, long to) {
        for (int n = 0; n < 20000; n++) {
            var res = EnvironmentQuery.query(level, pos, from, to);
            if (res.values().isPresent()) return res.values().get();
            EnvironmentProvider.get(level).work(Long.MAX_VALUE, 8192);
            RoomAir.get(level).work();
        }
        throw new IllegalStateException("実EnvironmentProviderが応答しません pos=" + pos);
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, timeoutTicks = 400, batch = "wind_252")
    public static void environmentProviderSuppliesOutdoorWindAndZerosIndoorWindAndDrivesWindmill(GameTestHelper h) throws Exception {
        try (var f = new EnvironmentConnectionGameTests.Fixture(h)) {
            BlockPos outdoorPos = f.pos.above(6);
            int maxY = f.level.getMaxBuildHeight();
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -4; dz <= 2; dz++) {
                    int topY = (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) ? maxY - 1 : outdoorPos.getY() + 6;
                    for (int y = outdoorPos.getY() - 2; y <= topY; y++) {
                        f.level.setBlock(new BlockPos(outdoorPos.getX() + dx, y, outdoorPos.getZ() + dz),
                                Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }

            // 1. 屋内（Fixtureの石室内部 f.pos）は RoomAir.Status.INDOOR で水平風ベクトルが (0, 0) になること
            var indoorSamples = f.ready(h, 0, 0);
            var indoor = indoorSamples.getFirst();
            h.assertTrue(indoor.covered(), "石室内部はcoveredであること");
            h.assertTrue(indoor.windXMps() == 0.0 && indoor.windZMps() == 0.0,
                    "既知屋内では水平風ベクトルが(0.0, 0.0)になること");

            // 2. 屋上の露天位置では実気象セルの水平風ベクトルがそのまま EnvironmentSample に反映されること
            var outdoor = queryReady(f.level, outdoorPos, 0, 0).getFirst();
            h.assertTrue(!outdoor.covered(), "屋上位置は露天(!covered)であること");

            var replay = WeatherQuery.begin(f.level, outdoorPos.above(), 0, 0).orElseThrow();
            var expectedState = WeatherReplay.spatial(replay.frame, outdoorPos.getX(), outdoorPos.getZ());
            h.assertTrue(Math.abs(outdoor.windXMps() - expectedState.windXMps()) < 1e-9
                            && Math.abs(outdoor.windZMps() - expectedState.windZMps()) < 1e-9,
                    "露天時は気象セルの水平風ベクトル(windXMps, windZMps)がそのまま供給されること");

            // 3. 実 windmill ブロックを屋内・露天に設置して実 EnvironmentProvider 経由で評価できること
            var windmillBlock = BuiltInRegistries.BLOCK.get(AshenFrontierCore.id("windmill"));
            h.assertTrue(windmillBlock != Blocks.AIR, "windmillブロックが登録されていること");

            // 屋内設置時は covered により OBSTRUCTED 停止
            f.level.setBlock(f.pos, windmillBlock.defaultBlockState(), 3);
            var indoorMill = f.level.getBlockEntity(f.pos);
            indoorMill.getClass().getMethod("evaluateNow", ServerLevel.class).invoke(indoorMill, f.level);
            String indoorStatus = indoorMill.getClass().getMethod("status").invoke(indoorMill).toString();
            h.assertTrue("OBSTRUCTED".equals(indoorStatus), "屋内設置の風車はOBSTRUCTED停止すること: " + indoorStatus);

            // 露天設置時は OBSTRUCTED にならず実風速を受け取ること
            f.level.setBlock(outdoorPos, windmillBlock.defaultBlockState(), 3);
            var outdoorMill = f.level.getBlockEntity(outdoorPos);
            outdoorMill.getClass().getMethod("evaluateNow", ServerLevel.class).invoke(outdoorMill, f.level);
            String outdoorStatus = outdoorMill.getClass().getMethod("status").invoke(outdoorMill).toString();
            h.assertTrue(!"OBSTRUCTED".equals(outdoorStatus), "露天設置の風車は遮蔽停止しないこと: " + outdoorStatus);
        }
        h.succeed();
    }
}
