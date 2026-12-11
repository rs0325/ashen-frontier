package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.climate.room.RoomAir;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/**
 * Issue #252: 実EnvironmentProviderから露天時の屋外水平風ベクトルが供給され、
 * 屋内(RoomAir.Status.INDOOR)で0.0 m/sへ遮蔽されること、実風による風車駆動、
 * 壁干渉なしの屋内covered単独停止、および実EnvironmentProvider接続下の完全水没水車OBSTRUCTEDを検証する。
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

    private static void flushKinetics(ServerLevel level) throws Exception {
        Class<?> mgrClass = Class.forName("io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager");
        Object mgr = mgrClass.getMethod("get", ServerLevel.class).invoke(null, level);
        mgrClass.getMethod("flushNow").invoke(mgr);
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierClimate.MOD_ID, timeoutTicks = 400, batch = "wind_252")
    public static void environmentProviderSuppliesOutdoorWindAndZerosIndoorWindAndDrivesWindmill(GameTestHelper h) throws Exception {
        try (var f = new EnvironmentConnectionGameTests.Fixture(h)) {
            // 1. 露天位置の確保（5x5回転面および全4方向前方4B＋上空を完全に開く）
            BlockPos outdoorPos = f.pos.above(12);
            int maxY = f.level.getMaxBuildHeight();
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -4; dz <= 4; dz++) {
                    int topY = (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) ? maxY - 1 : outdoorPos.getY() + 6;
                    for (int y = outdoorPos.getY() - 3; y <= topY; y++) {
                        f.level.setBlock(new BlockPos(outdoorPos.getX() + dx, y, outdoorPos.getZ() + dz),
                                Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }

            // 2. 壁障害物のない広い密閉石室（内部9x9x7、壁は±5・床-4・天井+4）を作成し、covered単独停止を検証
            BlockPos wideRoomCenter = f.pos.offset(16, 4, 0);
            for (int dx = -5; dx <= 5; dx++) {
                for (int dz = -5; dz <= 5; dz++) {
                    for (int dy = -4; dy <= 4; dy++) {
                        boolean shell = Math.abs(dx) == 5 || Math.abs(dz) == 5 || dy == -4 || dy == 4;
                        f.level.setBlock(wideRoomCenter.offset(dx, dy, dz),
                                (shell ? Blocks.STONE : Blocks.AIR).defaultBlockState(), 3);
                    }
                }
            }

            // 屋内（Fixtureの石室内部）は RoomAir.Status.INDOOR で水平風ベクトルが (0, 0) になること
            var indoor = f.ready(h, 0, 0).getFirst();
            h.assertTrue(indoor.covered(), "石室内部はcoveredであること");
            h.assertTrue(indoor.windXMps() == 0.0 && indoor.windZMps() == 0.0,
                    "既知屋内では水平風ベクトルが(0.0, 0.0)になること");

            // 広い石室内部も屋内かつ風速0であること
            var wideIndoor = queryReady(f.level, wideRoomCenter, 0, 0).getFirst();
            h.assertTrue(wideIndoor.covered() && wideIndoor.windXMps() == 0.0 && wideIndoor.windZMps() == 0.0,
                    "広い密閉石室でもcoveredかつ水平風(0,0)");

            // 露天位置では実気象セルの水平風ベクトルがそのまま EnvironmentSample に反映されること
            long windTick = 0;
            EnvironmentSample outdoor = queryReady(f.level, outdoorPos, 0, 0).getFirst();
            h.assertTrue(!outdoor.covered(), "屋上位置は露天(!covered)であること");
            var replay = WeatherQuery.begin(f.level, outdoorPos.above(), 0, 0).orElseThrow();
            var expectedState = WeatherReplay.spatial(replay.frame, outdoorPos.getX(), outdoorPos.getZ());
            h.assertTrue(Math.abs(outdoor.windXMps() - expectedState.windXMps()) < 1e-9
                            && Math.abs(outdoor.windZMps() - expectedState.windZMps()) < 1e-9,
                    "露天時は気象セルの水平風ベクトル(windXMps, windZMps)がそのまま供給されること");

            // もしtick 0の最大軸成分がカットイン2.0 m/s未満なら、カットイン以上のフレームまで進める
            for (long t = 0; t <= 4800 && Math.max(Math.abs(outdoor.windXMps()), Math.abs(outdoor.windZMps())) < 2.0; t += 600) {
                f.clock.setGameTime(t);
                windTick = t;
                outdoor = queryReady(f.level, outdoorPos, t, t).getFirst();
            }
            h.assertTrue(Math.max(Math.abs(outdoor.windXMps()), Math.abs(outdoor.windZMps())) >= 2.0,
                    "実気象でカットイン2.0 m/s以上の風が観測されること");

            var windmillBlock = BuiltInRegistries.BLOCK.get(AshenFrontierCore.id("windmill"));
            var shaftBlock = BuiltInRegistries.BLOCK.get(AshenFrontierCore.id("wooden_shaft"));
            var waterwheelBlock = BuiltInRegistries.BLOCK.get(AshenFrontierCore.id("waterwheel"));
            h.assertTrue(windmillBlock != Blocks.AIR && shaftBlock != Blocks.AIR && waterwheelBlock != Blocks.AIR,
                    "windmill/wooden_shaft/waterwheelが登録されていること");

            // 3. 壁干渉のない広い石室に風車を置いた場合、covered単独でOBSTRUCTED停止すること
            f.level.setBlock(wideRoomCenter, windmillBlock.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH), 3);
            queryReady(f.level, wideRoomCenter, windTick, windTick);
            var wideMill = f.level.getBlockEntity(wideRoomCenter);
            wideMill.getClass().getMethod("evaluateNow", ServerLevel.class).invoke(wideMill, f.level);
            String wideStatus = wideMill.getClass().getMethod("status").invoke(wideMill).toString();
            h.assertTrue("OBSTRUCTED".equals(wideStatus),
                    "壁障害物なしの広い屋内でもcovered単独でOBSTRUCTED停止すること: " + wideStatus);

            // 4. 露天風車を実風の優勢軸方向へ向けて設置し、背面軸が実際に回転駆動すること
            Direction alignedFacing = Math.abs(outdoor.windXMps()) >= Math.abs(outdoor.windZMps())
                    ? Direction.EAST : Direction.NORTH;
            BlockPos shaftPos = outdoorPos.relative(alignedFacing.getOpposite());
            BlockState millState = windmillBlock.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, alignedFacing);
            BlockState shaftState = shaftBlock.defaultBlockState().setValue(BlockStateProperties.AXIS, alignedFacing.getAxis());
            f.level.setBlock(outdoorPos, millState, 3);
            f.level.setBlock(shaftPos, shaftState, 3);

            var outdoorMill = f.level.getBlockEntity(outdoorPos);
            var shaftBe = f.level.getBlockEntity(shaftPos);
            outdoorMill.getClass().getMethod("evaluateNow", ServerLevel.class).invoke(outdoorMill, f.level);
            flushKinetics(f.level);
            String outdoorStatus = shaftBe.getClass().getMethod("status").invoke(shaftBe).toString();
            double omega = (Double) shaftBe.getClass().getMethod("omegaRadS").invoke(shaftBe);
            h.assertTrue("RUNNING".equals(outdoorStatus) && Math.abs(omega) > 0.1,
                    "実EnvironmentProviderの屋外風で風車と背面軸が実際に駆動すること status=" + outdoorStatus + " omega=" + omega + " tick=" + windTick);

            // 直交方向へ回転すると有効風速が低下・変化すること（初期東西風ならNORTHで0停止）
            if (Math.min(Math.abs(outdoor.windXMps()), Math.abs(outdoor.windZMps())) < 2.0) {
                Direction crossFacing = alignedFacing.getClockWise();
                f.level.setBlock(outdoorPos, windmillBlock.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, crossFacing), 3);
                outdoorMill = f.level.getBlockEntity(outdoorPos);
                outdoorMill.getClass().getMethod("evaluateNow", ServerLevel.class).invoke(outdoorMill, f.level);
                flushKinetics(f.level);
                double crossOmega = (Double) outdoorMill.getClass().getMethod("omegaRadS").invoke(outdoorMill);
                h.assertTrue(crossOmega == 0.0, "風向に直交する向きでは停止すること: " + crossOmega);
            }

            // 5. 実EnvironmentProvider接続下で完全水没した水車がBLOCKED応答に飲まれずOBSTRUCTEDになること（問題4回帰テスト）
            BlockPos wheelPos = f.pos.offset(-10, 6, 0);
            f.level.setBlock(wheelPos, waterwheelBlock.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH), 3);
            f.level.setBlock(wheelPos.above(), Blocks.WATER.defaultBlockState(), 3);
            var wheelBe = f.level.getBlockEntity(wheelPos);
            wheelBe.getClass().getMethod("evaluateNow", ServerLevel.class).invoke(wheelBe, f.level);
            String wheelStatus = wheelBe.getClass().getMethod("status").invoke(wheelBe).toString();
            h.assertTrue("OBSTRUCTED".equals(wheelStatus),
                    "実EnvironmentProvider接続時でも完全水没した水車はIDLEでなくOBSTRUCTEDになること: " + wheelStatus);
        }
        h.succeed();
    }
}
