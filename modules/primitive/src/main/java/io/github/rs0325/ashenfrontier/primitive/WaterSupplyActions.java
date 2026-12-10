package io.github.rs0325.ashenfrontier.primitive;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicEquipmentBlock;
import io.github.rs0325.ashenfrontier.core.catalog.RelicEquipmentEntity;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceKey;
import io.github.rs0325.ashenfrontier.core.water.WaterTransfers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/** #110の遺物ポンプ同ID修復、水源観察、濃縮残水の安全廃棄、ツールチップを接続する。 */
public final class WaterSupplyActions {
    private WaterSupplyActions() {}

    static void register() {
        NeoForge.EVENT_BUS.addListener(WaterSupplyActions::onRightClickBlock);
        // coreのWaterInteraction（NORMAL）より先に処理し、水辺越しでも濃縮残水を安全廃棄できるようにする
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, WaterSupplyActions::onRightClickItem);
        NeoForge.EVENT_BUS.addListener(WaterSupplyActions::onBreakBlock);
        NeoForge.EVENT_BUS.addListener(WaterSupplyActions::onTooltip);
    }

    static void registerRelicHooks() {
        RelicEquipmentBlock.registerTickHandler(RelicContent.block("damaged_hand_pump"), HandPumpLogic::work);
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        var state = event.getLevel().getBlockState(event.getPos());
        var block = state.getBlock();
        if (block instanceof HandPumpBlock || block instanceof RainCollectorBlock
                || block instanceof SolarStillBlock || block instanceof FuelStillBlock) {
            event.setUseBlock(TriState.TRUE);
            return;
        }
        if (state.is(RelicContent.block("damaged_hand_pump"))) {
            if (event.getEntity() instanceof ServerPlayer player
                    && event.getLevel().getBlockEntity(event.getPos()) instanceof RelicEquipmentEntity entity) {
                interactDamagedPump(entity, player, event.getHand());
            }
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
            return;
        }
        // 水域/井戸候補の観察（t0/water_supplyの研究条件）
        if (event.getHand() == InteractionHand.MAIN_HAND && event.getEntity() instanceof ServerPlayer player
                && event.getItemStack().isEmpty()) {
            ServerLevel server = player.serverLevel();
            boolean found = hasWaterSource(server, event.getPos());
            if (!found) {
                var eye = player.getEyePosition();
                var end = eye.add(player.getViewVector(1).scale(player.blockInteractionRange()));
                var hit = server.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.SOURCE_ONLY, player));
                found = hit.getType() == HitResult.Type.BLOCK && hasWaterSource(server, hit.getBlockPos());
            }
            if (found) {
                boolean alreadyUnlocked = ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/water_supply"));
                ResearchManager.report(player, AshenFrontierCore.id("water_event"), "water_source_observed");
                if (!alreadyUnlocked) {
                    player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.observe_water_source"));
                }
            }
        }
    }

    private static void onBreakBlock(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || event.getPlayer().isCreative()) return;
        if (!event.getState().is(RelicContent.block("damaged_hand_pump"))) return;
        if (!(level.getBlockEntity(event.getPos()) instanceof RelicEquipmentEntity entity)) return;
        HandPumpLogic.clearSession(entity);
        if (entity.preserveOnBreak()) return;
        // 途中修復で投入済みの乾いた部材を返却する
        var data = entity.domainData();
        double x = event.getPos().getX() + 0.5, y = event.getPos().getY() + 0.5, z = event.getPos().getZ() + 0.5;
        if (data.getBoolean("repair_cordage")) {
            Containers.dropItemStack(level, x, y, z, new ItemStack(PrimitiveContent.item("cordage")));
        }
        if (data.getBoolean("repair_cloth")) {
            Containers.dropItemStack(level, x, y, z, new ItemStack(PrimitiveContent.item("fiber_cloth")));
        }
    }

    private static boolean hasWaterSource(ServerLevel level, BlockPos pos) {
        return WaterTransfers.inspect(level, pos, WaterSourceKey.Kind.SURFACE).definition().isPresent()
                || WaterTransfers.inspect(level, pos, WaterSourceKey.Kind.AQUIFER).definition().isPresent();
    }

    /** 既存damaged_hand_pumpの同ID修復（乾いた紐1＋乾いた使用可能な繊維布1）および修復後の揚水操作。 */
    static void interactDamagedPump(RelicEquipmentEntity entity, ServerPlayer player, InteractionHand hand) {
        var data = entity.domainData();
        if (data.getBoolean("repaired")) {
            HandPumpLogic.interact(entity, player, hand);
            return;
        }
        if (HandPumpLogic.resolveIntake(player.serverLevel(), entity.getBlockPos()).isPresent()) {
            ResearchManager.report(player, AshenFrontierCore.id("water_event"), "water_source_observed");
        }
        if (!ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/water_supply"))) {
            player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.research_required"));
            return;
        }
        var held = player.getItemInHand(hand);
        boolean dry = held.getOrDefault(NatureProperties.MOISTURE.get(), 0.0) == 0;
        boolean changed = false;
        if (held.is(PrimitiveContent.item("cordage")) && !data.getBoolean("repair_cordage")) {
            if (!dry) {
                player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.pump_repair_requirements"));
                return;
            }
            data.putBoolean("repair_cordage", true);
            if (!player.isCreative()) held.shrink(1);
            changed = true;
        } else if (held.is(PrimitiveContent.item("fiber_cloth")) && !data.getBoolean("repair_cloth")) {
            if (!dry || !PrimitiveToolItem.usable(held)) {
                player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.pump_repair_requirements"));
                return;
            }
            data.putBoolean("repair_cloth", true);
            if (!player.isCreative()) held.shrink(1);
            changed = true;
        }
        if (data.getBoolean("repair_cordage") && data.getBoolean("repair_cloth")) {
            data.putBoolean("repaired", true);
            player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.pump_repaired"));
        } else if (changed) {
            player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.pump_repair_progress",
                    data.getBoolean("repair_cordage") ? 1 : 0, data.getBoolean("repair_cloth") ? 1 : 0));
        } else {
            player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.pump_repair_requirements"));
        }
        entity.setChanged();
    }

    /** 容器で持ち出した濃縮残水の安全廃棄（Shift右クリックで空にし、世界へ水源を作らない）。 */
    private static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        var stack = event.getItemStack();
        if (!Boolean.TRUE.equals(stack.get(NatureProperties.CONCENTRATED_RESIDUE.get()))) return;
        if (!event.getEntity().isShiftKeyDown()) return;
        if (event.getEntity() instanceof ServerPlayer player) {
            stack.set(RelicProperties.CONTENT_MASS, 0.0);
            stack.remove(NatureProperties.CONCENTRATED_RESIDUE);
            player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.residue_disposed"));
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    private static void onTooltip(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        if (Boolean.TRUE.equals(stack.get(NatureProperties.CONCENTRATED_RESIDUE.get()))) {
            event.getToolTip().add(Component.translatable("tooltip.ashen_frontier.concentrated_residue"));
        }
        if (stack.is(RelicContent.item("damaged_hand_pump"))) {
            var data = stack.get(DataComponents.BLOCK_ENTITY_DATA);
            if (data != null && data.copyTag().getCompound("domain_data").getBoolean("repaired")) {
                event.getToolTip().add(Component.translatable("tooltip.ashen_frontier.repaired_hand_pump"));
            }
        }
    }
}
