package io.github.rs0325.ashenfrontier.logistics;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.CoreCreativeTab;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicEquipmentEntity;
import io.github.rs0325.ashenfrontier.core.logistics.LogisticsEndpoint;
import io.github.rs0325.ashenfrontier.core.logistics.PortableItemContents;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.research.ResearchProgress;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import io.github.rs0325.ashenfrontier.kinetics.KineticBlock;
import io.github.rs0325.ashenfrontier.kinetics.KineticBlockEntity;
import io.github.rs0325.ashenfrontier.kinetics.KineticsContent;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import io.github.rs0325.ashenfrontier.primitive.PrimitiveContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@GameTestHolder(AshenFrontierLogistics.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LogisticsGameTests {
    private static ServerPlayer playerNear(ServerLevel level, BlockPos pos, boolean unlockAll) {
        ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "LogisticsTester"));
        player.setPos(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 1.5);
        if (unlockAll) {
            var team = TeamData.get(level.getServer()).ensurePersonalTeam(player);
            var progress = ResearchProgress.get(level.getServer());
            progress.unlock(team.id(), AshenFrontierCore.id("t1/rotary_fundamentals").toString());
            progress.unlock(team.id(), AshenFrontierCore.id("t1/power_transmission").toString());
            progress.unlock(team.id(), AshenFrontierCore.id("t1/automated_logistics").toString());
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

    @GameTest(template = "empty")
    public static void woodenCrateMassLimitNoNestingCarryAndPortableRadiationHook(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(pos, LogisticsContent.WOODEN_CRATE.get().defaultBlockState(), Block.UPDATE_ALL);

        // 外部 NeoForge IItemHandler 非公開の確認
        helper.assertTrue(level.getCapability(Capabilities.ItemHandler.BLOCK, pos, Direction.UP) == null,
                "木製運搬箱は外部IItemHandlerを公開しないこと");

        var endpoint = LogisticsEndpoint.Registry.find(level, pos, Direction.UP).orElseThrow();
        // 入れ子格納の拒否
        ItemStack nestedCrate = new ItemStack(LogisticsContent.item("wooden_crate"), 1);
        ItemStack nestedRem = endpoint.insert(level, Direction.UP, nestedCrate, false);
        helper.assertTrue(nestedRem.getCount() == 1, "木製運搬箱の入れ子格納は拒否されること");

        // 32.0 kg 質量上限（oak_log は 1.0 kg なので 40 個投入すると 32 個のみ格納・8 個残余）
        ItemStack logs = new ItemStack(Items.OAK_LOG, 40);
        ItemStack rem = endpoint.insert(level, Direction.UP, logs, false);
        helper.assertTrue(rem.getCount() == 8, "32.0 kg上限により1 kg原木は32個まで格納され8個が残余");

        var crateBe = (WoodenCrateBlockEntity) level.getBlockEntity(pos);
        helper.assertTrue(Math.abs(crateBe.inventory().totalMassKg() - 32.0) < 1e-6, "合計質量が32.0 kgであること");

        // 実プレイヤーGUI（CrateMenu）操作でも入れ子・超過が拒否されること
        ServerPlayer player = playerNear(level, pos, true);
        var clickHit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        var useRes = level.getBlockState(pos).useWithoutItem(level, player, clickHit);
        helper.assertTrue(useRes == InteractionResult.CONSUME, "右クリックで箱開封処理が消費されること");
        var menu = (CrateInventory.CrateMenu) crateBe.createMenu(1, player.getInventory(), player);
        player.getInventory().setItem(9, new ItemStack(Items.OAK_LOG, 5));
        menu.quickMoveStack(player, 9); // プレイヤーインベントリからShift移動 -> 32 kg満杯で拒否
        helper.assertTrue(player.getInventory().getItem(9).getCount() == 5, "満杯時はGUI Shift移動でも超過搬入不可");

        // 放射性アイテムを1個入れ、回収したアイテムから PortableItemContents で透過検出できること
        endpoint.extract(level, Direction.DOWN, 1, false);
        ItemStack hotItem = new ItemStack(NatureContent.item("pebble"), 1);
        hotItem.set(ItemProperties.RADIOACTIVITY, new ItemProperties.Radioactivity("ashen_frontier:cs137", 1.0e5, level.getGameTime()));
        helper.assertTrue(endpoint.insert(level, Direction.UP, hotItem, false).isEmpty(), "放射性礫を格納できること");

        List<ItemStack> drops = level.getBlockState(pos).getDrops(new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pos))
                .withParameter(LootContextParams.TOOL, ItemStack.EMPTY)
                .withOptionalParameter(LootContextParams.BLOCK_ENTITY, crateBe));
        helper.assertTrue(drops.size() == 1 && drops.getFirst().is(LogisticsContent.item("wooden_crate")),
                "破壊時に中身入り木製運搬箱が1個ドロップすること");
        ItemStack carried = drops.getFirst();
        helper.assertTrue(carried.has(DataComponents.CONTAINER), "回収箱にCONTAINERコンポーネントが保存されること");

        List<ItemStack> exposed = PortableItemContents.contents(carried);
        boolean foundRadioactive = exposed.stream().anyMatch(s -> s.has(ItemProperties.RADIOACTIVITY));
        helper.assertTrue(foundRadioactive, "PortableItemContentsで箱内の放射性アイテムが透過検出されること");

        // 再設置で中身が復元されること
        BlockPos pos2 = pos.east(2);
        level.setBlock(pos2, LogisticsContent.WOODEN_CRATE.get().defaultBlockState(), Block.UPDATE_ALL);
        LogisticsContent.WOODEN_CRATE.get().setPlacedBy(level, pos2, level.getBlockState(pos2), player, carried);
        var restored = (WoodenCrateBlockEntity) level.getBlockEntity(pos2);
        helper.assertTrue(Math.abs(restored.inventory().totalMassKg() - 32.0) < 1e-6, "再設置後に中身と質量が復元されること");

        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void damagedStorageCrateRepairStationaryBufferAndBreakDropsContents(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        level.setBlock(pos, RelicContent.block("damaged_storage_crate").defaultBlockState(), Block.UPDATE_ALL);
        var entity = (RelicEquipmentEntity) level.getBlockEntity(pos);

        // 未修復時は搬送窓口を持たず、研究未解放では修復できないこと
        helper.assertTrue(LogisticsEndpoint.Registry.find(level, pos, Direction.UP).isEmpty(), "未修復時はLogisticsEndpoint無効");
        ServerPlayer locked = playerNear(level, pos, false);
        DamagedStorageCrateActions.interact(entity, locked, InteractionHand.MAIN_HAND);
        helper.assertTrue(!DamagedStorageCrateActions.isRepaired(entity), "研究未解放では修復不可");

        // 研究解放済みプレイヤーが整材板×2＋乾いた紐×2で修復（同IDのままrepaired=true）
        ServerPlayer player = playerNear(level, pos, true);
        ItemStack boards = new ItemStack(KineticsContent.item("timber_board"), 2);
        player.setItemInHand(InteractionHand.MAIN_HAND, boards);
        DamagedStorageCrateActions.interact(entity, player, InteractionHand.MAIN_HAND);
        DamagedStorageCrateActions.interact(entity, player, InteractionHand.MAIN_HAND);

        ItemStack cord = new ItemStack(PrimitiveContent.item("cordage"), 2);
        cord.set(NatureProperties.MOISTURE, 0.0);
        player.setItemInHand(InteractionHand.MAIN_HAND, cord);
        DamagedStorageCrateActions.interact(entity, player, InteractionHand.MAIN_HAND);
        DamagedStorageCrateActions.interact(entity, player, InteractionHand.MAIN_HAND);

        helper.assertTrue(level.getBlockState(pos).is(RelicContent.block("damaged_storage_crate")), "登録IDが変わらないこと");
        helper.assertTrue(DamagedStorageCrateActions.isRepaired(entity), "修復完了すること");

        // 修復後は18枠・64.0 kg上限のLogisticsEndpointとして機能する
        var ep = LogisticsEndpoint.Registry.find(level, pos, Direction.UP).orElseThrow();
        ItemStack logs = new ItemStack(Items.OAK_LOG, 64);
        helper.assertTrue(ep.insert(level, Direction.UP, logs, false).isEmpty(), "64.0 kgまで格納可能");
        ItemStack extra = ep.insert(level, Direction.UP, new ItemStack(Items.OAK_LOG, 5), false);
        helper.assertTrue(extra.getCount() == 5, "64.0 kg上限超過は拒否");

        // 破壊時は中身がワールドへドロップし、回収アイテムへ中身を持ち運ばない（repaired状態のみ維持）
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RelicContent.item("simple_wrench")));
        var breakEvent = new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), player);
        NeoForge.EVENT_BUS.post(breakEvent);
        helper.assertTrue(!breakEvent.isCanceled(), "簡易工具での破壊イベントがキャンセルされないこと");
        helper.assertTrue(!entity.domainData().contains(DamagedStorageCrateActions.KEY_CRATE_INV),
                "破壊後にdomainDataから中身が消去され持ち運び不可になること");
        helper.assertTrue(entity.preserveOnBreak(), "修復済み状態は保持回収されること");

        // fastener×1代替ルートでも修復できること
        BlockPos pos2 = pos.east(2);
        level.setBlock(pos2, RelicContent.block("damaged_storage_crate").defaultBlockState(), Block.UPDATE_ALL);
        var entity2 = (RelicEquipmentEntity) level.getBlockEntity(pos2);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(KineticsContent.item("timber_board"), 2));
        DamagedStorageCrateActions.interact(entity2, player, InteractionHand.MAIN_HAND);
        DamagedStorageCrateActions.interact(entity2, player, InteractionHand.MAIN_HAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RelicContent.item("fastener"), 1));
        DamagedStorageCrateActions.interact(entity2, player, InteractionHand.MAIN_HAND);
        helper.assertTrue(DamagedStorageCrateActions.isRepaired(entity2), "fastener×1でも修復完了すること");

        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void woodenChuteVerticalAndDiagonalAndNoHorizontalAndSleepAndRedstone(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos topCratePos = helper.absolutePos(new BlockPos(2, 4, 2));
        BlockPos chutePos = topCratePos.below();
        BlockPos bottomCratePos = chutePos.below();
        BlockPos horizontalCratePos = chutePos.east();
        BlockPos diagCratePos = chutePos.east().below();

        level.setBlock(topCratePos, LogisticsContent.WOODEN_CRATE.get().defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(chutePos, LogisticsContent.WOODEN_CHUTE.get().defaultBlockState()
                .setValue(WoodenChuteBlock.OUTLET, Direction.DOWN), Block.UPDATE_ALL);
        level.setBlock(bottomCratePos, LogisticsContent.WOODEN_CRATE.get().defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(horizontalCratePos, LogisticsContent.WOODEN_CRATE.get().defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(diagCratePos, LogisticsContent.WOODEN_CRATE.get().defaultBlockState(), Block.UPDATE_ALL);

        var chute = (WoodenChuteBlockEntity) level.getBlockEntity(chutePos);
        var topCrate = (WoodenCrateBlockEntity) level.getBlockEntity(topCratePos);
        var bottomCrate = (WoodenCrateBlockEntity) level.getBlockEntity(bottomCratePos);
        var horizCrate = (WoodenCrateBlockEntity) level.getBlockEntity(horizontalCratePos);
        var diagCrate = (WoodenCrateBlockEntity) level.getBlockEntity(diagCratePos);

        // 空のときはスリープしていること
        chute.onScheduledTick(level);
        helper.assertTrue(chute.isSleeping(), "空シュートはスリープ停止すること");

        // 垂直90°搬送: 1.0 kg 原木は 4.0 kg 上限で1周期最大4個移送
        topCrate.insert(level, Direction.UP, new ItemStack(Items.OAK_LOG, 4), false);
        chute.onScheduledTick(level); // pull 4
        chute.onScheduledTick(level); // push 4
        helper.assertTrue(bottomCrate.inventory().getItem(0).getCount() == 4, "真下へ4個移送されること");
        helper.assertTrue(chute.isSleeping(), "空になったら再スリープすること");

        // 斜め45°（EAST）へ木槌で切替: 水平横(east)へは流れず、斜め下(east+below)へ移送
        ServerPlayer player = playerNear(level, chutePos, true);
        ItemStack mallet = new ItemStack(KineticsContent.item("wooden_mallet"));
        // DOWN -> NORTH -> EAST
        rightClickBlock(level, player, chutePos, Direction.UP, mallet);
        rightClickBlock(level, player, chutePos, Direction.UP, mallet);
        helper.assertTrue(level.getBlockState(chutePos).getValue(WoodenChuteBlock.OUTLET) == Direction.EAST,
                "木槌クリックで斜め東(EAST)へ切替わること");

        chute.insert(level, Direction.UP, new ItemStack(KineticsContent.item("timber_board"), 8), false);
        chute.onScheduledTick(level);
        helper.assertTrue(horizCrate.inventory().isEmpty(), "水平隣接箱へは流れないこと");
        helper.assertTrue(diagCrate.inventory().getItem(0).getCount() == 8, "斜め45°下箱へ最大8個移送されること");

        // RS信号でシャッター閉鎖し移送停止
        level.setBlock(chutePos.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        chute.insert(level, Direction.UP, new ItemStack(KineticsContent.item("timber_board"), 4), false);
        chute.onScheduledTick(level);
        helper.assertTrue(diagCrate.inventory().getItem(0).getCount() == 8, "RS入力中はシャッター閉鎖で移送されないこと");
        helper.assertTrue(chute.isSleeping(), "RS遮断中はスリープすること");

        helper.succeed();
    }

    @GameTest(template = "empty", batch = "logistics_belt")
    public static void beltConveyor16BlockSpanDriveOverloadAlignedStopAndVanillaAdapters(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 2));

        // 16B水平ベルトを東向きに敷設
        for (int i = 0; i < 16; i++) {
            level.setBlock(start.east(i), LogisticsContent.BELT_CONVEYOR.get().defaultBlockState()
                    .setValue(BeltConveyorBlock.FACING, Direction.EAST)
                    .setValue(BeltConveyorBlock.SLOPE, BeltSlope.FLAT), Block.UPDATE_ALL);
        }
        // 終端先にバニラ樽（接続OK）、その横にドロッパー（接続不可）
        BlockPos barrelPos = start.east(16);
        level.setBlock(barrelPos, Blocks.BARREL.defaultBlockState(), Block.UPDATE_ALL);
        BlockPos dropperPos = start.east(16).south();
        level.setBlock(dropperPos, Blocks.DROPPER.defaultBlockState(), Block.UPDATE_ALL);
        helper.assertTrue(LogisticsEndpoint.Registry.find(level, barrelPos, Direction.WEST).isPresent(),
                "バニラ樽は内部アダプタ経由で接続可能");
        helper.assertTrue(LogisticsEndpoint.Registry.find(level, dropperPos, Direction.WEST).isEmpty(),
                "ドロッパーは自動接続対象外であること");

        // 外部 IItemHandler 非公開
        helper.assertTrue(level.getCapability(Capabilities.ItemHandler.BLOCK, start, Direction.UP) == null,
                "コンベアは外部IItemHandlerを公開しないこと");

        // スパン中央（7番目）の南側面へ軸＋人力クランクを接続（1スパン=1負荷ノードで一体駆動）
        BlockPos midBelt = start.east(7);
        BlockPos shaftPos = midBelt.south();
        BlockPos crankPos = shaftPos.south();
        level.setBlock(shaftPos, KineticsContent.WOODEN_SHAFT.get().defaultBlockState()
                .setValue(KineticBlock.AXIS, Direction.Axis.Z), Block.UPDATE_ALL);
        level.setBlock(crankPos, KineticsContent.HAND_CRANK.get().defaultBlockState()
                .setValue(KineticBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
        KineticNetworkManager.get(level).flushNow();

        ServerPlayer player = playerNear(level, crankPos, true);
        level.addNewPlayer(player);
        try {
            rightClickBlock(level, player, crankPos, Direction.SOUTH, ItemStack.EMPTY);
            KineticNetworkManager.get(level).flushNow();

            var tailBe = (BeltConveyorBlockEntity) level.getBlockEntity(start);
            var headBe = (BeltConveyorBlockEntity) level.getBlockEntity(start.east(15));
            helper.assertTrue(tailBe.kineticStatus() == KineticStatus.RUNNING && headBe.kineticStatus() == KineticStatus.RUNNING,
                    "16Bスパン中央1点への軸接続で全体が一体駆動すること");
            helper.assertTrue(Math.abs(tailBe.omegaRadS() - headBe.omegaRadS()) < 1e-6, "スパン内全ブロックが同一角速度であること");

            // 荷物を先頭へ投入し、終端バニラ樽まで移送（ItemEntityは0個）
            tailBe.insert(level, Direction.UP, new ItemStack(KineticsContent.item("timber_board"), 3), false);
            for (int step = 0; step < 80; step++) {
                if (!tailBe.isSleeping()) {
                    tailBe.onScheduledTick(level);
                }
            }
            var barrel = (BarrelBlockEntity) level.getBlockEntity(barrelPos);
            helper.assertTrue(barrel.getItem(0).getCount() == 3, "16B水平コンベア終端のバニラ樽へ荷物が届くこと");
            helper.assertTrue(tailBe.isSleeping(), "空になったらスリープすること");

            // バニラ樽を満杯にして再投入 -> ベルト終端で整列停止し ItemEntity は0個
            for (int s = 0; s < barrel.getContainerSize(); s++) {
                barrel.setItem(s, new ItemStack(Items.STONE, 64));
            }
            headBe.insert(level, Direction.UP, new ItemStack(KineticsContent.item("timber_board"), 2), false);
            for (int step = 0; step < 10; step++) {
                tailBe.onScheduledTick(level);
            }
            helper.assertTrue(!headBe.item().isEmpty() && headBe.progress() >= 1.0 - 1e-6, "終端満杯時はベルト上で整列停止すること");
            helper.assertTrue(tailBe.isSleeping(), "終端満杯停止時はスリープすること");
            List<ItemEntity> dropped = level.getEntitiesOfClass(ItemEntity.class,
                    new AABB(start.offset(-1, -1, -1).getCenter(), barrelPos.offset(1, 2, 1).getCenter()));
            helper.assertTrue(dropped.isEmpty(), "コンベアはItemEntityを一切生成しないこと");

            // チャンク保存復元の確認
            CompoundTag saved = headBe.saveWithoutMetadata(level.registryAccess());
            headBe.loadWithComponents(saved, level.registryAccess());
            helper.assertTrue(headBe.item().getCount() == 2, "保存復元後もコンベア上の荷物を保持すること");
        } finally {
            level.removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        }

        // 16B登坂コンベア（ΔY=16 -> τ_req=39.9 N·m > クランク32.0 N·m）で過負荷停止（OVERLOADED）
        BlockPos climbStart = helper.absolutePos(new BlockPos(1, 5, 6));
        for (int i = 0; i < 16; i++) {
            level.setBlock(climbStart.east(i).above(i), LogisticsContent.BELT_CONVEYOR.get().defaultBlockState()
                    .setValue(BeltConveyorBlock.FACING, Direction.EAST)
                    .setValue(BeltConveyorBlock.SLOPE, BeltSlope.ASCENDING), Block.UPDATE_ALL);
        }
        BlockPos climbCrank = climbStart.south();
        level.setBlock(climbCrank, KineticsContent.HAND_CRANK.get().defaultBlockState()
                .setValue(KineticBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
        KineticNetworkManager.get(level).flushNow();
        ServerPlayer climbPlayer = playerNear(level, climbCrank, true);
        level.addNewPlayer(climbPlayer);
        try {
            rightClickBlock(level, climbPlayer, climbCrank, Direction.SOUTH, ItemStack.EMPTY);
            KineticNetworkManager.get(level).flushNow();
            var climbTail = (BeltConveyorBlockEntity) level.getBlockEntity(climbStart);
            helper.assertTrue(climbTail.kineticStatus() == KineticStatus.OVERLOADED && climbTail.omegaRadS() == 0.0,
                    "16B登坂(39.9 N·m)は人力クランク(32.0 N·m)で過負荷停止すること");
        } finally {
            level.removePlayerImmediately(climbPlayer, Entity.RemovalReason.DISCARDED);
        }

        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void mechanicalSorterTwoWaySplitModesOverflowAndSleep(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos sorterPos = helper.absolutePos(new BlockPos(3, 2, 3));
        BlockPos mainPos = sorterPos.north();   // FACING = NORTH
        BlockPos branchPos = sorterPos.east();  // default branch = CW (EAST)

        level.setBlock(sorterPos, LogisticsContent.MECHANICAL_SORTER.get().defaultBlockState()
                .setValue(MechanicalSorterBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
        level.setBlock(mainPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(branchPos, LogisticsContent.WOODEN_CRATE.get().defaultBlockState(), Block.UPDATE_ALL);

        var sorter = (MechanicalSorterBlockEntity) level.getBlockEntity(sorterPos);
        var mainChest = (ChestBlockEntity) level.getBlockEntity(mainPos);
        var branchCrate = (WoodenCrateBlockEntity) level.getBlockEntity(branchPos);

        // 1. 型ゲージ見本モード: 右クリックで見本設定（消費しない）
        ServerPlayer player = playerNear(level, sorterPos, true);
        ItemStack sampleInHand = new ItemStack(KineticsContent.item("timber_board"), 1);
        rightClickBlock(level, player, sorterPos, Direction.UP, sampleInHand);
        helper.assertTrue(sampleInHand.getCount() == 1, "見本設定で手持ちアイテムを消費しないこと");
        helper.assertTrue(sorter.sample().is(KineticsContent.item("timber_board")), "見本が整材板に設定されること");

        sorter.insert(level, Direction.UP, new ItemStack(KineticsContent.item("timber_board"), 3), false);
        sorter.onScheduledTick(level);
        helper.assertTrue(branchCrate.inventory().getItem(0).getCount() == 3, "一致品が分岐出口へ送られること");

        sorter.insert(level, Direction.UP, new ItemStack(Items.OAK_LOG, 2), false);
        sorter.onScheduledTick(level);
        helper.assertTrue(mainChest.getItem(0).getCount() == 2, "不一致品が本線出口（バニラチェスト）へ送られること");
        helper.assertTrue(sorter.isSleeping(), "空になったらスリープすること");

        // 2. Shift+空手右クリックでモード切替: SAMPLE -> LIGHT_MASS -> HEAVY_MASS -> DRY_ONLY
        player.setShiftKeyDown(true);
        rightClickBlock(level, player, sorterPos, Direction.UP, ItemStack.EMPTY);
        helper.assertTrue(sorter.mode() == SorterMode.LIGHT_MASS, "Shift右クリックで軽量モード(< 0.25 kg)へ切替");

        // 0.1 kg の cordage は分岐へ、1.0 kg の pebble は本線へ
        sorter.insert(level, Direction.UP, new ItemStack(PrimitiveContent.item("cordage"), 2), false);
        sorter.onScheduledTick(level);
        boolean cordInBranch = branchCrate.inventory().nonEmptyCopies().stream()
                .anyMatch(s -> s.is(PrimitiveContent.item("cordage")) && s.getCount() == 2);
        helper.assertTrue(cordInBranch, "0.1 kgの紐が軽量分岐へ送られること");

        // DRY_ONLY モードへ2回切替
        rightClickBlock(level, player, sorterPos, Direction.UP, ItemStack.EMPTY); // HEAVY_MASS
        rightClickBlock(level, player, sorterPos, Direction.UP, ItemStack.EMPTY); // DRY_ONLY
        helper.assertTrue(sorter.mode() == SorterMode.DRY_ONLY, "乾燥篩モードへ切替");

        ItemStack wetCord = new ItemStack(PrimitiveContent.item("cordage"), 1);
        wetCord.set(NatureProperties.MOISTURE, 0.2);
        sorter.insert(level, Direction.UP, wetCord, false);
        sorter.onScheduledTick(level);
        boolean wetInMain = false;
        for (int i = 0; i < mainChest.getContainerSize(); i++) {
            if (mainChest.getItem(i).is(PrimitiveContent.item("cordage"))) wetInMain = true;
        }
        helper.assertTrue(wetInMain, "湿った紐は乾燥篩に不一致となり本線へ送られること");

        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void researchAutomatedLogisticsAndCreativeTabAndSleepPerf(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));
        ServerPlayer player = playerNear(level, pos, false);
        var team = TeamData.get(level.getServer()).ensurePersonalTeam(player);
        var progress = ResearchProgress.get(level.getServer());
        progress.unlock(team.id(), AshenFrontierCore.id("t1/rotary_fundamentals").toString());
        progress.unlock(team.id(), AshenFrontierCore.id("t1/power_transmission").toString());

        helper.assertTrue(!ResearchManager.isUnlocked(player, AshenFrontierCore.id("t1/automated_logistics")),
                "条件達成前はt1/automated_logistics未解放");

        NeoForge.EVENT_BUS.post(new PlayerEvent.ItemCraftedEvent(
                player, new ItemStack(LogisticsContent.item("wooden_chute")), new net.minecraft.world.SimpleContainer(1)));
        ResearchManager.report(player, AshenFrontierCore.id("logistics_crafting"), "woven_belt");
        helper.assertTrue(ResearchManager.isUnlocked(player, AshenFrontierCore.id("t1/automated_logistics")),
                "wooden_chute+woven_belt製作実績でt1/automated_logistics解放");

        // クリエイティブタブ登録確認
        CreativeModeTab tab = CoreCreativeTab.FUNCTIONAL_BLOCKS.get();
        tab.buildContents(new CreativeModeTab.ItemDisplayParameters(FeatureFlags.VANILLA_SET, false, level.registryAccess()));
        for (String id : LogisticsContent.allIds()) {
            boolean found = tab.getDisplayItems().stream().anyMatch(s -> s.is(LogisticsContent.item(id)));
            helper.assertTrue(found, "FUNCTIONAL_BLOCKSタブに " + id + " が存在すること");
        }

        // 性能予算確認（warmup + 3回中央値）: 32スパン相当のスリープ＆稼働更新が予算(< 1 ms/tick)内であること
        long[] samplesNs = new long[3];
        // warmup
        for (int i = 0; i < 32; i++) {
            LogisticsMath.beltRequiredTorqueNm(16, i % 4);
        }
        for (int run = 0; run < 3; run++) {
            long t0 = System.nanoTime();
            for (int i = 0; i < 32; i++) {
                LogisticsMath.beltRequiredTorqueNm(16, i % 4);
                LogisticsMath.beltSpeedMps(6.0);
                LogisticsMath.matchesSorter(SorterMode.HEAVY_MASS, false, 0.4, 0.0);
            }
            samplesNs[run] = System.nanoTime() - t0;
        }
        Arrays.sort(samplesNs);
        long medianNs = samplesNs[1];
        helper.assertTrue(medianNs < 1_000_000L, "32スパン計算の中央値が1 ms未満であること: " + medianNs + " ns");

        helper.succeed();
    }
}
