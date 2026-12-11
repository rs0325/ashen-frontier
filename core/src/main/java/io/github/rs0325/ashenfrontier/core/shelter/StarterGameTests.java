package io.github.rs0325.ashenfrontier.core.shelter;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.research.ResearchProgress;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.NeoForge;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ClientInformation;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.UUID;

@GameTestHolder(AshenFrontierCore.MOD_ID)
@PrefixGameTestTemplate(false)
public final class StarterGameTests {
    private static final Shelter.Location LOCATION=new Shelter.Location("earth_002","starter-test",
            BlockPos.ZERO,BlockPos.ZERO,BlockPos.ZERO);

    @GameTest(template="empty",templateNamespace=AshenFrontierCore.MOD_ID)
    public static void twoPlayersLateArrivalAndRepeatedRequests(GameTestHelper helper) {
        var first=player(helper,"starter1",UUID.randomUUID());
        var second=player(helper,"starter2",UUID.randomUUID());
        int total=StarterPackage.data().items().stream().mapToInt(StarterPackage.Entry::count).sum();
        helper.assertTrue(Shelter.claim(first,LOCATION,-1)==total,"1人目の配布が不足しています");
        helper.assertTrue(Shelter.claim(second,LOCATION,-1)==total,"2人目が共有在庫の影響を受けました");
        for(int i=0;i<4;i++)helper.assertTrue(Shelter.claim(first,LOCATION,-1)==0,"連続要求で二重に配布しました");
        var late=player(helper,"starter-late",UUID.randomUUID());
        helper.assertTrue(Shelter.claim(late,LOCATION,-1)==total,"後入りへ初期物資を配れません");
        var ledger=StarterLedger.get(helper.getLevel().getServer());
        for(var p:java.util.List.of(first,second,late)) {
            helper.assertTrue(ledger.received(p.getUUID(),1,"water")==15&&ledger.received(p.getUUID(),1,"rations")==10,"UUID別の量が不正です");
            for(var stack:p.getInventory().items)if(!stack.isEmpty()) {
                if(stack.has(FoodProperties.CROP_SPECIES)||stack.has(ItemProperties.ROT)||stack.has(RelicProperties.CONTENT_MASS))
                    helper.assertTrue(stack.get(FoodProperties.ORIGIN)!=null,"食品・水・種子の根由来がありません");
                if(stack.has(FoodProperties.EVIDENCE))helper.assertTrue(stack.get(FoodProperties.EVIDENCE).origin().state()
                        ==io.github.rs0325.ashenfrontier.core.food.FoodOrigin.State.CONFIRMED,"由来が未確認です");
            }
        }
        helper.succeed();
    }

    @GameTest(template="empty",templateNamespace=AshenFrontierCore.MOD_ID)
    public static void fullPartialSaveDeathAndTransferDoNotReset(GameTestHelper helper) throws Exception {
        var first=player(helper,"starter-full",UUID.randomUUID());
        for(int i=0;i<first.getInventory().items.size();i++)first.getInventory().setItem(i,new ItemStack(Items.COBBLESTONE,64));
        helper.assertTrue(Shelter.claim(first,LOCATION,-1)==0,"満杯時に受領を確定しました");
        var ledger=StarterLedger.get(first.server);
        var saved=ledger.save(new net.minecraft.nbt.CompoundTag(),helper.getLevel().registryAccess());
        var restored=StarterLedger.load(saved,helper.getLevel().registryAccess());
        helper.assertTrue(restored.received(first.getUUID(),1,"water")==0,"未受領を保存できません");
        // 1枠だけ空け、部分受領の残りを次回へ残す。
        first.getInventory().setItem(0,ItemStack.EMPTY);
        helper.assertTrue(Shelter.claim(first,LOCATION,-1)==15,"収納可能な水15個以外も受領しました");
        helper.assertTrue(Shelter.claim(first,LOCATION,-1)==0,"満杯への再要求で配布しました");
        var replacement=player(helper,"starter-reborn",first.getUUID());
        NeoForge.EVENT_BUS.post(new PlayerEvent.Clone(replacement,first,true));
        var teams=TeamData.get(first.server);
        var owner=player(helper,"starter-team",UUID.randomUUID());
        teams.ensurePersonalTeam(first);teams.ensurePersonalTeam(owner);
        teams.invite(owner.getUUID(),first.getUUID());
        helper.assertTrue(ResearchManager.acceptTeam(first.server,first.getUUID()),"別チームへ移籍できません");
        int expected=StarterPackage.data().items().stream().mapToInt(StarterPackage.Entry::count).sum()-15;
        helper.assertTrue(Shelter.claim(replacement,LOCATION,-1)==expected,"死亡・移籍で受領済みの水を再配布しました");
        first.server.overworld().getDataStorage().save();
        net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
        var folder=first.server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("data");
        var storage=new net.minecraft.world.level.storage.DimensionDataStorage(folder.toFile(),
                net.minecraft.util.datafix.DataFixers.getDataFixer(),helper.getLevel().registryAccess());
        var disk=storage.get(new net.minecraft.world.level.saveddata.SavedData.Factory<>(
                ()->{throw new AssertionError("受領履歴を初期化しません");},StarterLedger::load,null),StarterLedger.ID);
        helper.assertTrue(disk!=null,"標準SavedDataを実ファイルから復元できません");
        for(var entry:StarterPackage.data().items())helper.assertTrue(disk.received(first.getUUID(),1,entry.key())==entry.count(),"保存復元後の受領量が変わりました");
        first.server.overworld().getDataStorage().set(StarterLedger.ID,disk);
        helper.assertTrue(Shelter.claim(replacement,LOCATION,-1)==0,"ストレージの再読込みで再配布しました");
        var restart=System.getProperty("ashen_frontier.starterRestartFile");
        if(restart!=null) {
            var file=java.nio.file.Path.of(restart);java.nio.file.Files.createDirectories(file.getParent());
            java.nio.file.Files.writeString(file,first.getUUID()+"\n"+folder.toAbsolutePath()+"\n",java.nio.charset.StandardCharsets.UTF_8);
        }
        helper.succeed();
    }

    @GameTest(template="empty",templateNamespace=AshenFrontierCore.MOD_ID)
    public static void documentsRemainReadableAfterLossAndNewTeam(GameTestHelper helper) {
        var p=player(helper,"starter-docs",UUID.randomUUID());
        Shelter.claim(p,LOCATION,-1);
        p.getInventory().clearContent();
        var data=TeamData.get(p.server);
        ResearchManager.leaveTeam(p);
        data.ensurePersonalTeam(p);
        Shelter.read(p);
        var team=data.ensurePersonalTeam(p);
        var known=ResearchProgress.get(p.server).knowledge(team.id());
        helper.assertTrue(known.contains("ashen_frontier:field_manual")&&known.contains("ashen_frontier:shelter_operations"),"移籍後に必須知識を再閲覧できません");
        helper.assertTrue(Shelter.claim(p,LOCATION,-1)==0,"資料紛失で物資まで再配布しました");
        Shelter.read(p);
        helper.assertTrue(known.equals(ResearchProgress.get(p.server).knowledge(team.id())),"再閲覧で知識が変わりました");
        helper.succeed();
    }

    @GameTest(template="empty",templateNamespace=AshenFrontierCore.MOD_ID)
    public static void issuedFoodKeepsItsClockAndPendingFoodStartsOnce(GameTestHelper helper) {
        var p=player(helper,"starter-food",UUID.randomUUID());
        var clock=p.server.getWorldData().overworldData();
        long before=p.level().getGameTime();
        try {
            for(int i=0;i<p.getInventory().items.size();i++)p.getInventory().setItem(i,new ItemStack(Items.STONE,64));
            helper.assertTrue(Shelter.claim(p,LOCATION,-1)==0,"満杯時に食品を受領しました");
            // 既存の食品時計の20tick量子化に合わせて受領時刻を選ぶ。
            long firstAt=12_000_000L+ItemProperties.TIME_STEP_TICKS*Math.floorDiv(before,ItemProperties.TIME_STEP_TICKS);
            clock.setGameTime(firstAt);
            helper.assertTrue(p.level().getGameTime()==firstAt,"初回受領前のゲーム時間が進んでいません");
            p.getInventory().clearContent();
            int total=StarterPackage.data().items().stream().mapToInt(StarterPackage.Entry::count).sum();
            helper.assertTrue(Shelter.claim(p,LOCATION,-1)==total,"保留した初期物資の受領量が不正です");
            var foods=p.getInventory().items.stream().filter(stack->stack.has(ItemProperties.ROT)).map(ItemStack::copy).toList();
            helper.assertTrue(foods.size()==2,"缶詰と保存食を受領できません");
            var ledger=StarterLedger.get(p.server);
            helper.assertTrue(ledger.received(p.getUUID(),StarterPackage.data().version(),"cans")==4
                    &&ledger.received(p.getUUID(),StarterPackage.data().version(),"rations")==10,"食品の受領数量が不正です");
            for(var food:foods) {
                helper.assertTrue(food.getCount()==(food.is(RelicContent.item("canned_food"))?4:10),"初回受領した食品の実数量が不正です");
                var rot=food.get(ItemProperties.ROT);
                helper.assertTrue(rot.createdAt()==firstAt&&rot.lastCalculatedAt()==firstAt&&rot.referenceSeconds()==0,"食品の時計が初回受領時刻と一致しません");
                helper.assertTrue(food.has(FoodProperties.ORIGIN)&&food.has(FoodProperties.EVIDENCE),"初回受領した食品の由来がありません");
            }
            long retryAt=firstAt+24_000L;
            clock.setGameTime(retryAt);
            helper.assertTrue(p.level().getGameTime()==retryAt,"再要求前のゲーム時間が進んでいません");
            helper.assertTrue(Shelter.claim(p,LOCATION,-1)==0,"時間経過後の再要求で二重に受領しました");
            for(var issued:foods) {
                var current=p.getInventory().items.stream().filter(stack->stack.is(issued.getItem())).toList();
                helper.assertTrue(current.size()==1&&current.getFirst().getCount()==issued.getCount(),"再要求で食品の量が変わりました");
                var food=current.getFirst();
                helper.assertTrue(issued.get(ItemProperties.ROT).equals(food.get(ItemProperties.ROT)),"再要求で受領済み食品を若返らせました");
                helper.assertTrue(issued.get(FoodProperties.ORIGIN).equals(food.get(FoodProperties.ORIGIN))
                        &&issued.get(FoodProperties.EVIDENCE).equals(food.get(FoodProperties.EVIDENCE)),"再要求で受領済み食品の由来を変更しました");
            }
            helper.succeed();
        } finally {clock.setGameTime(before);}
    }

    @GameTest(template="empty",templateNamespace=AshenFrontierCore.MOD_ID)
    public static void queuedConcurrentRequestsCommitOnlyOnce(GameTestHelper helper) {
        var p=player(helper,"starter-race",UUID.randomUUID());
        var accepted=new java.util.concurrent.atomic.AtomicInteger();
        var jobs=java.util.stream.IntStream.range(0,2).mapToObj(i->java.util.concurrent.CompletableFuture.runAsync(
                ()->p.server.execute(()->accepted.addAndGet(Shelter.claim(p,LOCATION,-1))))).toList();
        jobs.forEach(java.util.concurrent.CompletableFuture::join);
        helper.runAfterDelay(3,()->{
            int total=StarterPackage.data().items().stream().mapToInt(StarterPackage.Entry::count).sum();
            helper.assertTrue(accepted.get()==total,"同時に届いた要求で受領が重複しました");
            helper.succeed();
        });
    }

    @GameTest(template="empty",templateNamespace=AshenFrontierCore.MOD_ID)
    public static void zeroAndFourBuildingLootMultipliersDoNotChangePackage(GameTestHelper helper) throws Exception {
        var field=io.github.rs0325.ashenfrontier.core.config.CoreConfig.class.getDeclaredField("LIFE_SUPPORT_LOOT_MULTIPLIER");
        field.setAccessible(true);
        var setting=(net.neoforged.neoforge.common.ModConfigSpec.DoubleValue)field.get(null);
        double before=setting.get();
        try {
            for(double value:new double[]{0,4}) {
                setting.set(value);
                var p=player(helper,"starter-loot",UUID.randomUUID());
                Shelter.claim(p,LOCATION,-1);
                var ledger=StarterLedger.get(p.server);
                helper.assertTrue(ledger.received(p.getUUID(),1,"water")==15&&ledger.received(p.getUUID(),1,"cans")==4
                        &&ledger.received(p.getUUID(),1,"rations")==10,"建物loot倍率が初期配布へ適用されました: "+value);
            }
        } finally {setting.set(before);}
        helper.succeed();
    }

    @GameTest(template="empty",templateNamespace=AshenFrontierCore.MOD_ID)
    public static void loginPendingMenuAndDefaultRespawnUseRegisteredFloor(GameTestHelper helper) throws Exception {
        var level=helper.getLevel();
        var feet=helper.absolutePos(new BlockPos(2,2,2));
        var chest=feet.offset(2,0,0);
        var docs=feet.offset(-1,0,0);
        level.setBlock(feet.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
        level.setBlock(feet,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),3);
        level.setBlock(feet.above(),net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),3);
        level.setBlock(chest,net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState(),3);
        level.setBlock(docs.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
        level.setBlock(docs,net.minecraft.world.level.block.Blocks.OAK_SIGN.defaultBlockState(),3);
        var place=new Shelter.Location("earth_002","menu-test",feet,chest,docs);
        Shelter.locations(l->l==level?place:null);
        try {
            var p=player(helper,"starter-menu",UUID.randomUUID());
            for(int i=0;i<p.getInventory().items.size();i++)p.getInventory().setItem(i,new ItemStack(Items.STONE,64));
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(p));
            helper.assertTrue(p.position().distanceTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(feet))<.01,"初回が安全な地下床ではありません");
            var event=new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock(p,InteractionHand.MAIN_HAND,chest,
                    new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(chest),net.minecraft.core.Direction.NORTH,chest,false));
            NeoForge.EVENT_BUS.post(event);
            helper.assertTrue(event.isCanceled()&&p.containerMenu!=p.inventoryMenu,"未受領欄を開けません");
            helper.assertTrue(!p.containerMenu.getSlot(1).getItem().has(ItemProperties.ROT),"未発行の表示品を食品の実在庫にしました");
            p.getInventory().setItem(0,ItemStack.EMPTY);
            p.containerMenu.clicked(0,0,net.minecraft.world.inventory.ClickType.PICKUP,p);
            helper.assertTrue(p.getInventory().getItem(0).getCount()==15&&p.containerMenu.getCarried().isEmpty(),"未受領の表示アイテムを直接持ち出しました");
            p.containerMenu.clicked(0,0,net.minecraft.world.inventory.ClickType.PICKUP,p);
            helper.assertTrue(p.getInventory().getItem(0).getCount()==15,"同じ表示枠を二度受領しました");
            p.containerMenu.clicked(54,0,net.minecraft.world.inventory.ClickType.PICKUP,p);
            helper.assertTrue(p.containerMenu.getCarried().getCount()==15,"所持品の通常整理を妨げました");
            p.containerMenu.clicked(1,0,net.minecraft.world.inventory.ClickType.PICKUP,p);
            helper.assertTrue(StarterLedger.get(p.server).received(p.getUUID(),1,"cans")==0,"カーソル品の戻し先を初期配布で塞ぎました");
            p.containerMenu.clicked(54,0,net.minecraft.world.inventory.ClickType.PICKUP,p);
            helper.assertTrue(p.containerMenu.getCarried().isEmpty(),"所持品の整理でカーソルへ物品を残しました");
            var reading=new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock(p,InteractionHand.MAIN_HAND,docs,
                    new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(docs),net.minecraft.core.Direction.NORTH,docs,false));
            NeoForge.EVENT_BUS.post(reading);
            helper.assertTrue(reading.isCanceled()&&level.getBlockState(docs).is(net.minecraft.world.level.block.Blocks.OAK_SIGN)
                    &&p.getInventory().items.stream().noneMatch(s->s.has(RelicProperties.DOCUMENT)),"固定資料の閲覧が標識または物品を消費しました");
            p.setPos(feet.getX()+8,feet.getY()+4,feet.getZ());
            var vanilla=new net.minecraft.world.level.portal.DimensionTransition(level,p.position(),net.minecraft.world.phys.Vec3.ZERO,0,0,
                    net.minecraft.world.level.portal.DimensionTransition.DO_NOTHING);
            var respawn=new net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent(p,vanilla,false);
            NeoForge.EVENT_BUS.post(respawn);
            helper.assertTrue(respawn.getDimensionTransition().pos().equals(net.minecraft.world.phys.Vec3.atBottomCenterOf(feet)),"既定の復活が地下床へ戻りません");
            p.setRespawnPosition(level.dimension(),feet.offset(3,0,3),0,false,false);
            var bed=new net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent(p,vanilla,false);
            NeoForge.EVENT_BUS.post(bed);
            helper.assertTrue(bed.getDimensionTransition()==vanilla,"有効な個人ベッドの復活位置を上書きしました");
            var missing=new net.minecraft.world.level.portal.DimensionTransition(level,p.position(),net.minecraft.world.phys.Vec3.ZERO,0,0,true,
                    net.minecraft.world.level.portal.DimensionTransition.DO_NOTHING);
            var broken=new net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent(p,missing,false);
            NeoForge.EVENT_BUS.post(broken);
            helper.assertTrue(broken.getDimensionTransition().pos().equals(net.minecraft.world.phys.Vec3.atBottomCenterOf(feet))&&!broken.copyOriginalSpawnPosition(),"破損ベッドの既定復活/記録を引き継いでしまいました");
            level.setBlock(feet.below(),net.minecraft.world.level.block.Blocks.SMOOTH_STONE_SLAB.defaultBlockState(),3);
            helper.assertTrue(!Shelter.teleport(p),"半段上に0.5B浮く救済位置を受け入れました");
            level.setBlock(feet.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
            helper.assertTrue(Shelter.teleport(p),"安全な地下床へ移動できません");
            level.setBlock(chest,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
            var wall=new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock(p,InteractionHand.MAIN_HAND,chest,
                    new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(chest),net.minecraft.core.Direction.NORTH,chest,false));
            NeoForge.EVENT_BUS.post(wall);
            helper.assertTrue(!wall.isCanceled(),"受取箱のない普通の壁で操作を消費しました");
        } finally {Shelter.locations(l->null);}
        helper.succeed();
    }

    @GameTest(template="empty",templateNamespace=AshenFrontierCore.MOD_ID)
    public static void rescueCommandReturnsPlayerToBedOrShelter(GameTestHelper helper) throws Exception {
        var level=helper.getLevel();
        var shelterPos=helper.absolutePos(new BlockPos(2,2,2));
        var bedPos=helper.absolutePos(new BlockPos(6,2,6));
        var awayPos=helper.absolutePos(new BlockPos(12,6,12));
        level.setBlock(shelterPos.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
        level.setBlock(shelterPos,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),3);
        level.setBlock(shelterPos.above(),net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),3);
        for(int dx=-1;dx<=2;dx++)for(int dz=-1;dz<=1;dz++) {
            var pos=bedPos.offset(dx,0,dz);
            level.setBlock(pos.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),3);
            level.setBlock(pos,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),3);
            level.setBlock(pos.above(),net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),3);
        }
        var place=new Shelter.Location("earth_002","rescue-test",shelterPos,shelterPos.east(),shelterPos.west());
        Shelter.locations(l->l==level?place:null);
        try {
            var p=player(helper,"rescue-player",UUID.randomUUID());
            var dispatcher=p.server.getCommands().getDispatcher();

            // 1) ベッドなし（権限0） -> 既定復活地点のシェルター床へ戻る
            p.setRespawnPosition(level.dimension(),null,0,false,false);
            p.setPos(awayPos.getX()+.5,awayPos.getY(),awayPos.getZ()+.5);
            int noBed=dispatcher.execute("rescue",p.createCommandSourceStack().withPermission(0));
            helper.assertTrue(noBed==1,"権限0で/rescueを実行できません");
            helper.assertTrue(p.position().distanceTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(shelterPos))<.01,
                    "ベッドなしの/rescueでシェルター床へ戻りません: "+p.position());

            // 2) 有効なベッドあり（権限0） -> ベッドの安全な復活位置へ戻る
            level.setBlock(bedPos,net.minecraft.world.level.block.Blocks.RED_BED.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.BedBlock.FACING,net.minecraft.core.Direction.EAST)
                    .setValue(net.minecraft.world.level.block.BedBlock.PART,net.minecraft.world.level.block.state.properties.BedPart.FOOT),3);
            level.setBlock(bedPos.east(),net.minecraft.world.level.block.Blocks.RED_BED.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.BedBlock.FACING,net.minecraft.core.Direction.EAST)
                    .setValue(net.minecraft.world.level.block.BedBlock.PART,net.minecraft.world.level.block.state.properties.BedPart.HEAD),3);
            p.setRespawnPosition(level.dimension(),bedPos,0,false,false);
            p.setPos(awayPos.getX()+.5,awayPos.getY(),awayPos.getZ()+.5);
            int withBed=dispatcher.execute("rescue",p.createCommandSourceStack().withPermission(0));
            helper.assertTrue(withBed==1,"ベッドありで/rescueを実行できません");
            helper.assertTrue(p.position().distanceTo(net.minecraft.world.phys.Vec3.atCenterOf(bedPos))<2.5
                    &&p.position().distanceTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(shelterPos))>2.0,
                    "ベッドありの/rescueでベッド付近へ戻りません: "+p.position());

            // 3) ベッド破壊後（権限0） -> シェルター床へフォールバックする
            level.setBlock(bedPos,net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),3);
            level.setBlock(bedPos.east(),net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),3);
            p.setPos(awayPos.getX()+.5,awayPos.getY(),awayPos.getZ()+.5);
            int brokenBed=dispatcher.execute("rescue",p.createCommandSourceStack().withPermission(0));
            helper.assertTrue(brokenBed==1,"ベッド破壊後の/rescueを実行できません");
            helper.assertTrue(p.position().distanceTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(shelterPos))<.01,
                    "ベッド破壊後の/rescueでシェルター床へ戻りません: "+p.position());

            // 4) 旧/ashenfrontier rescue サブコマンドは削除されている
            var root=dispatcher.getRoot().getChild("ashenfrontier");
            helper.assertTrue(root==null||root.getChild("rescue")==null,"旧/ashenfrontier rescueコマンドが残っています");
        } finally {Shelter.locations(l->null);}
        helper.succeed();
    }

    private static ServerPlayer player(GameTestHelper helper,String name,UUID id) {
        var p=new ServerPlayer(helper.getLevel().getServer(),helper.getLevel(),new GameProfile(id,name),ClientInformation.createDefault());
        new ServerGamePacketListenerImpl(p.server,new Connection(PacketFlow.SERVERBOUND),p,
                CommonListenerCookie.createInitial(p.getGameProfile(),false)) {
            @Override public void send(Packet<?> packet) {}
            @Override public void send(Packet<?> packet, PacketSendListener listener) {}
            @Override public boolean hasChannel(net.minecraft.resources.ResourceLocation channel) {return false;}
        };
        p.setGameMode(GameType.SURVIVAL);
        return p;
    }
}
