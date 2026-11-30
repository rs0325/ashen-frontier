package io.github.rs0325.ashenfrontier.core.water;

import io.github.rs0325.ashenfrontier.core.catalog.NatureCatalog;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import java.math.BigDecimal;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** 専用容器の空中右クリックをサーバーで再照合する。無接続時に代替供給しない。 */
public final class WaterInteraction {
    private WaterInteraction() {}
    public static void register() { NeoForge.EVENT_BUS.addListener(WaterInteraction::use); }
    private static void use(PlayerInteractEvent.RightClickItem event) {
        if (WaterContainerData.capacity(event.getItemStack()) == null) return;
        var player = event.getEntity();
        var eye = player.getEyePosition();
        var end = eye.add(player.getViewVector(1).scale(player.blockInteractionRange()));
        var hit = player.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.SOURCE_ONLY, player));
        if (hit.getType() != HitResult.Type.BLOCK) return;
        var fluid = player.level().getFluidState(hit.getBlockPos());
        boolean surface = NatureCatalog.entries().stream().filter(e -> e.kind().equals("water"))
                .anyMatch(e -> fluid.getType() == NatureContent.fluids().get(e.id()).source().get());
        var kind = surface ? WaterSourceKey.Kind.SURFACE : WaterSourceKey.Kind.AQUIFER;
        if (player instanceof ServerPlayer serverPlayer) {
            if (!surface && event.getHand() == InteractionHand.OFF_HAND
                    && WaterContainerData.capacity(player.getMainHandItem()) != null) return;
            var result = WaterTransfers.sourceToContainer(serverPlayer, hit.getBlockPos(), kind, event.getHand(),
                    player.isShiftKeyDown() ? 4 : 1);
            if (!surface && (result.status() == WaterTransfers.Status.NO_SOURCE || result.status() == WaterTransfers.Status.NO_BINDING)) return;
            serverPlayer.sendSystemMessage(result.message());
            var current = WaterTransfers.inspect(serverPlayer.serverLevel(), hit.getBlockPos(), kind);
            if (current.definition().isPresent()) {
                var quality = current.definition().orElseThrow().quality();
                var amount = current.remainingMg().isPresent()
                        ? Component.literal(BigDecimal.valueOf(current.remainingMg().getAsLong(), 6).toPlainString() + " kg")
                        : Component.translatable("water.ashen_frontier.infinite");
                serverPlayer.displayClientMessage(Component.translatable("water.ashen_frontier.current",
                        Component.translatable("fluid_type." + quality.getNamespace() + "." + quality.getPath()), amount), true);
            }
        } else if (!surface) return;
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }
}
