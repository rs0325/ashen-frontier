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

    /**
     * ロード済み水源入口の解決結果。
     *
     * @param key 解決された水源キー
     * @param designatedOceanSource 指定海域の自然海水源かどうか
     * @param headY 整数水頭（表流水面または帯水層水頭）
     * @param exactHeadY 連続水頭
     * @param flowing 流れのある河川表流水かどうか（静水・海・湖・帯水層・固体氷では {@code false}）
     */
    record Access(WaterSourceKey key, boolean designatedOceanSource, int headY, double exactHeadY, boolean flowing) {
        public Access(WaterSourceKey key, boolean designatedOceanSource) {
            this(key, designatedOceanSource, Integer.MAX_VALUE, Double.POSITIVE_INFINITY, false);
        }
        public Access(WaterSourceKey key, boolean designatedOceanSource, int headY) {
            this(key, designatedOceanSource, headY, headY == Integer.MAX_VALUE ? Double.POSITIVE_INFINITY : headY, false);
        }
        public Access(WaterSourceKey key, boolean designatedOceanSource, int headY, double exactHeadY) {
            this(key, designatedOceanSource, headY, exactHeadY, false);
        }
    }
}
