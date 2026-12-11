package io.github.rs0325.ashenfrontier.kinetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/**
 * クライアント側の単一描画・回転角補間レンダラ。
 * 非フルブロックはRenderShape.ENTITYBLOCK_ANIMATEDとし、静止チャンク描画との二重描画を防ぐ。
 * 停止中・簡略化設定・描画距離外では回転計算を省いて0度静止描画する。
 */
@EventBusSubscriber(modid = AshenFrontierKinetics.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class KineticsClient {
    private KineticsClient() {}

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(KineticsContent.KINETIC_ENTITY.get(), KineticRenderer::new);
    }

    private static final class KineticRenderer implements BlockEntityRenderer<KineticBlockEntity> {
        private final BlockRenderDispatcher blockRenderer;

        KineticRenderer(BlockEntityRendererProvider.Context ctx) {
            this.blockRenderer = ctx.getBlockRenderDispatcher();
        }

        @Override
        public void render(KineticBlockEntity entity, float partialTick, PoseStack poseStack,
                           MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
            BlockState state = entity.getBlockState();
            if (!(state.getBlock() instanceof KineticBlock block) || block.partType().fullBlock()) return;

            var level = entity.getLevel();
            if (level == null) return;

            double omega = entity.omegaRadS();
            boolean animate = !KineticsConfig.simplifiedAnimation()
                    && KineticsConfig.animationRenderDistance() > 0
                    && Math.abs(omega) >= 1e-4
                    && withinAnimationDistance(entity);

            poseStack.pushPose();
            if (animate) {
                double timeSeconds = (level.getGameTime() + partialTick) / 20.0;
                float angleRad = (float) ((omega * timeSeconds) % (Math.PI * 2.0));
                Direction.Axis axis = block.getAxis(state);
                poseStack.translate(0.5, 0.5, 0.5);
                switch (axis) {
                    case X -> poseStack.mulPose(Axis.XP.rotation(angleRad));
                    case Y -> poseStack.mulPose(Axis.YP.rotation(angleRad));
                    case Z -> poseStack.mulPose(Axis.ZP.rotation(angleRad));
                }
                poseStack.translate(-0.5, -0.5, -0.5);
            }
            blockRenderer.renderSingleBlock(state, poseStack, bufferSource, packedLight, packedOverlay);
            poseStack.popPose();
        }

        private static boolean withinAnimationDistance(KineticBlockEntity entity) {
            int maxDist = KineticsConfig.animationRenderDistance();
            var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            return entity.getBlockPos().getCenter().distanceToSqr(camera) <= (double) maxDist * maxDist;
        }
    }
}
