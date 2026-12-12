package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.world.MapCoordinates;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

final class WeatherObservationAndSkyTest {
    @Test
    void windDirectionAndBeaufortClasses() {
        // 北から南へ吹く風 (vx=0, vz=+5) -> 北風 0°
        var north = WeatherObservationModel.observeWind(0.0, 5.0);
        assertEquals(0, north.compassIndex());
        assertEquals("n", north.compassKey());
        assertEquals(0, north.angleDeg());
        assertEquals(WeatherObservationModel.WindClass.MODERATE_BREEZE, north.windClass());

        // 東から西へ吹く風 (vx=-10, vz=0) -> 東風 90°
        var east = WeatherObservationModel.observeWind(-10.0, 0.0);
        assertEquals("e", east.compassKey());
        assertEquals(90, east.angleDeg());
        assertEquals(WeatherObservationModel.WindClass.STRONG_BREEZE, east.windClass());

        // 南から北へ吹く風 (vx=0, vz=-15) -> 南風 180°
        var south = WeatherObservationModel.observeWind(0.0, -15.0);
        assertEquals("s", south.compassKey());
        assertEquals(180, south.angleDeg());
        assertEquals(WeatherObservationModel.WindClass.GALE, south.windClass());

        // 西から東へ吹く風 (vx=+2, vz=0) -> 西風 270°
        var west = WeatherObservationModel.observeWind(2.0, 0.0);
        assertEquals("w", west.compassKey());
        assertEquals(270, west.angleDeg());
        assertEquals(WeatherObservationModel.WindClass.LIGHT_BREEZE, west.windClass());

        // 静穏境界
        assertEquals(WeatherObservationModel.WindClass.CALM, WeatherObservationModel.classifyWind(0.0));
        assertEquals(WeatherObservationModel.WindClass.CALM, WeatherObservationModel.classifyWind(0.49));
        assertEquals(WeatherObservationModel.WindClass.LIGHT_BREEZE, WeatherObservationModel.classifyWind(0.5));
        assertEquals(WeatherObservationModel.WindClass.LIGHT_BREEZE, WeatherObservationModel.classifyWind(3.39));
        assertEquals(WeatherObservationModel.WindClass.MODERATE_BREEZE, WeatherObservationModel.classifyWind(3.4));
        assertEquals(WeatherObservationModel.WindClass.MODERATE_BREEZE, WeatherObservationModel.classifyWind(7.99));
        assertEquals(WeatherObservationModel.WindClass.STRONG_BREEZE, WeatherObservationModel.classifyWind(8.0));
        assertEquals(WeatherObservationModel.WindClass.STRONG_BREEZE, WeatherObservationModel.classifyWind(13.89));
        assertEquals(WeatherObservationModel.WindClass.GALE, WeatherObservationModel.classifyWind(13.9));
    }

    @Test
    void rainRoundingHalfMillimeter() {
        assertEquals(0.0, WeatherObservationModel.roundRainMm(0.0));
        assertEquals(0.0, WeatherObservationModel.roundRainMm(0.49));
        assertEquals(0.5, WeatherObservationModel.roundRainMm(0.5));
        assertEquals(1.0, WeatherObservationModel.roundRainMm(1.24));
        assertEquals(1.5, WeatherObservationModel.roundRainMm(1.5));
        assertEquals(2.5, WeatherObservationModel.roundRainMm(2.99));
    }

    @Test
    void solarDirectionMatchesServerSolarPositionAndPolarSeasons() {
        // 中緯度春分正午
        double lat = MapCoordinates.latitude(-8192); // +40°N
        SolarPosition noon = SolarPosition.at(lat, 0.25, 0.5);
        ClimateSkyMath.Vec3d dir = ClimateSkyMath.sunDirection(noon);
        double norm = Math.sqrt(dir.x() * dir.x() + dir.y() * dir.y() + dir.z() * dir.z());
        assertEquals(1.0, norm, 1e-9);
        assertEquals(Math.sin(noon.altitudeRad()), dir.y(), 1e-9);
        assertTrue(dir.z() > 0.0, "北半球中緯度の南中太陽は南(+Z)寄り");

        // 高緯度夏至（白夜）と冬至（極夜）
        double arcticLat = MapCoordinates.latitude(-15360); // +75°N
        SolarPosition midnightSun = SolarPosition.at(arcticLat, 0.47, 0.0);
        SolarPosition polarNight = SolarPosition.at(arcticLat, 0.97, 0.5);
        assertTrue(midnightSun.altitudeRad() > 0.0, "高緯度夏至は真夜中でも太陽が沈まない");
        assertTrue(polarNight.altitudeRad() < 0.0, "高緯度冬至は正午でも太陽が昇らない");
        assertTrue(ClimateSkyMath.skyBrightness(midnightSun) > 0.7f);
        assertTrue(ClimateSkyMath.skyBrightness(polarNight) < 0.3f);
    }

    @Test
    void dynamicFogRespectsQualitySetting() {
        WeatherState foggy = new WeatherState(0, 0, 10, 1, 0, 0.9, 0.001, 0, 0, 0, WeatherEvent.FOG.bit(), 1.0);
        var q0 = ClimateSkyMath.dynamicFog(foggy, 0);
        var q1 = ClimateSkyMath.dynamicFog(foggy, 1);
        var q2 = ClimateSkyMath.dynamicFog(foggy, 2);
        assertEquals(1.0, q0.distanceMultiplier(), 1e-9);
        assertEquals(0.0f, q0.tintBlend(), 1e-6f);
        assertTrue(q2.distanceMultiplier() < q1.distanceMultiplier());
        assertTrue(q1.distanceMultiplier() < 1.0);
    }

    @Test
    void recipeMassBalanceAndTextureCompliance() throws Exception {
        // 質量データマップ確認
        try (InputStream in = getClass().getResourceAsStream("/data/ashen_frontier/data_maps/item/material.json")) {
            assertNotNull(in);
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            double windMass = extractMass(json, "ashen_frontier:wind_vane");
            double rainMass = extractMass(json, "ashen_frontier:rain_gauge");
            assertEquals(1.2, windMass, 1e-9);
            assertEquals(3.1, rainMass, 1e-9);
            // wind_vane: tool_handle(0.8) + dry_branch/wood_scrap(1.0) + cordage(0.1) = 1.9 = 1.2 + loss(0.7)
            assertEquals(0.8 + 1.0 + 0.1, windMass + 0.7, 1e-9);
            // rain_gauge: ceramic_pot(2.5) + ceramic_tube(0.5) + cordage(0.1) = 3.1
            assertEquals(2.5 + 0.5 + 0.1, rainMass, 1e-9);
        }

        // 16x16アイテムテクスチャ規約（外周1px透明余白・完全二値アルファ）
        for (String name : List.of("wind_vane", "rain_gauge")) {
            try (InputStream in = getClass().getResourceAsStream("/assets/ashen_frontier/textures/item/" + name + ".png")) {
                assertNotNull(in, name + " テクスチャが存在しません");
                BufferedImage img = ImageIO.read(in);
                assertEquals(16, img.getWidth());
                assertEquals(16, img.getHeight());
                int opaque = 0;
                for (int y = 0; y < 16; y++) {
                    for (int x = 0; x < 16; x++) {
                        int a = (img.getRGB(x, y) >>> 24) & 0xFF;
                        assertTrue(a == 0 || a == 255, name + " は完全二値アルファ必須");
                        if (a == 255) {
                            opaque++;
                            assertTrue(x >= 1 && x <= 14 && y >= 1 && y <= 14, name + " 外周1pxは透明余白必須");
                        }
                    }
                }
                assertTrue(opaque > 0);
            }
        }
    }

    private static double extractMass(String json, String id) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(id) + "\"\\s*:\\s*\\{\\s*\"mass_kg\"\\s*:\\s*([0-9.]+)").matcher(json);
        assertTrue(m.find(), id + " の mass_kg が見つかりません");
        return Double.parseDouble(m.group(1));
    }
}
