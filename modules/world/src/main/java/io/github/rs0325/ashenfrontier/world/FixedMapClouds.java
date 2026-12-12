package io.github.rs0325.ashenfrontier.world;

import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent;
import org.joml.Matrix4f;

/** 固定マップの空・雲効果。climate導入時はSkyExtension経由で太陽軌道・動的天候を反映する。 */
@EventBusSubscriber(modid = AshenFrontierWorld.MOD_ID, value = Dist.CLIENT)
public final class FixedMapClouds extends DimensionSpecialEffects {
    public interface SkyExtension {
        boolean renderSky(ClientLevel level, int ticks, float partialTick, Matrix4f modelViewMatrix,
                          Camera camera, Matrix4f projectionMatrix, boolean isFoggy, Runnable setupFog);

        default Vec3 computeFogColor(Vec3 rawColor, float sunHeight) {
            return null;
        }
    }

    private static volatile SkyExtension extension;
    private final DimensionSpecialEffects delegate = new DimensionSpecialEffects.OverworldEffects();

    private FixedMapClouds() { super(552, true, SkyType.NORMAL, false, false); }

    public static void setExtension(SkyExtension skyExtension) {
        extension = skyExtension;
    }

    @SubscribeEvent
    public static void register(RegisterDimensionSpecialEffectsEvent event) {
        event.register(ResourceLocation.fromNamespaceAndPath("ashen_frontier", "fixed_map"), new FixedMapClouds());
    }

    @Override
    public boolean renderSky(ClientLevel level, int ticks, float partialTick, Matrix4f modelViewMatrix,
                             Camera camera, Matrix4f projectionMatrix, boolean isFoggy, Runnable setupFog) {
        SkyExtension ext = extension;
        if (ext != null) {
            return ext.renderSky(level, ticks, partialTick, modelViewMatrix, camera, projectionMatrix, isFoggy, setupFog);
        }
        return super.renderSky(level, ticks, partialTick, modelViewMatrix, camera, projectionMatrix, isFoggy, setupFog);
    }

    @Override
    public Vec3 getBrightnessDependentFogColor(Vec3 color, float sunHeight) {
        SkyExtension ext = extension;
        if (ext != null) {
            Vec3 computed = ext.computeFogColor(color, sunHeight);
            if (computed != null) return computed;
        }
        return delegate.getBrightnessDependentFogColor(color, sunHeight);
    }

    @Override
    public boolean isFoggyAt(int x, int z) { return delegate.isFoggyAt(x, z); }
}
