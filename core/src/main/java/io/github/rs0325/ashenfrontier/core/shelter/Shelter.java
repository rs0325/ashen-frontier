package io.github.rs0325.ashenfrontier.core.shelter;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SignBlock;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import java.util.Set;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.util.function.Function;

/** worldから固定地点だけを受け取り、個人配布と資料の再閲覧を所有する。 */
public final class Shelter {
    public record Location(String mapVersion, String manifest, BlockPos spawn, BlockPos supplies, BlockPos documents) {}
    private static Function<ServerLevel, Location> provider = level -> null;
    private Shelter() {}

    /** 対応しないdimension/生成器ではnullを返す。位置・版の決定はworldの責務。 */
    public static void locations(Function<ServerLevel, Location> locations) { provider = locations; }
    public static Location location(ServerLevel level) { return provider.apply(level); }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(Shelter::use);
        NeoForge.EVENT_BUS.addListener(Shelter::login);
        NeoForge.EVENT_BUS.addListener(Shelter::respawn);
        NeoForge.EVENT_BUS.addListener(Shelter::beforeStart);
    }

    private static void beforeStart(ServerAboutToStartEvent event) {
        var path = event.getServer().getWorldPath(LevelResource.ROOT).resolve("data/" + StarterLedger.ID + ".dat");
        if (!Files.exists(path)) return;
        try {
            StarterLedger.load(NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap()).getCompound("data"),
                    event.getServer().registryAccess());
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("受領履歴を読めないため初期物資の再配布を止めます", e);
        }
    }

    private static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var place = location(player.serverLevel());
        if (place == null) return;
        if(StarterLedger.get(player.server).register(player.getUUID(),StarterPackage.data().version())&&!teleport(player))
            player.sendSystemMessage(Component.translatable("shelter.ashen_frontier.unsafe"));
        claim(player, place, -1);
        player.sendSystemMessage(Component.translatable("shelter.ashen_frontier.welcome"));
    }

    private static void respawn(PlayerRespawnPositionEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer player))return;
        var original=event.getOriginalDimensionTransition();
        if(player.getRespawnPosition()!=null&&!original.missingRespawnBlock())return;
        var level=player.server.overworld();var place=location(level);
        if(place==null||!safeFloor(level,place.spawn()))return;
        event.setDimensionTransition(new DimensionTransition(level,Vec3.atBottomCenterOf(place.spawn()),Vec3.ZERO,
                0,0,original.missingRespawnBlock(),original.postDimensionTransition()));
    }

    /** 初回・既定復活・救済を同じ地下床へ接続する。個人の有効なベッド復活は変えない。 */
    public static boolean teleport(ServerPlayer player) {
        var level=player.server.overworld();
        var place=location(level);
        if(place==null)return false;
        var pos=place.spawn();
        if(!safeFloor(level,pos))return false;
        player.teleportTo(level,pos.getX()+.5,pos.getY(),pos.getZ()+.5,Set.of(),0,0);
        player.fallDistance=0;
        return true;
    }

    private static boolean safeFloor(ServerLevel level,BlockPos pos) {
        level.getChunkAt(pos);
        var body=new AABB(pos.getX()+.2,pos.getY(),pos.getZ()+.2,
                pos.getX()+.8,pos.getY()+1.8,pos.getZ()+.8);
        var support=level.getBlockState(pos.below()).getCollisionShape(level,pos.below()).move(pos.getX(),pos.getY()-1,pos.getZ());
        var soles=Shapes.create(new AABB(body.minX,body.minY-.0001,body.minZ,body.maxX,body.minY,body.maxZ));
        return level.noCollision(body)&&!Shapes.joinIsNotEmpty(soles,support,BooleanOp.ONLY_FIRST);
    }

    private static void use(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getHand() != InteractionHand.MAIN_HAND) return;
        var place = location(player.serverLevel());
        if (place == null) return;
        var block=player.level().getBlockState(event.getPos()).getBlock();
        if (event.getPos().equals(place.supplies())&&block==Blocks.CHEST&&!player.isShiftKeyDown()) {
            player.openMenu(new MenuProvider() {
                @Override public Component getDisplayName() { return Component.translatable("shelter.ashen_frontier.pending"); }
                @Override public AbstractContainerMenu createMenu(int id, Inventory inventory, Player owner) {
                    return new ReceiptMenu(id, inventory, place);
                }
            });
        } else if (event.getPos().equals(place.documents())&&block instanceof SignBlock&&!player.isShiftKeyDown()) read(player);
        else return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    public static void read(ServerPlayer player) {
        for (var entry : StarterPackage.data().items()) if (entry.document() != null)
            ResearchManager.reportKnowledge(player, AshenFrontierCore.id(entry.document()));
        player.sendSystemMessage(Component.translatable("shelter.ashen_frontier.instructions"));
    }

    /** 資料だけを救済する。初回の未受領資料を渡した場合も、同じ受領履歴へ確定する。 */
    public static int reissueDocuments(ServerPlayer player) {
        var place=location(player.server.overworld());
        if(place==null)return 0;
        read(player);
        var data=StarterPackage.data();var ledger=StarterLedger.get(player.server);int accepted=0;
        for(var entry:data.items())if(entry.document()!=null) {
            var id=AshenFrontierCore.id(entry.document());
            boolean held=false;
            for(int i=0;i<player.getInventory().getContainerSize();i++)held|=id.equals(player.getInventory().getItem(i).get(RelicProperties.DOCUMENT));
            if(held)continue;
            var stack=StarterPackage.issue(entry,place,player.getUUID(),player.level().getGameTime());
            player.getInventory().add(stack);
            if(stack.isEmpty()) {
                accepted++;
                if(ledger.received(player.getUUID(),data.version(),entry.key())<entry.count())
                    ledger.receive(player.getUUID(),data.version(),entry.key(),1);
            }
        }
        player.inventoryMenu.broadcastChanges();
        return accepted;
    }

    /** サーバースレッド上で実際に収納できた数だけ受領確定する。slot=-1は全枠。 */
    public static int claim(ServerPlayer player, Location place, int slot) {
        if(!player.server.isSameThread())throw new IllegalStateException("初期配布はサーバースレッドで確定してください");
        var data = StarterPackage.data();
        var ledger = StarterLedger.get(player.server);
        int accepted = 0;
        for (int i = 0; i < data.items().size(); i++) {
            if (slot != -1 && slot != i) continue;
            var entry = data.items().get(i);
            int pending = entry.count() - ledger.received(player.getUUID(), data.version(), entry.key());
            if (pending <= 0) continue;
            var stack = StarterPackage.issue(entry, place, player.getUUID(), player.level().getGameTime());
            stack.setCount(pending);
            player.getInventory().add(stack);
            int count = pending - stack.getCount();
            ledger.receive(player.getUUID(), data.version(), entry.key(), count);
            accepted += count;
            if (count > 0 && entry.document() != null)
                ResearchManager.reportKnowledge(player, AshenFrontierCore.id(entry.document()));
        }
        player.inventoryMenu.broadcastChanges();
        return accepted;
    }

    private static final class ReceiptMenu extends ChestMenu {
        private final ServerPlayer owner;
        private final Location place;
        private final SimpleContainer pending;

        ReceiptMenu(int id, Inventory inventory, Location place) {
            this(id, inventory, place, new SimpleContainer(27));
        }
        private ReceiptMenu(int id, Inventory inventory, Location place, SimpleContainer pending) {
            super(MenuType.GENERIC_9x3, id, inventory, pending, 3);
            owner = (ServerPlayer) inventory.player;
            this.place = place;
            this.pending = pending;
            refresh();
        }
        private void refresh() {
            var data = StarterPackage.data();
            var ledger = StarterLedger.get(owner.server);
            for (int i = 0; i < data.items().size(); i++) {
                var entry = data.items().get(i);
                int count = entry.count() - ledger.received(owner.getUUID(), data.version(), entry.key());
                var stack = count <= 0 ? ItemStack.EMPTY : StarterPackage.prototype(entry);
                if (!stack.isEmpty()) stack.setCount(count);
                pending.setItem(i, stack);
            }
            broadcastChanges();
        }
        @Override public boolean stillValid(Player player) {
            return player == owner && place.equals(location(owner.serverLevel()))
                    && place.supplies().distToCenterSqr(player.position()) <= 64;
        }
        @Override public void clicked(int slot, int button, ClickType type, Player player) {
            if (player != owner || !stillValid(player)) return;
            if(slot>=27&&slot<slots.size()&&(type==ClickType.PICKUP||type==ClickType.SWAP)) {
                super.clicked(slot,button,type,player);
                return;
            }
            if(slot<0||slot>=StarterPackage.data().items().size())return;
            if(!getCarried().isEmpty()) {
                owner.displayClientMessage(Component.translatable("shelter.ashen_frontier.cursor"),true);
                return;
            }
            if (type == ClickType.PICKUP || type == ClickType.QUICK_MOVE) {
                if(claim(owner, place, slot)==0&&!pending.getItem(slot).isEmpty())
                    owner.displayClientMessage(Component.translatable("shelter.ashen_frontier.no_room"),true);
                refresh();
            }
        }
        @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
    }
}
