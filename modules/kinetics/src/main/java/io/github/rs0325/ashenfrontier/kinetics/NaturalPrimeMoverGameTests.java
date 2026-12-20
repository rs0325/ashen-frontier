package io.github.rs0325.ashenfrontier.kinetics;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.research.ResearchProgress;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceAccessProvider;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceDefinition;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceKey;
import io.github.rs0325.ashenfrontier.core.water.WaterSources;
import io.github.rs0325.ashenfrontier.core.water.WaterTransfers;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import io.github.rs0325.ashenfrontier.primitive.PrimitiveContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

@GameTestHolder(AshenFrontierKinetics.MOD_ID)
@PrefixGameTestTemplate(false)
public final class NaturalPrimeMoverGameTests {
    private static final WaterSourceKey ACTIVE_RIVER = KineticsWaterFixture.ACTIVE_RIVER;
    private static final WaterSourceKey DEPLETED_RIVER = KineticsWaterFixture.DEPLETED_RIVER;
    private static final WaterSourceKey STILL_LAKE = KineticsWaterFixture.STILL_LAKE;
    private static final WaterSourceKey DEPLETED_STILL_LAKE = KineticsWaterFixture.DEPLETED_STILL_LAKE;
    private static final WaterSourceKey STILL_OCEAN = KineticsWaterFixture.STILL_OCEAN;

    private static void bindSurfaceWater(ServerLevel level) {
        KineticsWaterFixture.bind(level);
    }

    private static ServerPlayer playerNear(ServerLevel level, BlockPos pos, boolean unlockResearch) {
        ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "PrimeMoverTester"));
        player.setPos(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 1.5);
        if (unlockResearch) {
            var team = TeamData.get(level.getServer()).ensurePersonalTeam(player);
            var progress = ResearchProgress.get(level.getServer());
            progress.unlock(team.id(), AshenFrontierCore.id("t1/rotary_fundamentals").toString());
            progress.unlock(team.id(), AshenFrontierCore.id("t1/power_transmission").toString());
            progress.unlock(team.id(), AshenFrontierCore.id("t1/natural_prime_movers").toString());
        }
        return player;
    }

    private static void rightClickBlock(ServerLevel level, ServerPlayer player, BlockPos pos, Direction face, ItemStack held) {
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        var state = level.getBlockState(pos);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), face, pos, false);
        var itemRes = state.useItemOn(held, level, player, InteractionHand.MAIN_HAND, hit);
        if (itemRes.result() == InteractionResult.PASS
                || itemRes == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION) {
            state.useWithoutItem(level, player, hit);
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierKinetics.MOD_ID, batch = "kinetics_252")
    public static void waterwheelSurfaceModesVanillaRejectFreezeDepletedAndNonConsuming(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        bindSurfaceWater(level);
        KineticsWaterFixture.clear();

        BlockPos wheelPos = helper.absolutePos(new BlockPos(3, 4, 3));
        BlockPos shaftPos = wheelPos.south();
        BlockPos lowerWater = wheelPos.below();
        BlockPos sideDropWater = wheelPos.east();
        BlockPos upperCenter = wheelPos.above();

        AtomicReference<Double> tempRef = new AtomicReference<>(288.15);
        Consumer<EnvironmentQuery> envListener = q -> {
            if (q.level() == level && q.position().equals(wheelPos)) {
                q.provide(new EnvironmentSample(q.startTick(), q.endTick(), 24000L, tempRef.get(),
                        101_325.0, 0.5, 0.0, 0.0, Optional.empty(), false, true, 0.0, 0.0));
            }
        };
        NeoForge.EVENT_BUS.addListener(envListener);

        try {
            // 1. バニラ水だけでは稼働しないこと
            level.setBlock(lowerWater, Blocks.WATER.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(wheelPos, KineticsContent.WATERWHEEL.get().defaultBlockState().setValue(WaterwheelBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
            level.setBlock(shaftPos, KineticsContent.WOODEN_SHAFT.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
            var wheelBe = (WaterwheelBlockEntity) level.getBlockEntity(wheelPos);
            var shaftBe = (KineticBlockEntity) level.getBlockEntity(shaftPos);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(shaftBe.status() == KineticStatus.IDLE && shaftBe.omegaRadS() == 0.0,
                    "バニラ水では水車が稼働しないこと");

            // 2. 自Mod非枯渇表流水で下掛け稼働し、長期評価しても水源残量を減らさないこと
            var rawFluidBlock = NatureContent.fluids().get("raw_water").block().get().defaultBlockState();
            level.setBlock(lowerWater, rawFluidBlock, Block.UPDATE_ALL);
            KineticsWaterFixture.put(lowerWater.immutable(), ACTIVE_RIVER);
            long beforeMg = WaterTransfers.inspect(level, lowerWater, WaterSourceKey.Kind.SURFACE).remainingMg().orElseThrow();

            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.mode() == NaturalPrimeMoverModel.WaterwheelMode.UNDERSHOT, "下掛けモードで稼働");
            helper.assertTrue(shaftBe.status() == KineticStatus.RUNNING && Math.abs(shaftBe.omegaRadS()) > 1.5,
                    "下掛け水車で接続軸が回転");
            double undershotOmega = Math.abs(shaftBe.omegaRadS());

            for (int i = 0; i < 10; i++) {
                wheelBe.evaluateNow(level);
            }
            long afterMg = WaterTransfers.inspect(level, lowerWater, WaterSourceKey.Kind.SURFACE).remainingMg().orElseThrow();
            helper.assertTrue(afterMg == beforeMg, "通過水のため水源台帳残量を一切減らさないこと");

            // 3. 平坦河川（両側 dy=0 に水があり落差0）では段差モードにならず下掛け維持、
            //    片側のみ高水位（反対側非水没）の非対称落差で段差モード（480 W）へ昇格すること
            BlockPos oppositeSide = wheelPos.west();
            level.setBlock(sideDropWater, rawFluidBlock, Block.UPDATE_ALL);
            level.setBlock(oppositeSide, rawFluidBlock, Block.UPDATE_ALL);
            KineticsWaterFixture.put(sideDropWater.immutable(), ACTIVE_RIVER);
            KineticsWaterFixture.put(oppositeSide.immutable(), ACTIVE_RIVER);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.mode() == NaturalPrimeMoverModel.WaterwheelMode.UNDERSHOT,
                    "両側同水位の平坦河川(落差0)では段差モードにならないこと");

            level.setBlock(oppositeSide, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            KineticsWaterFixture.remove(oppositeSide);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.mode() == NaturalPrimeMoverModel.WaterwheelMode.BREASTSHOT, "片側高水位・反対側非水没の落差で段差モードへ移行");
            helper.assertTrue(Math.abs(shaftBe.omegaRadS()) > undershotOmega, "段差モードは下掛けより高速・高出力");

            // 3b. 河川段差の生成落水（LiquidBlock.LEVEL=8、直下が同流体系統の非枯渇流水源）でも段差モードへ昇格すること
            BlockPos sideDropLower = sideDropWater.below();
            level.setBlock(sideDropLower, rawFluidBlock, Block.UPDATE_ALL);
            KineticsWaterFixture.put(sideDropLower.immutable(), ACTIVE_RIVER);
            KineticsWaterFixture.remove(sideDropWater);
            level.setBlock(sideDropWater, rawFluidBlock.setValue(LiquidBlock.LEVEL, 8), Block.UPDATE_CLIENTS);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.mode() == NaturalPrimeMoverModel.WaterwheelMode.BREASTSHOT
                            && Math.abs(shaftBe.omegaRadS()) > undershotOmega,
                    "直下が同流体系統の非枯渇流水源である生成落水(LEVEL=8)でも段差モード稼働");

            // 直下が静水湖の落水(LEVEL=8)やバニラ落水(LEVEL=8)では段差モードへ昇格しないこと
            KineticsWaterFixture.put(sideDropLower.immutable(), STILL_LAKE);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.mode() == NaturalPrimeMoverModel.WaterwheelMode.UNDERSHOT,
                    "静水源上の落水では段差モードへ昇格しないこと");

            KineticsWaterFixture.put(sideDropLower.immutable(), ACTIVE_RIVER);
            level.setBlock(sideDropWater, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 8), Block.UPDATE_CLIENTS);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.mode() == NaturalPrimeMoverModel.WaterwheelMode.UNDERSHOT,
                    "バニラ落水では段差モードへ昇格しないこと");

            // 別系統の自Mod落水（polluted_seawater[LEVEL=8] が raw_water 流水源の上）では昇格しないこと
            var seaFluidBlockForDrop = NatureContent.fluids().get("polluted_seawater").block().get().defaultBlockState();
            level.setBlock(sideDropWater, seaFluidBlockForDrop.setValue(LiquidBlock.LEVEL, 8), Block.UPDATE_CLIENTS);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.mode() == NaturalPrimeMoverModel.WaterwheelMode.UNDERSHOT,
                    "別系統の自Mod落水(polluted_seawater LEVEL=8)では段差モードへ昇格しないこと");

            // 枯渇流水源（DEPLETED_RIVER）上の raw_water[LEVEL=8] では昇格しないこと
            KineticsWaterFixture.put(sideDropLower.immutable(), DEPLETED_RIVER);
            level.setBlock(sideDropWater, rawFluidBlock.setValue(LiquidBlock.LEVEL, 8), Block.UPDATE_CLIENTS);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.mode() == NaturalPrimeMoverModel.WaterwheelMode.UNDERSHOT,
                    "枯渇流水源上の落水(LEVEL=8)では段差モードへ昇格しないこと");

            // 非落下の水平流水（LEVEL=1, FALLING=false）では昇格しないこと
            KineticsWaterFixture.put(sideDropLower.immutable(), ACTIVE_RIVER);
            level.setBlock(sideDropWater, rawFluidBlock.setValue(LiquidBlock.LEVEL, 1), Block.UPDATE_CLIENTS);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.mode() == NaturalPrimeMoverModel.WaterwheelMode.UNDERSHOT,
                    "非落下の水平流水(LEVEL=1, FALLING=false)では段差モードへ昇格しないこと");

            level.setBlock(sideDropLower, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            KineticsWaterFixture.remove(sideDropLower);
            level.setBlock(sideDropWater, rawFluidBlock, Block.UPDATE_ALL);
            KineticsWaterFixture.put(sideDropWater.immutable(), ACTIVE_RIVER);

            // 4. 上半分水没時は OBSTRUCTED（τ=0）で停止すること
            level.setBlock(upperCenter, rawFluidBlock, Block.UPDATE_ALL);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.status() == KineticStatus.OBSTRUCTED && shaftBe.omegaRadS() == 0.0,
                    "完全水没時はOBSTRUCTED停止");
            level.setBlock(upperCenter, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(sideDropWater, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            KineticsWaterFixture.remove(sideDropWater);

            // 5. T <= 273.15 K で FROZEN 停止、昇温で復帰
            tempRef.set(273.15);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.status() == KineticStatus.FROZEN && shaftBe.omegaRadS() == 0.0,
                    "氷点以下でFROZEN停止");
            tempRef.set(280.0);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(shaftBe.status() == KineticStatus.RUNNING, "融解後に稼働復帰");

            // 6. 同軸3ブロック以内および同一平面3x3重複の2台目水車は OBSTRUCTED（出力0）になること
            BlockPos secondWheelPos = wheelPos.south(2);
            BlockPos secondLower = secondWheelPos.below();
            level.setBlock(secondLower, rawFluidBlock, Block.UPDATE_ALL);
            KineticsWaterFixture.put(secondLower.immutable(), ACTIVE_RIVER);
            level.setBlock(secondWheelPos, KineticsContent.WATERWHEEL.get().defaultBlockState().setValue(WaterwheelBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
            var secondBe = (WaterwheelBlockEntity) level.getBlockEntity(secondWheelPos);
            wheelBe.evaluateNow(level);
            secondBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.status() == KineticStatus.RUNNING, "1台目水車は稼働維持");
            helper.assertTrue(secondBe.status() == KineticStatus.OBSTRUCTED && !secondBe.kineticSpec(level).source().isActive(),
                    "同軸3B以内の2台目水車は乱流干渉で出力0");
            level.setBlock(secondWheelPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

            BlockPos coplanarWheelPos = wheelPos.east(2);
            BlockPos coplanarLower = coplanarWheelPos.below();
            level.setBlock(coplanarLower, rawFluidBlock, Block.UPDATE_ALL);
            KineticsWaterFixture.put(coplanarLower.immutable(), ACTIVE_RIVER);
            level.setBlock(coplanarWheelPos, KineticsContent.WATERWHEEL.get().defaultBlockState().setValue(WaterwheelBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
            var coplanarBe = (WaterwheelBlockEntity) level.getBlockEntity(coplanarWheelPos);
            wheelBe.evaluateNow(level);
            coplanarBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(coplanarBe.status() == KineticStatus.OBSTRUCTED && !coplanarBe.kineticSpec(level).source().isActive(),
                    "同一平面(da=0)で3x3が重なる2台目水車も干渉で出力0");
            level.setBlock(coplanarWheelPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(coplanarLower, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            KineticsWaterFixture.remove(coplanarLower);

            // 7. 水源枯渇で DEPLETED 停止
            KineticsWaterFixture.put(lowerWater.immutable(), DEPLETED_RIVER);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.status() == KineticStatus.DEPLETED && shaftBe.omegaRadS() == 0.0,
                    "水源枯渇でDEPLETED停止");

            // 8. 保存復元と右クリック点検（新規BEインスタンスへの loadStatic で復元を検証）
            KineticsWaterFixture.put(lowerWater.immutable(), ACTIVE_RIVER);
            wheelBe.evaluateNow(level);
            CompoundTag saved = wheelBe.saveWithFullMetadata(level.registryAccess());
            var restoredRunning = (WaterwheelBlockEntity) BlockEntity.loadStatic(
                    wheelPos, wheelBe.getBlockState(), saved, level.registryAccess());
            helper.assertTrue(restoredRunning != null
                            && restoredRunning.mode() == NaturalPrimeMoverModel.WaterwheelMode.UNDERSHOT,
                    "NBT保存復元でモード保持");
            ServerPlayer player = playerNear(level, wheelPos, true);
            rightClickBlock(level, player, wheelPos, Direction.NORTH, ItemStack.EMPTY);
            helper.assertTrue(wheelBe.status() == KineticStatus.RUNNING, "空手右クリック点検後も稼働維持");

            // 9. 静水湖・枯渇静水湖・静水海・静水脇段差では NO_FLOW 停止（ω=0）となり、空手右クリック点検と保存復元を維持すること
            KineticsWaterFixture.put(lowerWater.immutable(), STILL_LAKE);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.status() == KineticStatus.NO_FLOW && shaftBe.omegaRadS() == 0.0,
                    "静水湖ではNO_FLOW停止");

            // 枯渇した静水湖（remaining=0, flowing=false）でも DEPLETED ではなく NO_FLOW で停止すること
            KineticsWaterFixture.put(lowerWater.immutable(), DEPLETED_STILL_LAKE);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.status() == KineticStatus.NO_FLOW && shaftBe.omegaRadS() == 0.0,
                    "枯渇した静水湖でもDEPLETEDではなくNO_FLOW停止");

            // 枯渇静水湖と枯渇河川が混在する場合は枯渇河川側（DEPLETED）を優先すること
            BlockPos lowerEastDepleted = lowerWater.east();
            level.setBlock(lowerEastDepleted, rawFluidBlock, Block.UPDATE_ALL);
            KineticsWaterFixture.put(lowerEastDepleted.immutable(), DEPLETED_RIVER);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.status() == KineticStatus.DEPLETED && shaftBe.omegaRadS() == 0.0,
                    "枯渇静水湖と枯渇河川の混在ではDEPLETED優先");
            level.setBlock(lowerEastDepleted, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            KineticsWaterFixture.remove(lowerEastDepleted);

            // 静水湖の脇に高水位の静水段差を作っても NO_FLOW のまま停止すること
            KineticsWaterFixture.put(lowerWater.immutable(), STILL_LAKE);
            level.setBlock(sideDropWater, rawFluidBlock, Block.UPDATE_ALL);
            KineticsWaterFixture.put(sideDropWater.immutable(), STILL_LAKE);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.status() == KineticStatus.NO_FLOW && shaftBe.omegaRadS() == 0.0,
                    "静水湖脇の掘削段差でもNO_FLOW停止");
            level.setBlock(sideDropWater, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            KineticsWaterFixture.remove(sideDropWater);

            // 静水海（polluted_seawater）平坦および海脇段差でも NO_FLOW 停止
            var seaFluidBlock = NatureContent.fluids().get("polluted_seawater").block().get().defaultBlockState();
            level.setBlock(lowerWater, seaFluidBlock, Block.UPDATE_ALL);
            KineticsWaterFixture.put(lowerWater.immutable(), STILL_OCEAN);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.status() == KineticStatus.NO_FLOW && shaftBe.omegaRadS() == 0.0,
                    "静水海ではNO_FLOW停止");

            level.setBlock(sideDropWater, seaFluidBlock, Block.UPDATE_ALL);
            KineticsWaterFixture.put(sideDropWater.immutable(), STILL_OCEAN);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.status() == KineticStatus.NO_FLOW && shaftBe.omegaRadS() == 0.0,
                    "静水海脇の掘削段差でもNO_FLOW停止");

            // NO_FLOW 状態の空手右クリック点検および新規BEインスタンスでの NBT 保存復元
            rightClickBlock(level, player, wheelPos, Direction.NORTH, ItemStack.EMPTY);
            helper.assertTrue(wheelBe.status() == KineticStatus.NO_FLOW
                            && KineticStatus.NO_FLOW.translationKey().equals("kinetics.ashen_frontier.status.no_flow"),
                    "静水時の空手右クリック点検でNO_FLOW状態と翻訳キーを維持");
            CompoundTag savedNoFlow = wheelBe.saveWithFullMetadata(level.registryAccess());
            var restoredNoFlow = (WaterwheelBlockEntity) BlockEntity.loadStatic(
                    wheelPos, wheelBe.getBlockState(), savedNoFlow, level.registryAccess());
            helper.assertTrue(restoredNoFlow != null
                            && restoredNoFlow.status() == KineticStatus.NO_FLOW
                            && restoredNoFlow.mode() == NaturalPrimeMoverModel.WaterwheelMode.NONE,
                    "NO_FLOW状態のNBT保存復元");

            // 下部3マスに静水と流水が混在する場合は流水側を優先して稼働すること
            level.setBlock(sideDropWater, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            KineticsWaterFixture.remove(sideDropWater);
            BlockPos lowerEast = lowerWater.east();
            level.setBlock(lowerEast, rawFluidBlock, Block.UPDATE_ALL);
            KineticsWaterFixture.put(lowerEast.immutable(), ACTIVE_RIVER);
            wheelBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(wheelBe.status() == KineticStatus.RUNNING
                            && wheelBe.mode() == NaturalPrimeMoverModel.WaterwheelMode.UNDERSHOT
                            && Math.abs(shaftBe.omegaRadS()) > 1.5,
                    "下部3マスに静水と流水が混在する場合は流水側を優先して稼働");
        } finally {
            NeoForge.EVENT_BUS.unregister(envListener);
            KineticsWaterFixture.clear();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierKinetics.MOD_ID, batch = "kinetics_252")
    public static void windmillWindVectorObstructionSeparationStormProtectionAndRepair(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos millPos = helper.absolutePos(new BlockPos(5, 5, 5));
        BlockPos shaftPos = millPos.south(); // FACING=NORTH の背面ポート

        record MockEnv(double vx, double vz, boolean covered, double pressurePa, double tempK) {}
        AtomicReference<MockEnv> envRef = new AtomicReference<>(new MockEnv(0.0, -6.0, false, 101_325.0, 288.15));
        Consumer<EnvironmentQuery> envListener = q -> {
            if (q.level() == level && q.position().equals(millPos)) {
                MockEnv e = envRef.get();
                q.provide(new EnvironmentSample(q.startTick(), q.endTick(), 24000L, e.tempK(),
                        e.pressurePa(), 0.5, 0.0, 0.0, Optional.empty(), e.covered(), !e.covered(), e.vx(), e.vz()));
            }
        };
        NeoForge.EVENT_BUS.addListener(envListener);

        try {
            level.setBlock(millPos, KineticsContent.WINDMILL.get().defaultBlockState().setValue(WindmillBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
            level.setBlock(shaftPos, KineticsContent.WOODEN_SHAFT.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
            var millBe = (WindmillBlockEntity) level.getBlockEntity(millPos);
            var shaftBe = (KineticBlockEntity) level.getBlockEntity(shaftPos);

            // 1. 正面風 6 m/s で稼働、直交風で停止
            millBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(shaftBe.status() == KineticStatus.RUNNING && Math.abs(shaftBe.omegaRadS()) > 5.0,
                    "正面風6 m/sで風車と背面軸が稼働");
            double forwardOmega = shaftBe.omegaRadS();

            envRef.set(new MockEnv(6.0, 0.0, false, 101_325.0, 288.15));
            millBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(shaftBe.status() == KineticStatus.IDLE && shaftBe.omegaRadS() == 0.0,
                    "軸直交風では有効風速0で停止");

            // 逆風で符号反転
            envRef.set(new MockEnv(0.0, 6.0, false, 101_325.0, 288.15));
            millBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(Math.signum(shaftBe.omegaRadS()) == -Math.signum(forwardOmega), "逆風で回転方向が反転");

            // 2. 屋内（covered=true）で OBSTRUCTED 停止
            envRef.set(new MockEnv(0.0, -6.0, true, 101_325.0, 288.15));
            millBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(millBe.status() == KineticStatus.OBSTRUCTED && shaftBe.omegaRadS() == 0.0,
                    "屋内(covered)ではOBSTRUCTED停止");
            envRef.set(new MockEnv(0.0, -6.0, false, 101_325.0, 288.15));

            // 3. 前方4ブロック内の固体障害物で OBSTRUCTED 停止、撤去で復帰
            BlockPos obstacle = millPos.north(4).above(2);
            level.setBlock(obstacle, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            millBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(millBe.status() == KineticStatus.OBSTRUCTED, "前方4B内の障害物で停止");
            level.setBlock(obstacle, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            millBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(shaftBe.status() == KineticStatus.RUNNING, "障害物撤去で復帰");

            // 4. 他風車との離隔不足（前後5B以内）で OBSTRUCTED、6B離隔で稼働
            BlockPos nearMill = millPos.south(5);
            level.setBlock(nearMill, KineticsContent.WINDMILL.get().defaultBlockState().setValue(WindmillBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
            millBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(millBe.status() == KineticStatus.OBSTRUCTED, "他風車と前後5Bでは離隔不足停止");
            level.setBlock(nearMill, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            millBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(shaftBe.status() == KineticStatus.RUNNING, "他風車撤去で稼働復帰");

            // 5. 実クリック操作：通常空手クリックは点検のみ（ブレーキ不変）、スニーク空手クリックでブレーキ切替・研究未解放拒否
            ServerPlayer lockedPlayer = playerNear(level, millPos, false);
            lockedPlayer.setShiftKeyDown(true);
            rightClickBlock(level, lockedPlayer, millPos, Direction.NORTH, ItemStack.EMPTY);
            lockedPlayer.setShiftKeyDown(false);
            helper.assertTrue(!millBe.isBraked(), "研究未解放ではスニークブレーキ操作を拒否");

            ServerPlayer player = playerNear(level, millPos, true);
            // 通常空手クリックは点検のみでブレーキをかけない
            rightClickBlock(level, player, millPos, Direction.NORTH, ItemStack.EMPTY);
            helper.assertTrue(!millBe.isBraked() && shaftBe.status() == KineticStatus.RUNNING,
                    "通常空手クリックはブレーキを切り替えずに稼働点検できること");

            // スニーク空手右クリックで手動ブレーキON → 暴風中も停止＆摩耗ゼロ
            envRef.set(new MockEnv(0.0, -16.0, false, 101_325.0, 288.15));
            player.setShiftKeyDown(true);
            rightClickBlock(level, player, millPos, Direction.NORTH, ItemStack.EMPTY);
            player.setShiftKeyDown(false);
            helper.assertTrue(millBe.isBraked() && shaftBe.omegaRadS() == 0.0, "スニーク空手右クリックで手動ブレーキ停止");
            millBe.evaluateAndAdvance(level, 120.0);
            helper.assertTrue(millBe.sailWear() == 0.0 && !millBe.isSailDamaged(), "手動ブレーキ中は暴風摩耗ゼロ");

            // スニーク再クリックでブレーキ解除し、onScheduledTickの初回(dt=0)と多重発火抑止で即摩耗しないことを確認
            player.setShiftKeyDown(true);
            rightClickBlock(level, player, millPos, Direction.NORTH, ItemStack.EMPTY);
            player.setShiftKeyDown(false);
            helper.assertTrue(!millBe.isBraked(), "スニーク再クリックでブレーキ解除");
            millBe.onScheduledTick(level);
            millBe.onScheduledTick(level);
            helper.assertTrue(millBe.sailWear() == 0.0, "初回onScheduledTickおよび直後の多重発火で暴風摩耗が進まないこと");

            // 無保護暴風運転を240実秒継続 → 帆損傷停止（ブロック非消滅）
            millBe.evaluateAndAdvance(level, 240.0);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(millBe.isSailDamaged() && millBe.status() == KineticStatus.WORN_OUT && shaftBe.omegaRadS() == 0.0,
                    "無保護暴風240秒で帆損傷WORN_OUT停止");
            helper.assertTrue(level.getBlockState(millPos).is(KineticsContent.WINDMILL.get()), "帆損傷でもブロックは消滅しない");

            // fiber_cloth 右クリックで修理復帰
            ItemStack cloth = new ItemStack(PrimitiveContent.item("fiber_cloth"), 1);
            envRef.set(new MockEnv(0.0, -6.0, false, 101_325.0, 288.15));
            rightClickBlock(level, player, millPos, Direction.NORTH, cloth);
            helper.assertTrue(cloth.isEmpty() && !millBe.isSailDamaged() && millBe.sailWear() == 0.0, "fiber_clothで帆布修理");
            helper.assertTrue(shaftBe.status() == KineticStatus.RUNNING, "修理後に稼働復帰");

            // core:spring 右クリックで自動フェザリング組込 → 暴風で自動退避＆摩耗ゼロ
            ItemStack spring = new ItemStack(RelicContent.item("spring"), 1);
            rightClickBlock(level, player, millPos, Direction.NORTH, spring);
            helper.assertTrue(spring.isEmpty() && millBe.hasSpringGovernor(), "core:spring消費で自動フェザリング組込");
            envRef.set(new MockEnv(0.0, -16.0, false, 101_325.0, 288.15));
            millBe.evaluateAndAdvance(level, 240.0);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(millBe.evaluation().autoFeathered() && shaftBe.omegaRadS() == 0.0 && millBe.sailWear() == 0.0,
                    "spring組込時は暴風自動退避で摩耗ゼロ");

            // 6. NBT保存復元と撤去時のspringドロップ回収
            CompoundTag saved = millBe.saveWithoutMetadata(level.registryAccess());
            millBe.loadWithComponents(saved, level.registryAccess());
            helper.assertTrue(millBe.hasSpringGovernor(), "保存復元後もspring組込を保持");

            level.setBlock(millPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(millPos).inflate(2.0));
            boolean springDropped = drops.stream().anyMatch(e -> e.getItem().is(RelicContent.item("spring")));
            helper.assertTrue(springDropped, "風車撤去時に組み込んだcore:springが回収ドロップすること");
        } finally {
            NeoForge.EVENT_BUS.unregister(envListener);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierKinetics.MOD_ID, batch = "kinetics_252")
    public static void naturalPrimeMoverResearchUnlockAndMultiSourceChunkReconnect(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        bindSurfaceWater(level);
        KineticsWaterFixture.clear();

        BlockPos wheelPos = helper.absolutePos(new BlockPos(3, 5, 6));
        BlockPos shaftPos = wheelPos.south();
        BlockPos millPos = shaftPos.south();
        BlockPos lowerWater = wheelPos.below();

        Consumer<EnvironmentQuery> envListener = q -> {
            if (q.level() == level && (q.position().equals(millPos) || q.position().equals(wheelPos))) {
                q.provide(new EnvironmentSample(q.startTick(), q.endTick(), 24000L, 288.15,
                        101_325.0, 0.5, 0.0, 0.0, Optional.empty(), false, true, 0.0, 6.0));
            }
        };
        NeoForge.EVENT_BUS.addListener(envListener);

        try {
            // 1. 水車 + 軸 + 風車の複数原動機同時接続とチャンクアンロード→再構築
            var rawFluidBlock = NatureContent.fluids().get("raw_water").block().get().defaultBlockState();
            level.setBlock(lowerWater, rawFluidBlock, Block.UPDATE_ALL);
            KineticsWaterFixture.put(lowerWater.immutable(), ACTIVE_RIVER);

            level.setBlock(wheelPos, KineticsContent.WATERWHEEL.get().defaultBlockState().setValue(WaterwheelBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
            level.setBlock(shaftPos, KineticsContent.WOODEN_SHAFT.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
            level.setBlock(millPos, KineticsContent.WINDMILL.get().defaultBlockState().setValue(WindmillBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);

            var wheelBe = (WaterwheelBlockEntity) level.getBlockEntity(wheelPos);
            var shaftBe = (KineticBlockEntity) level.getBlockEntity(shaftPos);
            var millBe = (WindmillBlockEntity) level.getBlockEntity(millPos);
            wheelBe.evaluateNow(level);
            millBe.evaluateNow(level);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(shaftBe.status() == KineticStatus.RUNNING && Math.abs(shaftBe.omegaRadS()) > 1.5,
                    "水車と風車の同時接続で動力網が稼働");

            KineticNetworkManager.get(level).onChunkUnload(new ChunkPos(shaftPos));
            KineticNetworkManager.get(level).markTopologyDirty(shaftPos);
            KineticNetworkManager.get(level).flushNow();
            helper.assertTrue(shaftBe.status() == KineticStatus.RUNNING, "チャンクアンロード後の再構築で複数原動機網が復帰");

            // 2. 表流水域観測 + timber_board 製作実績による t1/natural_prime_movers 研究解放
            ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "ResearchObserver"));
            player.setPos(lowerWater.getX() + 0.5, lowerWater.getY() + 1.0, lowerWater.getZ() + 0.5);
            var team = TeamData.get(level.getServer()).ensurePersonalTeam(player);
            var progress = ResearchProgress.get(level.getServer());
            progress.unlock(team.id(), AshenFrontierCore.id("t1/rotary_fundamentals").toString());
            progress.unlock(team.id(), AshenFrontierCore.id("t1/power_transmission").toString());
            ResearchManager.report(player, AshenFrontierCore.id("kinetics_crafting"), "timber_board");
            player.tickCount = 100;
            NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(player));
            helper.assertTrue(
                    ResearchManager.isUnlocked(player, AshenFrontierCore.id("t1/natural_prime_movers")),
                    "表流水観測とtimber_board製作実績でt1/natural_prime_moversが解放されること");
        } finally {
            NeoForge.EVENT_BUS.unregister(envListener);
            KineticsWaterFixture.clear();
        }
        helper.succeed();
    }
}
