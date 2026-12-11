package io.github.rs0325.ashenfrontier.kinetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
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
        event.registerBlockEntityRenderer(KineticsContent.WATERWHEEL_ENTITY.get(),
                ctx -> new RotorRenderer<WaterwheelBlockEntity>(ctx, WaterwheelBlockEntity::omegaRadS, WaterwheelBlockEntity::axis, 3.0));
        event.registerBlockEntityRenderer(KineticsContent.WINDMILL_ENTITY.get(),
                ctx -> new RotorRenderer<WindmillBlockEntity>(ctx, WindmillBlockEntity::omegaRadS, WindmillBlockEntity::axis, 5.0));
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

        private static boolean withinAnimationDistance(BlockEntity entity) {
            int maxDist = KineticsConfig.animationRenderDistance();
            var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            return entity.getBlockPos().getCenter().distanceToSqr(camera) <= (double) maxDist * maxDist;
        }
    }

    private static final class RotorRenderer<T extends BlockEntity> implements BlockEntityRenderer<T> {
        private final BlockRenderDispatcher blockRenderer;
        private final java.util.function.ToDoubleFunction<T> omegaGetter;
        private final java.util.function.Function<T, Direction.Axis> axisGetter;
        private final double boundsSize;

        RotorRenderer(BlockEntityRendererProvider.Context ctx,
                      java.util.function.ToDoubleFunction<T> omegaGetter,
                      java.util.function.Function<T, Direction.Axis> axisGetter,
                      double boundsSize) {
            this.blockRenderer = ctx.getBlockRenderDispatcher();
            this.omegaGetter = omegaGetter;
            this.axisGetter = axisGetter;
            this.boundsSize = boundsSize;
        }

        @Override
        public void render(T entity, float partialTick, PoseStack poseStack,
                           MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
            var level = entity.getLevel();
            if (level == null) return;
            BlockState state = entity.getBlockState();
            double omega = omegaGetter.applyAsDouble(entity);
            boolean animate = !KineticsConfig.simplifiedAnimation()
                    && KineticsConfig.animationRenderDistance() > 0
                    && Math.abs(omega) >= 1e-4
                    && KineticRenderer.withinAnimationDistance(entity);

            poseStack.pushPose();
            if (animate) {
                double timeSeconds = (level.getGameTime() + partialTick) / 20.0;
                float angleRad = (float) ((omega * timeSeconds) % (Math.PI * 2.0));
                Direction.Axis axis = axisGetter.apply(entity);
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

        @Override
        public AABB getRenderBoundingBox(T blockEntity) {
            return AABB.ofSize(blockEntity.getBlockPos().getCenter(), boundsSize, boundsSize, boundsSize);
        }
    }
}
