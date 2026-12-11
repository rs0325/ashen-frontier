package io.github.rs0325.ashenfrontier.kinetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/**
 * クライアント側の単一描画・回転角補間レンダラ。
 * RenderShape.ENTITYBLOCK_ANIMATED の非フルブロックに対して BakedModel を直接描画し、
 * 停止中・簡略化設定・描画距離外では回転計算を省いて0度静止描画する。
 */
@EventBusSubscriber(modid = AshenFrontierKinetics.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class KineticsClient {
    private KineticsClient() {}

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(KineticsContent.KINETIC_ENTITY.get(), KineticRenderer::new);
        event.registerBlockEntityRenderer(KineticsContent.WATERWHEEL_ENTITY.get(),
                ctx -> new RotorRenderer<>(ctx, WaterwheelBlockEntity::omegaRadS, WaterwheelBlockEntity::axis, 3.0));
        event.registerBlockEntityRenderer(KineticsContent.WINDMILL_ENTITY.get(),
                ctx -> new RotorRenderer<>(ctx, WindmillBlockEntity::omegaRadS, WindmillBlockEntity::axis, 5.0));
    }

    private static void renderRotatingModel(BlockRenderDispatcher blockRenderer, BlockEntity entity,
                                            BlockState state, double omega, Direction.Axis axis,
                                            float partialTick, PoseStack poseStack,
                                            MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        var level = entity.getLevel();
        if (level == null) return;

        boolean animate = !KineticsConfig.simplifiedAnimation()
                && KineticsConfig.animationRenderDistance() > 0
                && Math.abs(omega) >= 1e-4
                && withinAnimationDistance(entity);

        poseStack.pushPose();
        if (animate) {
            double timeSeconds = (level.getGameTime() + partialTick) / 20.0;
            float angleRad = (float) ((omega * timeSeconds) % (Math.PI * 2.0));
            poseStack.translate(0.5, 0.5, 0.5);
            switch (axis) {
                case X -> poseStack.mulPose(Axis.XP.rotation(angleRad));
                case Y -> poseStack.mulPose(Axis.YP.rotation(angleRad));
                case Z -> poseStack.mulPose(Axis.ZP.rotation(angleRad));
            }
            poseStack.translate(-0.5, -0.5, -0.5);
        }
        BakedModel model = blockRenderer.getBlockModel(state);
        RenderType renderType = RenderType.cutoutMipped();
        blockRenderer.getModelRenderer().renderModel(
                poseStack.last(),
                bufferSource.getBuffer(renderType),
                state,
                model,
                1.0f, 1.0f, 1.0f,
                packedLight,
                packedOverlay,
                ModelData.EMPTY,
                renderType
        );
        poseStack.popPose();
    }

    private static boolean withinAnimationDistance(BlockEntity entity) {
        int maxDist = KineticsConfig.animationRenderDistance();
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        return entity.getBlockPos().getCenter().distanceToSqr(camera) <= (double) maxDist * maxDist;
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
            renderRotatingModel(blockRenderer, entity, state, entity.omegaRadS(), block.getAxis(state),
                    partialTick, poseStack, bufferSource, packedLight, packedOverlay);
        }
    }

    private static final class RotorRenderer<T extends BlockEntity> implements BlockEntityRenderer<T> {
        private final BlockRenderDispatcher blockRenderer;
        private final ToDoubleFunction<T> omegaGetter;
        private final Function<T, Direction.Axis> axisGetter;
        private final double boundsSize;

        RotorRenderer(BlockEntityRendererProvider.Context ctx,
                      ToDoubleFunction<T> omegaGetter,
                      Function<T, Direction.Axis> axisGetter,
                      double boundsSize) {
            this.blockRenderer = ctx.getBlockRenderDispatcher();
            this.omegaGetter = omegaGetter;
            this.axisGetter = axisGetter;
            this.boundsSize = boundsSize;
        }

        @Override
        public void render(T entity, float partialTick, PoseStack poseStack,
                           MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
            BlockState state = entity.getBlockState();
            renderRotatingModel(blockRenderer, entity, state, omegaGetter.applyAsDouble(entity),
                    axisGetter.apply(entity), partialTick, poseStack, bufferSource, packedLight, packedOverlay);
        }

        @Override
        public AABB getRenderBoundingBox(T blockEntity) {
            return AABB.ofSize(blockEntity.getBlockPos().getCenter(), boundsSize, boundsSize, boundsSize);
        }
    }
}
