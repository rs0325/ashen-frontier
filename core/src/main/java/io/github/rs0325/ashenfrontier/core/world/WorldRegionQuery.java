package io.github.rs0325.ashenfrontier.core.world;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.Objects;

/**
 * 固定マップの地域ID・初期シェルター等の保護域・主要歩道距離を照会する読み取り専用SPI。
 * worldが登録し、fauna等がworldへ直接依存せずに参照する。未接続時は安全側（地域0・保護域内・歩道距離0）を返す。
 */
public final class WorldRegionQuery {
    public interface Provider {
        /** 指定座標の固定マップ地域ID（未対応・範囲外は0）。 */
        int regionId(ServerLevel level, BlockPos pos);

        /** 初期シェルター保護域（半径64m含む）・保護包絡・P1栽培室等の安全域ならtrue。 */
        boolean isProtectedSafeZone(ServerLevel level, BlockPos pos);

        /** 主要徒歩路walkways中心からの水平距離m。未定義・範囲外はDouble.POSITIVE_INFINITY。 */
        double walkwayDistance(ServerLevel level, BlockPos pos);
    }

    private static volatile Provider provider;

    private WorldRegionQuery() {}

    public static void register(Provider regionProvider) {
        provider = Objects.requireNonNull(regionProvider, "regionProvider");
    }

    public static boolean isConnected() {
        return provider != null;
    }

    public static int regionId(ServerLevel level, BlockPos pos) {
        var current = provider;
        return current == null ? 0 : current.regionId(level, pos);
    }

    public static boolean isProtectedSafeZone(ServerLevel level, BlockPos pos) {
        var current = provider;
        return current == null || current.isProtectedSafeZone(level, pos);
    }

    public static double walkwayDistance(ServerLevel level, BlockPos pos) {
        var current = provider;
        return current == null ? 0.0 : current.walkwayDistance(level, pos);
    }

    public static boolean isWithinWalkway(ServerLevel level, BlockPos pos, double maxDistance) {
        double distance = walkwayDistance(level, pos);
        return Double.isNaN(distance) || distance <= maxDistance;
    }

    /** テスト用に一時的にプロバイダを差し替え、closeで元へ戻す。 */
    public static AutoCloseable overrideForTest(Provider replacement) {
        Provider previous = provider;
        provider = replacement;
        return () -> provider = previous;
    }
}
