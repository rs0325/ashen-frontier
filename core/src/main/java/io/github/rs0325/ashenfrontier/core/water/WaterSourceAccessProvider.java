package io.github.rs0325.ashenfrontier.core.water;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Optional;

/**
 * worldが実装するロード済み入口の解決。強制生成・残量変更を行わない。
 * aquiferの地質/取水可否、海域マスク内の指定source判定はworldの責務。
 * surfaceの現在のFluidStateと品質はサービスでも再検証する。
 */
@FunctionalInterface
public interface WaterSourceAccessProvider {
    Optional<Access> resolve(ServerLevel level, BlockPos intake, WaterSourceKey.Kind kind);

    /** 実際の回収イベントからだけ呼ぶ固体源の解決。通常の位置照会で搬出しない。 */
    default Optional<Access> resolveIce(ServerLevel level, BlockPos pos, BlockState removed) { return Optional.empty(); }

    record Access(WaterSourceKey key, boolean designatedOceanSource, int headY, double exactHeadY) {
        public Access(WaterSourceKey key, boolean designatedOceanSource) {
            this(key, designatedOceanSource, Integer.MAX_VALUE, Double.POSITIVE_INFINITY);
        }
        public Access(WaterSourceKey key, boolean designatedOceanSource, int headY) {
            this(key, designatedOceanSource, headY, headY == Integer.MAX_VALUE ? Double.POSITIVE_INFINITY : headY);
        }
    }
}
