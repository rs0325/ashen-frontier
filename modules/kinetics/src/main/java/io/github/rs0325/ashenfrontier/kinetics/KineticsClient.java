package io.github.rs0325.ashenfrontier.kinetics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/**
 * クライアント側の回転角補間レンダラ。
 * サーバーからω変化時のみ同期された角速度を使い、クライアント時刻で θ(t) を補間する。
 * 描画距離および簡略化設定（KineticsConfig）で負荷を削減できる。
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
        public int getViewDistance() {
            return Math.max(0, KineticsConfig.animationRenderDistance());
        }

        @Override
        public void render(KineticBlockEntity entity, float partialTick, PoseStack poseStack,
                           MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
            if (KineticsConfig.simplifiedAnimation() || KineticsConfig.animationRenderDistance() <= 0) return;
            double omega = entity.omegaRadS();
            if (Math.abs(omega) < 1e-4) return;
            BlockState state = entity.getBlockState();
            if (!(state.getBlock() instanceof KineticBlock block)) return;
            // フルブロック外装（軸受台・歯車箱・クラッチ）は静止モデルのみ描画
            if (block.partType().fullBlock()) return;

            var level = entity.getLevel();
            if (level == null) return;
            double timeSeconds = (level.getGameTime() + partialTick) / 20.0;
            float angleRad = (float) ((omega * timeSeconds) % (Math.PI * 2.0));
            Direction.Axis axis = block.getAxis(state);

            poseStack.pushPose();
            poseStack.translate(0.5, 0.5, 0.5);
            switch (axis) {
                case X -> poseStack.mulPose(Axis.XP.rotation(angleRad));
                case Y -> poseStack.mulPose(Axis.YP.rotation(angleRad));
                case Z -> poseStack.mulPose(Axis.ZP.rotation(angleRad));
            }
            poseStack.translate(-0.5, -0.5, -0.5);
            blockRenderer.renderSingleBlock(state, poseStack, bufferSource, packedLight, packedOverlay);
            poseStack.popPose();
        }

        @Override
        public boolean shouldRender(KineticBlockEntity entity, Vec3 cameraPos) {
            int maxDist = KineticsConfig.animationRenderDistance();
            if (maxDist <= 0 || KineticsConfig.simplifiedAnimation()) return false;
            return entity.getBlockPos().getCenter().distanceToSqr(cameraPos) <= (double) maxDist * maxDist;
        }
    }
}
