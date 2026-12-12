package io.github.rs0325.ashenfrontier.climate;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.rs0325.ashenfrontier.world.FixedMapClouds;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Optional;
import java.util.Random;

/**
 * M3空描画・動的霧・天候粒子クライアント。
 * 緯度・季節・時刻一致の太陽軌道を描画し、WeatherClientStateの周辺最大9セル補間から
 * 雲量・雨雪・濃霧・砂嵐・吹雪・酸性雨を空・霧・粒子へ反映する。
 */
@EventBusSubscriber(modid = AshenFrontierClimate.MOD_ID, value = Dist.CLIENT)
final class ClimateSkyRenderer implements FixedMapClouds.SkyExtension {
    private static final Random RANDOM = new Random();

    private ClimateSkyRenderer() {}

    static void install() {
        FixedMapClouds.setExtension(new ClimateSkyRenderer());
    }

    @Override
    public boolean renderSky(ClientLevel level, int ticks, float partialTick, Matrix4f modelViewMatrix,
                             Camera camera, Matrix4f projectionMatrix, boolean isFoggy, Runnable setupFog) {
        if (level.dimension() != Level.OVERWORLD) return false;
        Vec3 camPos = camera.getPosition();
        Optional<SolarPosition> solarOpt = ClimateClientClock.solarAt(camPos.z, level.getGameTime(), partialTick);
        if (solarOpt.isEmpty()) return false;

        SolarPosition solar = solarOpt.get();
        Optional<WeatherState> weatherOpt = WeatherClientState.sample(level.dimension().location(), camPos.x, camPos.z);
        double cloudFraction = weatherOpt.map(WeatherState::cloudFraction).orElse(0.0);
        int events = weatherOpt.map(WeatherState::events).orElse(0);
        float overcast = ClimateSkyMath.overcastFactor(cloudFraction, events);
        ClimateSkyMath.SkyColors colors = ClimateSkyMath.skyColors(solar, overcast, events);

        setupFog.run();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        // 天球ドーム（地平線〜天頂グラデーション）
        renderSkyDome(modelViewMatrix, colors);

        // 太陽円盤＋グロー（サーバーSolarPositionの正確な仰角・方位角に配置）
        if (colors.sunAlpha() > 0.01f) {
            ClimateSkyMath.Vec3d dir = ClimateSkyMath.sunDirection(solar);
            renderSunDisc(modelViewMatrix, dir, colors);
        }

        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        return true;
    }

    @Override
    public Vec3 adjustFogColor(Vec3 color, float sunHeight) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.level.dimension() != Level.OVERWORLD || mc.gameRenderer == null) return color;
        double camZ = mc.gameRenderer.getMainCamera().getPosition().z;
        Optional<SolarPosition> solarOpt = ClimateClientClock.solarAt(camZ, mc.level.getGameTime(), 0.0f);
        if (solarOpt.isEmpty()) return color;
        float bright = ClimateSkyMath.skyBrightness(solarOpt.get());
        return new Vec3(
                Math.clamp(color.x * (0.35 + 0.65 * bright), 0.0, 1.0),
                Math.clamp(color.y * (0.35 + 0.65 * bright), 0.0, 1.0),
                Math.clamp(color.z * (0.35 + 0.65 * bright), 0.0, 1.0));
    }

    private static void renderSkyDome(Matrix4f modelView, ClimateSkyMath.SkyColors c) {
        final int segments = 24;
        final float radius = 100.0f;
        final float zenithY = 70.0f;
        final float horizonY = -12.0f;

        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < segments; i++) {
            double a0 = 2.0 * Math.PI * i / segments;
            double a1 = 2.0 * Math.PI * (i + 1) / segments;
            float x0 = (float) (Math.cos(a0) * radius);
            float z0 = (float) (Math.sin(a0) * radius);
            float x1 = (float) (Math.cos(a1) * radius);
            float z1 = (float) (Math.sin(a1) * radius);

            buf.addVertex(modelView, x0, horizonY, z0).setColor(c.horizonR(), c.horizonG(), c.horizonB(), 1.0f);
            buf.addVertex(modelView, x1, horizonY, z1).setColor(c.horizonR(), c.horizonG(), c.horizonB(), 1.0f);
            buf.addVertex(modelView, x1 * 0.25f, zenithY, z1 * 0.25f).setColor(c.zenithR(), c.zenithG(), c.zenithB(), 1.0f);
            buf.addVertex(modelView, x0 * 0.25f, zenithY, z0 * 0.25f).setColor(c.zenithR(), c.zenithG(), c.zenithB(), 1.0f);
        }
        // 天頂キャップ
        buf.addVertex(modelView, -radius, zenithY, -radius).setColor(c.zenithR(), c.zenithG(), c.zenithB(), 1.0f);
        buf.addVertex(modelView, radius, zenithY, -radius).setColor(c.zenithR(), c.zenithG(), c.zenithB(), 1.0f);
        buf.addVertex(modelView, radius, zenithY, radius).setColor(c.zenithR(), c.zenithG(), c.zenithB(), 1.0f);
        buf.addVertex(modelView, -radius, zenithY, radius).setColor(c.zenithR(), c.zenithG(), c.zenithB(), 1.0f);
        BufferUploader.drawWithShader(buf.buildOrThrow());
    }

    private static void renderSunDisc(Matrix4f modelView, ClimateSkyMath.Vec3d dir, ClimateSkyMath.SkyColors c) {
        Vector3f forward = new Vector3f((float) dir.x(), (float) dir.y(), (float) dir.z()).normalize();
        Vector3f upHint = Math.abs(forward.y) > 0.95f ? new Vector3f(0f, 0f, 1f) : new Vector3f(0f, 1f, 0f);
        Vector3f right = new Vector3f(forward).cross(upHint).normalize();
        Vector3f up = new Vector3f(right).cross(forward).normalize();

        float dist = 90.0f;
        float glowSize = 14.0f;
        float discSize = 6.0f;

        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        // 外側グロー
        addBillboardQuad(buf, modelView, forward, right, up, dist, glowSize,
                c.sunR(), c.sunG(), c.sunB(), c.sunAlpha() * 0.28f);
        // 太陽本体
        addBillboardQuad(buf, modelView, forward, right, up, dist - 0.2f, discSize,
                c.sunR(), c.sunG(), c.sunB(), c.sunAlpha());
        BufferUploader.drawWithShader(buf.buildOrThrow());
    }

    private static void addBillboardQuad(BufferBuilder buf, Matrix4f mat,
                                         Vector3f forward, Vector3f right, Vector3f up,
                                         float dist, float halfSize,
                                         float r, float g, float b, float a) {
        float cx = forward.x * dist;
        float cy = forward.y * dist;
        float cz = forward.z * dist;
        float rx = right.x * halfSize, ry = right.y * halfSize, rz = right.z * halfSize;
        float ux = up.x * halfSize, uy = up.y * halfSize, uz = up.z * halfSize;

        buf.addVertex(mat, cx - rx - ux, cy - ry - uy, cz - rz - uz).setColor(r, g, b, a);
        buf.addVertex(mat, cx + rx - ux, cy + ry - uy, cz + rz - uz).setColor(r, g, b, a);
        buf.addVertex(mat, cx + rx + ux, cy + ry + uy, cz + rz + uz).setColor(r, g, b, a);
        buf.addVertex(mat, cx - rx + ux, cy - ry + uy, cz - rz + uz).setColor(r, g, b, a);
    }

    /** FixedMapClient の静的霧＋端霧の後段で動的気象霧を協調適用する。 */
    @SubscribeEvent(priority = EventPriority.LOW)
    static void renderFog(ViewportEvent.RenderFog event) {
        var level = Minecraft.getInstance().level;
        if (level == null || level.dimension() != Level.OVERWORLD || event.getType() != FogType.NONE) return;
        int quality = ClimateClientConfig.effectiveVisualQuality();
        if (quality <= 0) return;

        Vec3 pos = event.getCamera().getPosition();
        Optional<WeatherState> weatherOpt = WeatherClientState.sample(level.dimension().location(), pos.x, pos.z);
        if (weatherOpt.isEmpty()) return;

        ClimateSkyMath.FogAdjustment fog = ClimateSkyMath.dynamicFog(weatherOpt.get(), quality);
        if (fog.distanceMultiplier() >= 0.999) return;

        float far = (float) Math.max(8.0, event.getFarPlaneDistance() * fog.distanceMultiplier());
        float near = Math.min(event.getNearPlaneDistance(), far * 0.35f);
        event.setNearPlaneDistance(near);
        event.setFarPlaneDistance(far);
        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    static void fogColor(ViewportEvent.ComputeFogColor event) {
        var level = Minecraft.getInstance().level;
        if (level == null || level.dimension() != Level.OVERWORLD
                || event.getCamera().getFluidInCamera() != FogType.NONE) return;
        int quality = ClimateClientConfig.effectiveVisualQuality();
        if (quality <= 0) return;

        Vec3 pos = event.getCamera().getPosition();
        Optional<WeatherState> weatherOpt = WeatherClientState.sample(level.dimension().location(), pos.x, pos.z);
        if (weatherOpt.isEmpty()) return;

        ClimateSkyMath.FogAdjustment fog = ClimateSkyMath.dynamicFog(weatherOpt.get(), quality);
        if (fog.tintBlend() <= 0.001f) return;

        float b = fog.tintBlend();
        event.setRed(event.getRed() * (1.0f - b) + fog.tintR() * b);
        event.setGreen(event.getGreen() * (1.0f - b) + fog.tintG() * b);
        event.setBlue(event.getBlue() * (1.0f - b) + fog.tintB() * b);
    }

    /** 動的気象セルの雨・雪・砂嵐・吹雪に応じた軽量粒子演出（品質0で停止）。 */
    @SubscribeEvent
    static void weatherParticles(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        var level = mc.level;
        if (player == null || level == null || level.dimension() != Level.OVERWORLD || mc.isPaused()) return;
        int quality = ClimateClientConfig.effectiveVisualQuality();
        if (quality <= 0) return;

        Vec3 pos = player.position();
        Optional<WeatherState> weatherOpt = WeatherClientState.sample(level.dimension().location(), pos.x, pos.z);
        if (weatherOpt.isEmpty()) return;
        WeatherState weather = weatherOpt.get();

        double rain = weather.rainKgM2GameSecond();
        double snow = weather.snowKgM2GameSecond();
        int events = weather.events();
        boolean sandstorm = (events & WeatherEvent.SANDSTORM.bit()) != 0;
        boolean blizzard = (events & WeatherEvent.BLIZZARD.bit()) != 0;
        if (rain <= 1e-6 && snow <= 1e-6 && !sandstorm && !blizzard) return;

        int budget = quality == 1 ? 12 : 28;
        double windVx = Math.clamp(weather.windXMps() * 0.015, -0.35, 0.35);
        double windVz = Math.clamp(weather.windZMps() * 0.015, -0.35, 0.35);

        for (int i = 0; i < budget; i++) {
            double px = pos.x + (RANDOM.nextDouble() - 0.5) * 28.0;
            double py = pos.y + RANDOM.nextDouble() * 12.0 + 2.0;
            double pz = pos.z + (RANDOM.nextDouble() - 0.5) * 28.0;
            BlockPos bp = BlockPos.containing(px, py, pz);
            if (!level.canSeeSky(bp)) continue;

            if (blizzard || snow > rain && snow > 1e-6) {
                spawn(level, ParticleTypes.SNOWFLAKE, px, py, pz, windVx, -0.10, windVz);
            } else if (rain > 1e-6) {
                spawn(level, ParticleTypes.RAIN, px, py, pz, windVx * 0.4, -0.45, windVz * 0.4);
            } else if (sandstorm) {
                spawn(level, ParticleTypes.ASH, px, pos.y + RANDOM.nextDouble() * 6.0, pz, windVx * 1.4, -0.02, windVz * 1.4);
            }
        }
    }

    private static void spawn(ClientLevel level, ParticleOptions type, double x, double y, double z,
                              double vx, double vy, double vz) {
        level.addParticle(type, x, y, z, vx, vy, vz);
    }
}
