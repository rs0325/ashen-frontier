package io.github.rs0325.ashenfrontier.core.equipment;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.function.Supplier;

/** 手部位（HANDS）1スロットのAttachment管理と着脱操作。 */
public final class HandEquipment {
    private static final DeferredRegister<AttachmentType<?>> TYPES =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, AshenFrontierCore.MOD_ID);

    public static final Supplier<AttachmentType<ItemStack>> ATTACHMENT = TYPES.register("hand_equipment",
            () -> AttachmentType.builder(() -> ItemStack.EMPTY)
                    .serialize(ItemStack.OPTIONAL_CODEC)
                    .build());

    private HandEquipment() {}

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
        modBus.addListener(HandEquipmentSync::register);
        modBus.addListener(HandEquipmentAction::register);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) sync(player);
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) sync(player);
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerRespawnEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) sync(player);
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.Clone event) -> {
            if (!event.isWasDeath() || event.getEntity().level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) {
                ItemStack previous = event.getOriginal().getData(ATTACHMENT.get());
                event.getEntity().setData(ATTACHMENT.get(), previous.isEmpty() ? ItemStack.EMPTY : previous.copy());
            }
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, (LivingDropsEvent event) -> {
            if (!(event.getEntity() instanceof ServerPlayer player)) return;
            if (player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) return;
            ItemStack worn = player.getData(ATTACHMENT.get());
            if (worn.isEmpty()) return;
            event.getDrops().add(new ItemEntity(player.level(), player.getX(), player.getY(), player.getZ(), worn.copy()));
            clear(player);
        });
    }

    /** プレイヤーの手部位装備のコピーを返す。未装着時は ItemStack.EMPTY。 */
    public static ItemStack get(Player player) {
        return player.getData(ATTACHMENT.get()).copy();
    }

    /** サーバー権威で手部位装備を設定し、本人クライアントへ同期する。 */
    public static void set(ServerPlayer player, ItemStack stack) {
        ItemStack previous = player.getData(ATTACHMENT.get()).copy();
        ItemStack stored = stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
        player.setData(ATTACHMENT.get(), stored);
        sync(player);
        if (!ItemStack.isSameItemSameComponents(previous, stored)) {
            NeoForge.EVENT_BUS.post(new HandEquipmentChangedEvent(player, previous, stored.copy()));
        }
    }

    /** サーバー権威で手部位装備を空にする。 */
    public static void clear(ServerPlayer player) {
        set(player, ItemStack.EMPTY);
    }

    public static void sync(ServerPlayer player) {
        if (player.connection != null) {
            PacketDistributor.sendToPlayer(player, new HandEquipmentSync(player.getData(ATTACHMENT.get())));
        }
    }

    /** 手持ちのHANDS装備を右クリックで即装着・交換する。 */
    public static InteractionResultHolder<ItemStack> equipOrSwap(Level level, Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        if (EquipmentProfile.get(held).filter(p -> p.slot() == EquipmentProfile.Slot.HANDS).isEmpty()) {
            return InteractionResultHolder.pass(held);
        }
        if (player instanceof ServerPlayer serverPlayer) {
            ItemStack previous = get(serverPlayer);
            ItemStack toEquip = held.copyWithCount(1);
            set(serverPlayer, toEquip);
            if (held.getCount() == 1) {
                player.setItemInHand(hand, previous);
            } else {
                held.shrink(1);
                if (!previous.isEmpty() && !player.getInventory().add(previous)) {
                    player.drop(previous, false);
                }
            }
            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.PLAYERS, 1.0f, 1.0f);
        }
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide());
    }
}
