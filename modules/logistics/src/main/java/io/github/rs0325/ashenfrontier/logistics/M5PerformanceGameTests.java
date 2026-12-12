package io.github.rs0325.ashenfrontier.logistics;

import com.mojang.logging.LogUtils;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import io.github.rs0325.ashenfrontier.core.testing.ThreadCpuClock;
import io.github.rs0325.ashenfrontier.kinetics.KineticBlock;
import io.github.rs0325.ashenfrontier.kinetics.KineticsContent;
import io.github.rs0325.ashenfrontier.kinetics.RotaryProcessorBlock;
import io.github.rs0325.ashenfrontier.kinetics.RotaryProcessorBlockEntity;
import io.github.rs0325.ashenfrontier.kinetics.WaterwheelBlock;
import io.github.rs0325.ashenfrontier.kinetics.WaterwheelBlockEntity;
import io.github.rs0325.ashenfrontier.kinetics.WindmillBlock;
import io.github.rs0325.ashenfrontier.kinetics.WindmillBlockEntity;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import io.github.rs0325.ashenfrontier.primitive.PrimitiveContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Issue #255: 8動力網（200ノード）・原動機8基・稼働機械16台・稼働搬送32スパン同時運転の
 * ThreadCpuClock 較正付き統合性能GameTest（ウォームアップ1回＋本計測3回の中央値 p95 < 1.0 ms/tick, p99 < 3.0 ms/tick）。
 */
@GameTestHolder(AshenFrontierLogistics.MOD_ID)
@PrefixGameTestTemplate(false)
public final class M5PerformanceGameTests {
    private static final int NETWORK_COUNT = 8;
    private static final int PREP_TICKS = 500;
    private static final int MEASURE_TICKS = 2000;
    private static final int PASS_COUNT = 3;
    private static final String MEASUREMENT_NAME = "m5_kinetics_logistics_integrated";

    private record PassMetrics(double selectedP95Ms, double selectedP99Ms,
                               double cpuP95Ms, double cpuP99Ms, double cpuMaxMs,
                               double wallP95Ms, double wallP99Ms, double wallMaxMs) {}

    private static double median(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        return sorted[sorted.length / 2];
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierLogistics.MOD_ID,
            batch = "performance_255", timeoutTicks = 600)
    public static void m5IntegratedPerformance200Nodes16Machines32Transports(GameTestHelper helper) {
        var cpu = new ThreadCpuClock();
        boolean useCpu = cpu.useCpu(MEASUREMENT_NAME, 1_000_000L);

        // ウォームアップ1回（時間閾値判定除外・機能検証あり）
        runPass(helper, MEASUREMENT_NAME + "_warmup", cpu, useCpu);

        double[] selectedP95 = new double[PASS_COUNT], selectedP99 = new double[PASS_COUNT];
        double[] cpuP95 = new double[PASS_COUNT], cpuP99 = new double[PASS_COUNT];
        double[] wallP95 = new double[PASS_COUNT], wallP99 = new double[PASS_COUNT];

        for (int pass = 0; pass < PASS_COUNT; pass++) {
            PassMetrics m = runPass(helper, MEASUREMENT_NAME + "_" + (pass + 1), cpu, useCpu);
            selectedP95[pass] = m.selectedP95Ms();
            selectedP99[pass] = m.selectedP99Ms();
            cpuP95[pass] = m.cpuP95Ms();
            cpuP99[pass] = m.cpuP99Ms();
            wallP95[pass] = m.wallP95Ms();
            wallP99[pass] = m.wallP99Ms();
        }

        double medianP95 = median(selectedP95);
        double medianP99 = median(selectedP99);
        double medianCpuP95 = median(cpuP95);
        double medianCpuP99 = median(cpuP99);
        double medianWallP95 = median(wallP95);
        double medianWallP99 = median(wallP99);

        LogUtils.getLogger().info(
                "M5-255 median test={} selected={} os={} jvm={} passes={} nodes=200 networks=8 prime_movers=8 machines=16 transports=32 "
                        + "pass_p95_ms={} pass_p99_ms={} median_p95_ms={} median_p99_ms={} "
                        + "cpu_median_p95_ms={} cpu_median_p99_ms={} wall_median_p95_ms={} wall_median_p99_ms={}",
                MEASUREMENT_NAME, useCpu ? "cpu" : "wall",
                System.getProperty("os.name"), System.getProperty("java.version"),
                PASS_COUNT, Arrays.toString(selectedP95), Arrays.toString(selectedP99),
                medianP95, medianP99, medianCpuP95, medianCpuP99, medianWallP95, medianWallP99);

        helper.assertTrue(medianP95 < 1.0 && medianP99 < 3.0,
                "M5統合性能目標 (" + (useCpu ? "CPU" : "壁時計") + ") 中央値 p95<1.0 / p99<3.0 ms/tick: "
                        + medianP95 + " / " + medianP99);
        helper.succeed();
    }

    private static PassMetrics runPass(GameTestHelper helper, String label, ThreadCpuClock cpu, boolean useCpu) {
        ServerLevel level = helper.getLevel();
        M5IntegrationGameTests.bindSurfaceWater(level);
        M5IntegrationGameTests.clearWaterAccess();

        BlockPos base = helper.absolutePos(new BlockPos(4, 16, 4));
        ServerPlayer player = M5IntegrationGameTests.unlockedPlayer(level, base);

        List<BlockPos> placedBlocks = new ArrayList<>();
        List<WaterwheelBlockEntity> waterwheels = new ArrayList<>();
        List<WindmillBlockEntity> windmills = new ArrayList<>();
        List<RotaryProcessorBlockEntity> machines = new ArrayList<>();
        List<BeltConveyorBlockEntity> beltControllers = new ArrayList<>();
        List<WoodenChuteBlockEntity> chutes = new ArrayList<>();
        List<MechanicalSorterBlockEntity> sorters = new ArrayList<>();
        List<WoodenCrateBlockEntity> sinkCrates = new ArrayList<>();

        Consumer<EnvironmentQuery> env = q -> {
            if (q.level() == level) {
                q.provide(new EnvironmentSample(q.startTick(), q.endTick(), 24000L, 293.15,
                        101_325.0, 0.5, 0.0, 0.0, Optional.empty(), false, true, 0.0, 7.0));
            }
        };
        NeoForge.EVENT_BUS.addListener(env);

        try {
            BlockState rawWater = NatureContent.fluids().get("raw_water").block().get().defaultBlockState();
            int totalKineticNodes = 0;

            // 8動力網を X 方向に 10B 間隔で離隔配置（各網ちょうど 25 ノード → 合計 200 ノード）
            // 各網の内訳:
            //   原動機 1（水車4基＋風車4基）
            // + 伝動列 20（large_gear 1 + small_gear 1 + shaft 18）
            // + 稼働機械 2（millstone 1 + sawmill 1）
            // + コンベア軸接続ノード 2（beltスパン 2本 × 各1接続ノード）
            // = 25 ノード / 網 × 8 = 200 ノード
            // 搬送スパン: belt 2スパン + chute 1 + sorter 1 = 4 / 網 × 8 = 32 スパン
            for (int net = 0; net < NETWORK_COUNT; net++) {
                BlockPos netOrigin = base.offset(net * 10, 0, 0);
                boolean isWaterwheel = (net % 2 == 0);

                // 1. 原動機 (z = 0, x = 0)
                BlockPos primePos = netOrigin;
                if (isWaterwheel) {
                    BlockPos lowW = primePos.below();
                    BlockPos dropW = primePos.west();
                    setTracked(level, placedBlocks, lowW, rawWater);
                    setTracked(level, placedBlocks, dropW, rawWater);
                    M5IntegrationGameTests.putWaterAccess(lowW);
                    M5IntegrationGameTests.putWaterAccess(dropW);
                    setTracked(level, placedBlocks, primePos, KineticsContent.WATERWHEEL.get().defaultBlockState()
                            .setValue(WaterwheelBlock.FACING, Direction.SOUTH));
                    waterwheels.add((WaterwheelBlockEntity) level.getBlockEntity(primePos));
                } else {
                    setTracked(level, placedBlocks, primePos, KineticsContent.WINDMILL.get().defaultBlockState()
                            .setValue(WindmillBlock.FACING, Direction.NORTH));
                    windmills.add((WindmillBlockEntity) level.getBlockEntity(primePos));
                }
                totalKineticNodes++;

                // 2. 増速歯車 2ノード (z = 1: large at x=0, small at x=1)
                BlockPos largePos = netOrigin.offset(0, 0, 1);
                BlockPos smallPos = netOrigin.offset(1, 0, 1);
                setTracked(level, placedBlocks, largePos, KineticsContent.LARGE_WOODEN_GEAR.get().defaultBlockState()
                        .setValue(KineticBlock.AXIS, Direction.Axis.Z));
                setTracked(level, placedBlocks, smallPos, KineticsContent.SMALL_WOODEN_GEAR.get().defaultBlockState()
                        .setValue(KineticBlock.AXIS, Direction.Axis.Z));
                totalKineticNodes += 2;

                // 3. 主軸列 (x=1, z=2..17 の16本 + z=2の歯車箱から東へ分岐する2本 = 18ノード)
                for (int dz = 2; dz <= 17; dz++) {
                    BlockState shaftOrBox = dz == 2
                            ? KineticsContent.WOODEN_GEARBOX.get().defaultBlockState()
                            : KineticsContent.WOODEN_SHAFT.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z);
                    setTracked(level, placedBlocks, netOrigin.offset(1, 0, dz), shaftOrBox);
                    totalKineticNodes++;
                }
                setTracked(level, placedBlocks, netOrigin.offset(2, 0, 2),
                        KineticsContent.WOODEN_SHAFT.get().defaultBlockState()
                                .setValue(KineticBlock.AXIS, Direction.Axis.X));
                setTracked(level, placedBlocks, netOrigin.offset(3, 0, 2),
                        KineticsContent.WOODEN_SHAFT.get().defaultBlockState()
                                .setValue(KineticBlock.AXIS, Direction.Axis.X));
                totalKineticNodes += 2;

                // 4. 稼働機械2台:
                //    - millstone (x=4, z=2, FACING=EAST → 背面 WEST=(3,0,2) の1:2増速軸へ接続)
                //    - sawmill   (x=1, z=18, FACING=SOUTH → 背面 NORTH=(1,0,17) の1:2増速軸へ接続)
                BlockPos millPos = netOrigin.offset(4, 0, 2);
                setTracked(level, placedBlocks, millPos, KineticsContent.MILLSTONE.get().defaultBlockState()
                        .setValue(RotaryProcessorBlock.FACING, Direction.EAST));
                var millBe = (RotaryProcessorBlockEntity) level.getBlockEntity(millPos);
                millBe.recordOperator(player);
                millBe.insert(level, Direction.UP, new ItemStack(M5IntegrationGameTests.coreItem("barley_grain"), 64), false);
                machines.add(millBe);
                totalKineticNodes++;

                BlockPos sawPos = netOrigin.offset(1, 0, 18);
                setTracked(level, placedBlocks, sawPos, KineticsContent.SAWMILL.get().defaultBlockState()
                        .setValue(RotaryProcessorBlock.FACING, Direction.SOUTH));
                var sawBe = (RotaryProcessorBlockEntity) level.getBlockEntity(sawPos);
                sawBe.recordOperator(player);
                ItemStack blade = new ItemStack(KineticsContent.item("flint_saw_blade"), 1);
                blade.set(ItemProperties.WEAR, ItemProperties.Wear.of(0, 128));
                sawBe.station().setTool(level, blade);
                sawBe.insert(level, Direction.UP, new ItemStack(Items.OAK_LOG, 64), false);
                machines.add(sawBe);
                totalKineticNodes++;

                // 5. 稼働搬送4スパン/網: 主軸上の歯車箱2箇所から4Bコンベア2スパンを側面駆動し、製材機下へシュート＋仕分け器を接続
                for (int b = 0; b < 2; b++) {
                    int bz = (b == 0) ? 6 : 12;
                    BlockPos gbPos = netOrigin.offset(1, 0, bz);
                    setTracked(level, placedBlocks, gbPos, KineticsContent.WOODEN_GEARBOX.get().defaultBlockState());

                    for (int seg = 0; seg < 4; seg++) {
                        BlockPos bp = netOrigin.offset(2, 0, bz + seg);
                        setTracked(level, placedBlocks, bp, LogisticsContent.BELT_CONVEYOR.get().defaultBlockState()
                                .setValue(BeltConveyorBlock.FACING, Direction.SOUTH)
                                .setValue(BeltConveyorBlock.SLOPE, BeltSlope.FLAT));
                    }
                    var ctrl = (BeltConveyorBlockEntity) level.getBlockEntity(netOrigin.offset(2, 0, bz));
                    ctrl.insert(level, Direction.UP, new ItemStack(KineticsContent.item("timber_board"), 1), false);
                    beltControllers.add(ctrl);
                    totalKineticNodes++; // 1スパン = 1 KineticNode
                }

                //    (c) chute 1基: sawPos の直下 (1, -1, 18) → sorter (1, -2, 18) → sinkCrate (1, -2, 19) & (2, -2, 18)
                BlockPos chutePos = sawPos.below();
                BlockPos sorterPos = chutePos.below();
                BlockPos mainCratePos = sorterPos.south();
                BlockPos branchCratePos = sorterPos.east();
                setTracked(level, placedBlocks, chutePos, LogisticsContent.WOODEN_CHUTE.get().defaultBlockState()
                        .setValue(WoodenChuteBlock.OUTLET, Direction.DOWN));
                setTracked(level, placedBlocks, sorterPos, LogisticsContent.MECHANICAL_SORTER.get().defaultBlockState()
                        .setValue(MechanicalSorterBlock.FACING, Direction.SOUTH)
                        .setValue(MechanicalSorterBlock.BRANCH_LEFT, true));
                setTracked(level, placedBlocks, mainCratePos, LogisticsContent.WOODEN_CRATE.get().defaultBlockState());
                setTracked(level, placedBlocks, branchCratePos, LogisticsContent.WOODEN_CRATE.get().defaultBlockState());

                var chuteBe = (WoodenChuteBlockEntity) level.getBlockEntity(chutePos);
                var sorterBe = (MechanicalSorterBlockEntity) level.getBlockEntity(sorterPos);
                sorterBe.setSample(new ItemStack(PrimitiveContent.item("tinder"), 1));
                chutes.add(chuteBe);
                sorters.add(sorterBe);
                sinkCrates.add((WoodenCrateBlockEntity) level.getBlockEntity(mainCratePos));
                sinkCrates.add((WoodenCrateBlockEntity) level.getBlockEntity(branchCratePos));
            }

            helper.assertTrue(totalKineticNodes == 200, "構成ノード数が200であること: " + totalKineticNodes);
            helper.assertTrue(machines.size() == 16, "稼働機械が16台であること: " + machines.size());
            helper.assertTrue(beltControllers.size() + chutes.size() + sorters.size() == 32,
                    "稼働搬送スパンが32であること");

            for (var w : waterwheels) w.evaluateNow(level);
            for (var w : windmills) w.evaluateNow(level);
            var kmgr = KineticNetworkManager.get(level);
            kmgr.flushNow();

            helper.assertTrue(kmgr.networkCount() >= NETWORK_COUNT && kmgr.totalNodeCount() >= 200,
                    "KineticNetworkManager 上で8動力網・200ノード以上が実管理されていること: nets="
                            + kmgr.networkCount() + " nodes=" + kmgr.totalNodeCount());

            for (var m : machines) {
                helper.assertTrue(Math.abs(m.omegaRadS()) >= 1.0,
                        "全16機械が回転稼働状態であること: pos=" + m.getBlockPos() + " omega=" + m.omegaRadS());
            }

            long[] wallNanos = new long[MEASURE_TICKS];
            long[] cpuNanos = new long[MEASURE_TICKS];
            int totalTicks = PREP_TICKS + MEASURE_TICKS;
            int beltRecycled = 0;
            int millOutputsExtracted = 0;
            int crateExtracted = 0;

            for (int tick = 1; tick <= totalTicks; tick++) {
                M5IntegrationGameTests.advanceGameTime(level, 1);

                long c0 = cpu.now();
                long w0 = System.nanoTime();

                NeoForge.EVENT_BUS.post(new LevelTickEvent.Post(() -> true, level));

                if (tick % 100 == 0) {
                    for (var w : waterwheels) w.onScheduledTick(level);
                    for (var w : windmills) w.onScheduledTick(level);
                }
                if (tick % 10 == 0) {
                    for (var belt : beltControllers) {
                        belt.onScheduledTick(level);
                    }
                }
                if (tick % 20 == 0) {
                    for (var chute : chutes) chute.onScheduledTick(level);
                    for (var sorter : sorters) sorter.onScheduledTick(level);
                }

                long w1 = System.nanoTime();
                long c1 = cpu.now();

                if (tick > PREP_TICKS) {
                    int idx = tick - PREP_TICKS - 1;
                    wallNanos[idx] = w1 - w0;
                    cpuNanos[idx] = c1 - c0;
                }

                // 計測外でベルト終端の循環補充・機械の原料補充を行い、全パスで実稼働を維持
                if (tick % 80 == 0) {
                    for (var belt : beltControllers) {
                        BlockPos headPos = belt.getBlockPos().south(3);
                        if (level.getBlockEntity(headPos) instanceof BeltConveyorBlockEntity head && !head.item().isEmpty()) {
                            ItemStack taken = head.extract(level, Direction.SOUTH, 64, false);
                            if (!taken.isEmpty()) {
                                beltRecycled += taken.getCount();
                                belt.insert(level, Direction.UP, taken, false);
                            }
                        }
                    }
                    for (var crate : sinkCrates) {
                        if (crate.inventory().totalMassKg() > 24.0) {
                            ItemStack taken = crate.extract(level, Direction.DOWN, 64, false);
                            crateExtracted += taken.getCount();
                        }
                    }
                    for (var m : machines) {
                        if (m.station().input(0).getCount() < 16) {
                            ItemStack refill = m.kind() == RotaryProcessorBlock.Kind.MILLSTONE
                                    ? new ItemStack(M5IntegrationGameTests.coreItem("barley_grain"), 32)
                                    : new ItemStack(Items.OAK_LOG, 32);
                            m.insert(level, Direction.UP, refill, false);
                        }
                        if (m.kind() == RotaryProcessorBlock.Kind.MILLSTONE && !m.station().output(0).isEmpty()) {
                            ItemStack taken = m.extract(level, Direction.DOWN, 64, false);
                            millOutputsExtracted += taken.getCount();
                        }
                    }
                }
            }

            // 機能検証: 全搬送スパンと全機械が実際に加工・移送を完了したこと
            int sinkCrateStored = 0;
            for (var crate : sinkCrates) {
                for (ItemStack s : crate.inventory().rawItems()) {
                    if (!s.isEmpty()) sinkCrateStored += s.getCount();
                }
            }
            for (var belt : beltControllers) {
                helper.assertTrue(belt.executedTickCount() > 0 && belt.wearRatio() > 0.0,
                        "コンベアスパンが実稼働し織布ベルト平常摩耗も進行していること");
            }
            helper.assertTrue(beltRecycled >= 16,
                    "16コンベアスパンで実際に荷物が終端まで移送・循環したこと: recycled=" + beltRecycled);
            helper.assertTrue(millOutputsExtracted >= 8,
                    "8台の石臼が実際に加工出力を生成したこと: millOutputs=" + millOutputsExtracted);
            helper.assertTrue(sinkCrateStored + crateExtracted >= 16,
                    "8台の製材機→シュート→仕分け器→収納箱で実製品が回収されたこと: total=" + (sinkCrateStored + crateExtracted));

            Arrays.sort(wallNanos);
            Arrays.sort(cpuNanos);
            long[] selected = useCpu ? cpuNanos : wallNanos;

            double selP95 = selected[1899] / 1e6;
            double selP99 = selected[1979] / 1e6;
            double cP95 = cpuNanos[1899] / 1e6;
            double cP99 = cpuNanos[1979] / 1e6;
            double cMax = cpuNanos[1999] / 1e6;
            double wP95 = wallNanos[1899] / 1e6;
            double wP99 = wallNanos[1979] / 1e6;
            double wMax = wallNanos[1999] / 1e6;

            LogUtils.getLogger().info(
                    "M5-255 pass={} selected={} ticks={} prep={} cpu_p95_ms={} cpu_p99_ms={} cpu_max_ms={} wall_p95_ms={} wall_p99_ms={} wall_max_ms={}",
                    label, useCpu ? "cpu" : "wall", MEASURE_TICKS, PREP_TICKS,
                    cP95, cP99, cMax, wP95, wP99, wMax);

            return new PassMetrics(selP95, selP99, cP95, cP99, cMax, wP95, wP99, wMax);
        } finally {
            NeoForge.EVENT_BUS.unregister(env);
            for (int i = placedBlocks.size() - 1; i >= 0; i--) {
                level.setBlock(placedBlocks.get(i), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            M5IntegrationGameTests.clearWaterAccess();
            KineticNetworkManager.get(level).flushNow();
        }
    }

    private static void setTracked(ServerLevel level, List<BlockPos> placed, BlockPos pos, BlockState state) {
        placed.add(pos.immutable());
        level.setBlock(pos, state, Block.UPDATE_ALL);
    }
}
