package io.github.rs0325.ashenfrontier.fauna.client;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.fauna.AshenFrontierFauna;
import io.github.rs0325.ashenfrontier.fauna.FaunaContent;
import io.github.rs0325.ashenfrontier.fauna.FeralBoarEntity;
import io.github.rs0325.ashenfrontier.fauna.InfectedStrayDogEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid = AshenFrontierFauna.MOD_ID, value = Dist.CLIENT)
public final class FaunaClient {
    private static final ResourceLocation DOG_TEXTURE =
            AshenFrontierCore.id("textures/entity/infected_stray_dog.png");
    private static final ResourceLocation BOAR_TEXTURE =
            AshenFrontierCore.id("textures/entity/feral_boar.png");

    private FaunaClient() {}

    @SubscribeEvent
    public static void registerLayers(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(InfectedStrayDogModel.LAYER_LOCATION, InfectedStrayDogModel::createBodyLayer);
        event.registerLayerDefinition(FeralBoarModel.LAYER_LOCATION, FeralBoarModel::createBodyLayer);
    }

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(FaunaContent.INFECTED_STRAY_DOG.get(), InfectedStrayDogRenderer::new);
        event.registerEntityRenderer(FaunaContent.FERAL_BOAR.get(), FeralBoarRenderer::new);
    }

    private static final class InfectedStrayDogRenderer extends MobRenderer<InfectedStrayDogEntity, InfectedStrayDogModel> {
        InfectedStrayDogRenderer(EntityRendererProvider.Context context) {
            super(context, new InfectedStrayDogModel(context.bakeLayer(InfectedStrayDogModel.LAYER_LOCATION)), 0.45F);
        }

        @Override
        public ResourceLocation getTextureLocation(InfectedStrayDogEntity entity) {
            return DOG_TEXTURE;
        }
    }

    private static final class FeralBoarRenderer extends MobRenderer<FeralBoarEntity, FeralBoarModel> {
        FeralBoarRenderer(EntityRendererProvider.Context context) {
            super(context, new FeralBoarModel(context.bakeLayer(FeralBoarModel.LAYER_LOCATION)), 0.6F);
        }

        @Override
        public ResourceLocation getTextureLocation(FeralBoarEntity entity) {
            return BOAR_TEXTURE;
        }
    }
}
