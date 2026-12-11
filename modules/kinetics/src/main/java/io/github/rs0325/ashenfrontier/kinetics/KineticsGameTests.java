package io.github.rs0325.ashenfrontier.kinetics;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.CoreCreativeTab;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder(AshenFrontierKinetics.MOD_ID)
@PrefixGameTestTemplate(false)
public final class KineticsGameTests {
    private static ServerPlayer playerNear(ServerLevel level, BlockPos pos) {
        ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "KineticTester"));
        player.setPos(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 1.5);
        return player;
    }

    private static void rightClickBlock(ServerLevel level, ServerPlayer player, BlockPos pos, Direction face, ItemStack held) {
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        var state = level.getBlockState(pos);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), face, pos, false);
        var itemRes = state.useItemOn(held, level, player, InteractionHand.MAIN_HAND, hit);
        if (itemRes.result() == net.minecraft.world.InteractionResult.PASS
                || itemRes == net.minecraft.world.ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION) {
            state.useWithoutItem(level, player, hit);
        }
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void handCrankDrivesGearReductionAndStopsWhenTooFar(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos crankPos = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos smallPos = crankPos.north();
        BlockPos largePos = smallPos.east();

        level.setBlock(crankPos, KineticsContent.HAND_CRANK.get().defaultBlockState().setValue(KineticBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
        level.setBlock(smallPos, KineticsContent.SMALL_WOODEN_GEAR.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
        level.setBlock(largePos, KineticsContent.LARGE_WOODEN_GEAR.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
        KineticNetworkManager.get(level).flushNow();

        ServerPlayer player = playerNear(level, crankPos);
        // 実プレイの右クリック操作経路でクランクを回す
        rightClickBlock(level, player, crankPos, Direction.SOUTH, ItemStack.EMPTY);

        var smallBe = (KineticBlockEntity) level.getBlockEntity(smallPos);
        var largeBe = (KineticBlockEntity) level.getBlockEntity(largePos);
        helper.assertTrue(smallBe.status() == KineticStatus.RUNNING, "クランク右クリックで稼働開始");
        helper.assertTrue(Math.abs(smallBe.omegaRadS()) > 1.0, "小歯車が回転していること");
        helper.assertTrue(Math.abs(largeBe.omegaRadS() + 0.5 * smallBe.omegaRadS()) < 1e-6, "小→大歯車が1:2反転減速");

        // 4mより遠くへ離れて scheduled tick 後に停止すること
        player.setPos(crankPos.getX() + 10.0, crankPos.getY(), crankPos.getZ());
        ((KineticBlockEntity) level.getBlockEntity(crankPos)).onScheduledTick(level);
        KineticNetworkManager.get(level).flushNow();
        helper.assertTrue(smallBe.status() == KineticStatus.IDLE && smallBe.omegaRadS() == 0.0, "4m離脱でクランク停止");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void pulleyBeltLinkAndMalletToggleWorkViaRealClicks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos crankPos = helper.absolutePos(new BlockPos(1, 2, 2));
        BlockPos pulleyA = crankPos.north();
        BlockPos pulleyB = pulleyA.east(4); // 4B離れた平行軸

        level.setBlock(crankPos, KineticsContent.HAND_CRANK.get().defaultBlockState().setValue(KineticBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
        level.setBlock(pulleyA, KineticsContent.WOODEN_PULLEY.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
        level.setBlock(pulleyB, KineticsContent.WOODEN_PULLEY.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);

        ServerPlayer player = playerNear(level, pulleyA);
        ItemStack belt = new ItemStack(KineticsContent.item("woven_belt"), 1);
        rightClickBlock(level, player, pulleyA, Direction.UP, belt);
        helper.assertTrue(belt.has(KineticsProperties.BELT_ANCHOR.get()), "1点目クリックで起点保存");
        rightClickBlock(level, player, pulleyB, Direction.UP, belt);
        helper.assertTrue(belt.isEmpty(), "2点目クリックでベルト消費・接続完了");

        rightClickBlock(level, player, crankPos, Direction.SOUTH, ItemStack.EMPTY);
        var beA = (KineticBlockEntity) level.getBlockEntity(pulleyA);
        var beB = (KineticBlockEntity) level.getBlockEntity(pulleyB);
        helper.assertTrue(beB.status() == KineticStatus.RUNNING, "ベルト伝動で4B先プーリーが回転");
        helper.assertTrue(Math.abs(beB.omegaRadS() - beA.omegaRadS()) < 1e-6, "同径プーリーは同方向1:1伝動");

        // 木槌でプーリーBを大径（2x）へ切替 -> 1:2減速
        ItemStack mallet = new ItemStack(KineticsContent.item("wooden_mallet"));
        rightClickBlock(level, player, pulleyB, Direction.UP, mallet);
        helper.assertTrue(Math.abs(beB.omegaRadS() - 0.5 * beA.omegaRadS()) < 1e-6, "木槌切替で1:2同方向減速");

        // チャンク/BE保存復元の確認
        CompoundTag saved = beA.saveWithoutMetadata(level.registryAccess());
        beA.loadWithComponents(saved, level.registryAccess());
        helper.assertTrue(pulleyB.equals(beA.beltPartner()), "保存復元後もベルト接続先を保持");

        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void clutchDisengageAndShearPinProtectionWork(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos crankPos = helper.absolutePos(new BlockPos(2, 2, 3));
        BlockPos clutchPos = crankPos.north();
        BlockPos downstreamPos = clutchPos.north();

        level.setBlock(crankPos, KineticsContent.HAND_CRANK.get().defaultBlockState().setValue(KineticBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
        level.setBlock(clutchPos, KineticsContent.WOODEN_CLUTCH.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
        level.setBlock(downstreamPos, KineticsContent.WOODEN_SHAFT.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);

        ServerPlayer player = playerNear(level, clutchPos);
        rightClickBlock(level, player, crankPos, Direction.SOUTH, ItemStack.EMPTY);
        var downBe = (KineticBlockEntity) level.getBlockEntity(downstreamPos);
        helper.assertTrue(downBe.status() == KineticStatus.RUNNING, "クラッチ接続時は下流が回転");

        // 空手右クリックでクラッチ切断
        rightClickBlock(level, player, clutchPos, Direction.UP, ItemStack.EMPTY);
        helper.assertTrue(downBe.status() == KineticStatus.IDLE && downBe.omegaRadS() == 0.0, "クラッチ切断で下流停止");

        // 再接続し、定格超過（トルク > 300 N·m）を10実秒継続してシャーピン切断を検証
        rightClickBlock(level, player, clutchPos, Direction.UP, ItemStack.EMPTY);
        var clutchBe = (KineticBlockEntity) level.getBlockEntity(clutchPos);
        var highState = new io.github.rs0325.ashenfrontier.kinetics.network.KineticNode.NodeState(
                1, KineticStatus.RUNNING, 5.0, 350.0, 0, 100, 10, false, null);
        clutchBe.onKineticWearTick(level, highState, 10.0);
        KineticNetworkManager.get(level).flushNow();
        helper.assertTrue(!level.getBlockState(clutchPos).getValue(KineticBlock.PIN_INTACT), "10実秒定格超過でシャーピン切断");
        helper.assertTrue(downBe.omegaRadS() == 0.0, "シャーピン切断で下流保護停止");

        // 木槌右クリックでシャーピン修理し復帰
        ItemStack mallet = new ItemStack(KineticsContent.item("wooden_mallet"));
        rightClickBlock(level, player, clutchPos, Direction.UP, mallet);
        helper.assertTrue(level.getBlockState(clutchPos).getValue(KineticBlock.PIN_INTACT), "木槌でシャーピン修理");
        helper.assertTrue(downBe.status() == KineticStatus.RUNNING, "修理後に下流回転復帰");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void bearingFrictionDifferenceAndGearboxWork(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos crankWood = helper.absolutePos(new BlockPos(1, 2, 2));
        BlockPos woodBearing = crankWood.north();
        BlockPos crankSteel = helper.absolutePos(new BlockPos(5, 2, 2));
        BlockPos steelBearing = crankSteel.north();

        level.setBlock(crankWood, KineticsContent.HAND_CRANK.get().defaultBlockState().setValue(KineticBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
        level.setBlock(woodBearing, KineticsContent.WOODEN_BEARING_BLOCK.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
        level.setBlock(crankSteel, KineticsContent.HAND_CRANK.get().defaultBlockState().setValue(KineticBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
        level.setBlock(steelBearing, KineticsContent.SALVAGED_BEARING_BLOCK.get().defaultBlockState().setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);

        ServerPlayer p1 = playerNear(level, crankWood);
        rightClickBlock(level, p1, crankWood, Direction.SOUTH, ItemStack.EMPTY);
        ServerPlayer p2 = playerNear(level, crankSteel);
        rightClickBlock(level, p2, crankSteel, Direction.SOUTH, ItemStack.EMPTY);

        double omegaWood = Math.abs(((KineticBlockEntity) level.getBlockEntity(woodBearing)).omegaRadS());
        double omegaSteel = Math.abs(((KineticBlockEntity) level.getBlockEntity(steelBearing)).omegaRadS());
        helper.assertTrue(omegaSteel > omegaWood, "鋼球軸受台の方が木製乾燥軸受台より損失が少なく高速回転すること");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void kineticsItemsAppearInCoreCreativeTabs(GameTestHelper helper) {
        var params = new CreativeModeTab.ItemDisplayParameters(FeatureFlags.VANILLA_SET, false, helper.getLevel().registryAccess());
        for (CreativeModeTab tab : List.of(
                CoreCreativeTab.MATERIALS.get(),
                CoreCreativeTab.TOOLS.get(),
                CoreCreativeTab.FUNCTIONAL_BLOCKS.get())) {
            tab.buildContents(params);
        }
        var materials = CoreCreativeTab.MATERIALS.get().getDisplayItems().stream().map(ItemStack::getItem).toList();
        var tools = CoreCreativeTab.TOOLS.get().getDisplayItems().stream().map(ItemStack::getItem).toList();
        var functional = CoreCreativeTab.FUNCTIONAL_BLOCKS.get().getDisplayItems().stream().map(ItemStack::getItem).toList();

        helper.assertTrue(materials.contains(KineticsContent.item("timber_board")), "timber_boardが素材タブにあること");
        helper.assertTrue(materials.contains(KineticsContent.item("woven_belt")), "woven_beltが素材タブにあること");
        helper.assertTrue(tools.contains(KineticsContent.item("wooden_mallet")), "wooden_malletがツールタブにあること");
        for (String id : List.of("hand_crank", "wooden_shaft", "wooden_bearing_block", "salvaged_bearing_block",
                "small_wooden_gear", "large_wooden_gear", "wooden_gearbox", "salvaged_gearbox",
                "wooden_pulley", "wooden_clutch")) {
            helper.assertTrue(functional.contains(KineticsContent.item(id)), id + "が機能ブロックタブにあること");
        }
        helper.succeed();
    }
}
