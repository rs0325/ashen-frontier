package io.github.rs0325.ashenfrontier.logistics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/**
 * 織布ベルトコンベア上の荷物描画レンダラ。
 * 描画距離削減設定（conveyorItemRenderDistance）・簡略化設定に従い、
 * 稼働中は最終同期時刻からのクライアント時刻補間で滑らかに描画する。
 */
@EventBusSubscriber(modid = AshenFrontierLogistics.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class LogisticsClient {
    private LogisticsClient() {}

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(LogisticsContent.BELT_CONVEYOR_ENTITY.get(), BeltRenderer::new);
    }

    private static final class BeltRenderer implements BlockEntityRenderer<BeltConveyorBlockEntity> {
        private final ItemRenderer itemRenderer;

        BeltRenderer(BlockEntityRendererProvider.Context ctx) {
            this.itemRenderer = ctx.getItemRenderer();
        }

        @Override
        public void render(BeltConveyorBlockEntity entity, float partialTick, PoseStack poseStack,
                           MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
            ItemStack stack = entity.item();
            if (stack.isEmpty()) return;

            int maxDist = LogisticsConfig.conveyorItemRenderDistance();
            if (maxDist <= 0) return;
            var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            if (entity.getBlockPos().getCenter().distanceToSqr(camera) > (double) maxDist * maxDist) {
                return;
            }

            BlockState state = entity.getBlockState();
            Direction facing = state.getValue(BeltConveyorBlock.FACING);
            BeltSlope slope = state.getValue(BeltConveyorBlock.SLOPE);
            double t;
            if (LogisticsConfig.simplifiedConveyorRendering()) {
                t = 0.5;
            } else {
                t = entity.progress();
                var level = entity.getLevel();
                if (level != null && t < 1.0 - 1e-6
                        && entity.kineticStatus() == KineticStatus.RUNNING
                        && Math.abs(entity.omegaRadS()) >= LogisticsMath.BELT_MIN_OMEGA_RAD_S) {
                    double elapsedSec = Math.max(0.0, (level.getGameTime() - entity.lastSyncGameTime() + partialTick) / 20.0);
                    t = Math.min(1.0, t + LogisticsMath.beltSpeedMps(entity.omegaRadS()) * elapsedSec);
                }
            }
            double offset = t - 0.5;
            double y = switch (slope) {
                case FLAT -> 0.45;
                case ASCENDING -> 0.35 + t * 0.8;
                case DESCENDING -> 0.85 - t * 0.5;
            };

            poseStack.pushPose();
            poseStack.translate(
                    0.5 + facing.getStepX() * offset,
                    y,
                    0.5 + facing.getStepZ() * offset
            );
            poseStack.scale(0.55f, 0.55f, 0.55f);
            poseStack.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
            itemRenderer.renderStatic(stack, ItemDisplayContext.FIXED, packedLight, packedOverlay,
                    poseStack, bufferSource, entity.getLevel(), 0);
            poseStack.popPose();
        }
    }
}
