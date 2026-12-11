package io.github.rs0325.ashenfrontier.kinetics.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;

/**
 * 回転動力網に参加する全BlockEntity（原動機・伝動機構・動力消費機械）の共通契約。
 * 後続の#252（水車/風車）・#253（加工機械およびcore:damaged_sawmill修復）・#254（ベルトコンベア）は
 * 本インターフェースの直接実装またはRegistry.registerAdapterを通じて動力網へ接続する。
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

    /**
     * 当該ノード自身のface面に同軸シャフトポートを露出しているか、および回転符号（+1/-1、未露出は0）を返す。
     * 軸・歯車・歯車箱等の伝動ブロックは隣接ノードのこのメソッドを照会して相互同軸接続を張る。
     */
    default int coaxialPortSign(ServerLevel level, Direction face) { return 0; }

    /** 現在接続している隣接・ベルト先ノードを返す。 */
    List<Edge> kineticEdges(ServerLevel level);

    /** 原動機出力・軸受摩擦・定格・稼働負荷を返す。 */
    KineticSolver.NodeSpec kineticSpec(ServerLevel level);

    /** ネットワーク再評価結果を受け取る。 */
    void onKineticState(ServerLevel level, NodeState state);

    /** 稼働中ネットワークから20 tick（1 REAL秒）ごとに呼ばれる摩耗・安全装置チェック。 */
    default void onKineticWearTick(ServerLevel level, NodeState state, double dtSeconds) {}

    /** coaxialPortSignに基づく6近傍の相互同軸接続辺を列挙する共通ヘルパー。 */
    default List<Edge> coaxialNeighborEdges(ServerLevel level, BlockPos selfPos) {
        List<Edge> edges = new ArrayList<>();
        for (Direction dir : Direction.values()) {
            int mySign = coaxialPortSign(level, dir);
            if (mySign == 0) continue;
            BlockPos neighborPos = selfPos.relative(dir);
            KineticNode neighbor = Registry.find(level, neighborPos);
            if (neighbor == null) continue;
            int theirSign = neighbor.coaxialPortSign(level, dir.getOpposite());
            if (theirSign != 0) {
                edges.add(Edge.rigid(neighborPos, Rational.of(mySign * theirSign, 1), 0.0));
            }
        }
        return edges;
    }

    /**
     * core所有のRelicEquipmentEntity（damaged_sawmill等）など、KineticNodeを直接実装できないBE向けの
     * 内部アダプタ登録機構。外部Mod向けCapabilityは一切公開しない。
     */
    final class Registry {
        private record Adapter<T extends BlockEntity>(Class<T> type, BiFunction<ServerLevel, T, KineticNode> factory) {
            KineticNode wrap(ServerLevel level, BlockEntity entity) {
                return type.isInstance(entity) ? factory.apply(level, type.cast(entity)) : null;
            }
        }

        private static final List<Adapter<?>> ADAPTERS = new CopyOnWriteArrayList<>();

        private Registry() {}

        /** 指定BE型に対するKineticNodeアダプタを登録する。返却ハンドルをcloseすると解除できる。 */
        public static <T extends BlockEntity> AutoCloseable registerAdapter(
                Class<T> type, BiFunction<ServerLevel, T, KineticNode> factory) {
            Adapter<T> adapter = new Adapter<>(type, factory);
            ADAPTERS.add(adapter);
            return () -> ADAPTERS.remove(adapter);
        }

        /** ロード済み座標のBlockEntityからKineticNodeを取得する（直接実装または登録済みアダプタ）。 */
        public static KineticNode find(ServerLevel level, BlockPos pos) {
            if (!level.hasChunkAt(pos)) return null;
            BlockEntity be = level.getBlockEntity(pos);
            if (be == null || be.isRemoved()) return null;
            if (be instanceof KineticNode node) return node;
            for (Adapter<?> adapter : ADAPTERS) {
                KineticNode wrapped = adapter.wrap(level, be);
                if (wrapped != null) return wrapped;
            }
            return null;
        }
    }
}
