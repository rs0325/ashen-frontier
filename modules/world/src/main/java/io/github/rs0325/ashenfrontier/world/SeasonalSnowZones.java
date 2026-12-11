package io.github.rs0325.ashenfrontier.world;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * 季節積雪（#178）向けの読み取り専用除外域アダプタ。
 * 地形生成ソース（FixedMapData / FixedShelter）のmanifestハッシュを変更せずに
 * 保護域・徒歩路・施設入口・シェルター地上入口を照会する。
 */
public final class SeasonalSnowZones {
    private SeasonalSnowZones() {}

    /** 保護域・徒歩路4B以内・施設入口12B以内・マップ範囲外を除外する。 */
    public static boolean isSnowExcluded(FixedMapData mapData, int x, int z) {
        if (!MapCoordinates.contains(x, z)) return true;
        return mapData.isProtected(x, z) || mapData.contaminationProtected(x, z);
    }

    /** 地上シェルター入口位置（earth_002のみ）。未対応版はnull。 */
    public static BlockPos surfaceEntrance(ServerLevel level) {
        if (!(level.getChunkSource().getGenerator() instanceof FixedMapChunkGenerator fixed)
                || !fixed.mapVersion().isPreview()) return null;
        var doc = FixedShelter.data();
        return doc.has("surface_entrance_xyz") ? FixedShelter.position(doc, "surface_entrance_xyz") : null;
    }
}
