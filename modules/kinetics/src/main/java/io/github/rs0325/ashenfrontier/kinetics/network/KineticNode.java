package io.github.rs0325.ashenfrontier.kinetics.network;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.List;

/**
 * 回転動力網に参加する全BlockEntity（原動機・伝動機構・動力消費機械）の共通契約。
 * 後続の#252（水車/風車）・#253（加工機械）・#254（ベルトコンベア）はこの契約を実装する。
 */
public interface KineticNode {
    /** 接続先座標と角速度比 ρ_ij（ω_target = ρ_ij * ω_self）の1辺。 */
    record Edge(BlockPos target, Rational ratioToTarget, double meshFrictionNm, double slipTorqueNm) {
        public static Edge rigid(BlockPos target, Rational ratioToTarget, double meshFrictionNm) {
            return new Edge(target, ratioToTarget, meshFrictionNm, Double.POSITIVE_INFINITY);
        }

        public static Edge belt(BlockPos target, Rational ratioToTarget, double slipTorqueNm) {
            return new Edge(target, ratioToTarget, 0.0, slipTorqueNm);
        }
    }

    /** ネットワーク解決後の個別ノード状態スナップショット。 */
    record NodeState(
            long networkId,
            KineticStatus status,
            double omegaRadS,
            double torqueNm,
            double loadPowerW,
            double sourcePowerW,
            double lossPowerW,
            boolean beltSlipping,
            BlockPos jamPos
    ) {
        public static final NodeState IDLE = new NodeState(0, KineticStatus.IDLE, 0, 0, 0, 0, 0, false, null);
    }

    /** 現在接続している隣接・ベルト先ノードを返す。 */
    List<Edge> kineticEdges(ServerLevel level);

    /** 原動機出力・軸受摩擦・定格・稼働負荷を返す。indexは呼び出し側で割り当てるため0でよい。 */
    KineticSolver.NodeSpec kineticSpec(ServerLevel level);

    /** ネットワーク再評価結果を受け取る。 */
    void onKineticState(ServerLevel level, NodeState state);

    /** 稼働中ネットワークから20 tick（1 REAL秒）ごとに呼ばれる摩耗・安全装置チェック。 */
    default void onKineticWearTick(ServerLevel level, NodeState state, double dtSeconds) {}
}
