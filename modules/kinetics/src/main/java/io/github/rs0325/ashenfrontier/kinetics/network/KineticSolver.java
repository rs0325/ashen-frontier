package io.github.rs0325.ashenfrontier.kinetics.network;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * SI単位の回転動力網に対する純粋Javaの閉形式ソルバー。
 * 1) 構成変更時のBFS 1パス O(V+E) で基準軸換算有理数比 r_i ∈ [1/64, 64] と閉路矛盾(JAMMED)を確定する。
 * 2) 定常一次方程式を O(1)（低速原動機空転除外のみ有限回）で解き、過負荷非破壊停止(OVERLOADED, ω_0=0)と
 *    エネルギー保存 ΣP_src = P_loss + ΣP_m を厳密に満たす。
 */
public final class KineticSolver {
    public static final int MAX_NODES = 256;
    public static final long MAX_RATIO = 64L;

    public record SourceSpec(double stallTorqueNm, double maxOmegaRadS, int preferredSign) {
        public static final SourceSpec NONE = new SourceSpec(0.0, 1.0, 0);

        public SourceSpec {
            if (!Double.isFinite(stallTorqueNm) || stallTorqueNm < 0) {
                throw new IllegalArgumentException("拘束トルクは非負の有限値が必要です");
            }
            if (!Double.isFinite(maxOmegaRadS) || maxOmegaRadS <= 0) {
                throw new IllegalArgumentException("無負荷最高角速度は正の有限値が必要です");
            }
            if (preferredSign < -1 || preferredSign > 1) {
                throw new IllegalArgumentException("回転方向符号は-1, 0, +1のみ有効です");
            }
        }

        public boolean isActive() {
            return stallTorqueNm > 0.0 && preferredSign != 0;
        }
    }

    public record LoadSpec(boolean active, double reqTorqueNm, double viscousLoadNmPerRadS, double minOmegaRadS) {
        public static final LoadSpec NONE = new LoadSpec(false, 0.0, 0.0, 0.0);

        public LoadSpec {
            if (!Double.isFinite(reqTorqueNm) || reqTorqueNm < 0
                    || !Double.isFinite(viscousLoadNmPerRadS) || viscousLoadNmPerRadS < 0
                    || !Double.isFinite(minOmegaRadS) || minOmegaRadS < 0) {
                throw new IllegalArgumentException("負荷パラメータは非負の有限値が必要です");
            }
        }
    }

    public record NodeSpec(
            int index,
            double coulombFrictionNm,
            double viscousCoeffNmPerRadS,
            double ratedTorqueNm,
            double ratedOmegaRadS,
            SourceSpec source,
            LoadSpec load
    ) {
        public NodeSpec {
            if (!Double.isFinite(coulombFrictionNm) || coulombFrictionNm < 0
                    || !Double.isFinite(viscousCoeffNmPerRadS) || viscousCoeffNmPerRadS < 0
                    || !Double.isFinite(ratedTorqueNm) || ratedTorqueNm <= 0
                    || !Double.isFinite(ratedOmegaRadS) || ratedOmegaRadS <= 0) {
                throw new IllegalArgumentException("ノードの摩擦・定格パラメータが不正です");
            }
        }
    }

    /**
     * 接続辺 (from -> to): ω_to = ratioFromTo * ω_from。
     * slipTorqueNm が有限値の場合はプーリー＆ベルト等の保護スリップ上限（N·m）を表す。
     */
    public record EdgeSpec(int from, int to, Rational ratioFromTo, double meshFrictionNm, double slipTorqueNm) {
        public EdgeSpec {
            if (ratioFromTo == null || ratioFromTo.num() == 0) {
                throw new IllegalArgumentException("変速比は非ゼロ有理数が必要です");
            }
            if (!Double.isFinite(meshFrictionNm) || meshFrictionNm < 0) {
                throw new IllegalArgumentException("噛み合い摩擦は非負の有限値が必要です");
            }
            if (Double.isNaN(slipTorqueNm) || slipTorqueNm <= 0) {
                throw new IllegalArgumentException("スリップ上限トルクは正値または無限大が必要です");
            }
        }
    }

    public record Topology(
            boolean jammed,
            int jamNodeIndex,
            List<Rational> ratios,
            List<EdgeSpec> uniqueEdges
    ) {}

    public record SolveResult(
            KineticStatus status,
            int jamNodeIndex,
            int referenceSign,
            double referenceOmegaRadS,
            double referenceTorqueNm,
            double sourcePowerW,
            double lossPowerW,
            double loadPowerW,
            boolean beltSlipping,
            List<Rational> ratios,
            double[] nodeOmegaRadS,
            double[] nodeTorqueNm,
            double[] nodeLoadPowerW
    ) {}

    private KineticSolver() {}

    /**
     * 構成変更時のみ呼ぶBFS 1パス。ノード0を基準（r_0 = +1）として全ノードの有理数比を確定する。
     */
    public static Topology analyzeTopology(int nodeCount, List<EdgeSpec> edges) {
        if (nodeCount <= 0) {
            return new Topology(false, -1, List.of(), List.of());
        }
        if (nodeCount > MAX_NODES) {
            return new Topology(true, 0, Collections.nCopies(nodeCount, Rational.ZERO), List.of());
        }

        List<List<EdgeSpec>> adj = new ArrayList<>(nodeCount);
        for (int i = 0; i < nodeCount; i++) adj.add(new ArrayList<>());

        // 無向辺の重複排除（同じペアに複数辺がある場合は全て検査する）
        List<EdgeSpec> uniqueEdges = new ArrayList<>(edges.size());
        Map<Long, EdgeSpec> seenUndirected = new HashMap<>();
        for (EdgeSpec e : edges) {
            if (e.from() < 0 || e.from() >= nodeCount || e.to() < 0 || e.to() >= nodeCount || e.from() == e.to()) {
                continue;
            }
            int a = Math.min(e.from(), e.to());
            int b = Math.max(e.from(), e.to());
            long key = (((long) a) << 32) | (b & 0xffffffffL);
            EdgeSpec normalized = e.from() == a ? e : new EdgeSpec(a, b, e.ratioFromTo().inverse(), e.meshFrictionNm(), e.slipTorqueNm());
            EdgeSpec prev = seenUndirected.get(key);
            if (prev == null) {
                seenUndirected.put(key, normalized);
                uniqueEdges.add(normalized);
                adj.get(a).add(normalized);
                adj.get(b).add(new EdgeSpec(b, a, normalized.ratioFromTo().inverse(), normalized.meshFrictionNm(), normalized.slipTorqueNm()));
            } else if (!prev.ratioFromTo().equals(normalized.ratioFromTo())) {
                // 同一2ノード間に異なる変速比の並列接続がある場合は即JAMMED
                return new Topology(true, b, Collections.nCopies(nodeCount, Rational.ZERO), uniqueEdges);
            }
        }

        Rational[] ratios = new Rational[nodeCount];
        ratios[0] = Rational.ONE;
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        queue.add(0);

        while (!queue.isEmpty()) {
            int u = queue.poll();
            Rational ru = ratios[u];
            for (EdgeSpec e : adj.get(u)) {
                int v = e.to();
                Rational expected;
                try {
                    expected = ru.multiply(e.ratioFromTo());
                } catch (ArithmeticException overflow) {
                    return new Topology(true, v, Collections.nCopies(nodeCount, Rational.ZERO), uniqueEdges);
                }
                if (!expected.isWithinMagnitude(MAX_RATIO)) {
                    return new Topology(true, v, Collections.nCopies(nodeCount, Rational.ZERO), uniqueEdges);
                }
                if (ratios[v] == null) {
                    ratios[v] = expected;
                    queue.add(v);
                } else if (!ratios[v].equals(expected)) {
                    return new Topology(true, v, Collections.nCopies(nodeCount, Rational.ZERO), uniqueEdges);
                }
            }
        }

        // 未到達ノードがある場合（連結成分でない入力）は比0
        List<Rational> ratioList = new ArrayList<>(nodeCount);
        for (int i = 0; i < nodeCount; i++) {
            ratioList.add(ratios[i] != null ? ratios[i] : Rational.ZERO);
        }
        return new Topology(false, -1, List.copyOf(ratioList), List.copyOf(uniqueEdges));
    }

    /**
     * 解析済みトポロジに対して閉形式一次方程式で定常角速度・トルク・仕事率を解く。
     */
    public static SolveResult solve(Topology topology, List<NodeSpec> nodes) {
        int n = nodes.size();
        double[] nodeOmega = new double[n];
        double[] nodeTorque = new double[n];
        double[] nodeLoadPower = new double[n];

        if (n == 0) {
            return new SolveResult(KineticStatus.IDLE, -1, 1, 0, 0, 0, 0, 0, false, List.of(), nodeOmega, nodeTorque, nodeLoadPower);
        }
        if (topology.jammed()) {
            return new SolveResult(KineticStatus.JAMMED, topology.jamNodeIndex(), 0, 0, 0, 0, 0, 0, false, topology.ratios(), nodeOmega, nodeTorque, nodeLoadPower);
        }

        List<Rational> ratios = topology.ratios();

        // 1. 優勢回転方向の決定（複数原動機が逆転競合する場合は基準換算拘束トルクが大きい側を正とする）
        double posStall = 0.0;
        double negStall = 0.0;
        for (int i = 0; i < n; i++) {
            SourceSpec src = nodes.get(i).source();
            Rational r = ratios.get(i);
            if (!src.isActive() || r.num() == 0) continue;
            int refDir = r.signum() * src.preferredSign();
            double refStall = r.absDouble() * src.stallTorqueNm();
            if (refDir > 0) posStall += refStall;
            else if (refDir < 0) negStall += refStall;
        }
        if (posStall == 0.0 && negStall == 0.0) {
            return new SolveResult(KineticStatus.IDLE, -1, 1, 0, 0, 0, 0, 0, false, ratios, nodeOmega, nodeTorque, nodeLoadPower);
        }
        int refSign = posStall >= negStall ? 1 : -1;

        // 2. 基準換算摩擦・粘性損失・稼働負荷・逆向き原動機（制動負荷扱い）の集計
        double tFric = 0.0;
        double bVisc = 0.0;
        double tLoad = 0.0;
        double bLoad = 0.0;
        double tBrake = 0.0;
        double bBrake = 0.0;

        List<Integer> forwardSources = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            NodeSpec node = nodes.get(i);
            Rational r = ratios.get(i);
            if (r.num() == 0) continue;
            double absR = r.absDouble();
            double r2 = absR * absR;
            tFric += absR * node.coulombFrictionNm();
            bVisc += r2 * node.viscousCoeffNmPerRadS();

            LoadSpec load = node.load();
            if (load.active()) {
                tLoad += absR * load.reqTorqueNm();
                bLoad += r2 * load.viscousLoadNmPerRadS();
            }

            SourceSpec src = node.source();
            if (src.isActive()) {
                int refDir = r.signum() * src.preferredSign();
                if (refDir == refSign) {
                    forwardSources.add(i);
                } else {
                    // 逆向き原動機は制動負荷として扱う
                    tBrake += absR * src.stallTorqueNm();
                    bBrake += r2 * (src.stallTorqueNm() / src.maxOmegaRadS());
                }
            }
        }

        for (EdgeSpec e : topology.uniqueEdges()) {
            if (e.meshFrictionNm() > 0.0) {
                double rEdge = Math.min(ratios.get(e.from()).absDouble(), ratios.get(e.to()).absDouble());
                tFric += rEdge * e.meshFrictionNm();
            }
        }

        // 3. 低速原動機の空転除外（|r_k| * ω_0 >= ω_max,k の源を有限ステップで除外）
        boolean[] activeSrc = new boolean[forwardSources.size()];
        for (int i = 0; i < activeSrc.length; i++) activeSrc[i] = true;

        double omega0 = 0.0;
        double tStall = 0.0;
        double bSrc = 0.0;
        boolean overloaded = false;

        while (true) {
            tStall = 0.0;
            bSrc = 0.0;
            for (int idx = 0; idx < forwardSources.size(); idx++) {
                if (!activeSrc[idx]) continue;
                int nodeIdx = forwardSources.get(idx);
                double absR = ratios.get(nodeIdx).absDouble();
                SourceSpec src = nodes.get(nodeIdx).source();
                tStall += absR * src.stallTorqueNm();
                bSrc += absR * absR * (src.stallTorqueNm() / src.maxOmegaRadS());
            }

            double totalResistTorque = tFric + tLoad + tBrake;
            if (tStall <= totalResistTorque) {
                overloaded = true;
                omega0 = 0.0;
                break;
            }
            double denom = bSrc + bVisc + bLoad + bBrake;
            if (denom <= 0.0) {
                overloaded = true;
                omega0 = 0.0;
                break;
            }
            omega0 = (tStall - totalResistTorque) / denom;

            // 無負荷最高角速度に達した低速原動機を除外して再計算
            int excluded = -1;
            double worstRatio = 0.0;
            for (int idx = 0; idx < forwardSources.size(); idx++) {
                if (!activeSrc[idx]) continue;
                int nodeIdx = forwardSources.get(idx);
                double absR = ratios.get(nodeIdx).absDouble();
                SourceSpec src = nodes.get(nodeIdx).source();
                double overspeed = (absR * omega0) / src.maxOmegaRadS();
                if (overspeed >= 1.0 - 1e-12 && overspeed > worstRatio) {
                    worstRatio = overspeed;
                    excluded = idx;
                }
            }
            if (excluded < 0) {
                break;
            }
            activeSrc[excluded] = false;
        }

        if (overloaded || omega0 <= 0.0) {
            return new SolveResult(KineticStatus.OVERLOADED, -1, refSign, 0.0, 0.0, 0.0, 0.0, 0.0, false,
                    ratios, nodeOmega, nodeTorque, nodeLoadPower);
        }

        // 4. ベルト保護スリップ判定（180 N·m超で伝達トルクを上限クランプ）
        double refTorque = tStall - bSrc * omega0;
        boolean beltSlipping = false;
        double maxAllowedRefTorque = Double.POSITIVE_INFINITY;
        for (EdgeSpec e : topology.uniqueEdges()) {
            if (Double.isFinite(e.slipTorqueNm())) {
                double rMin = Math.min(ratios.get(e.from()).absDouble(), ratios.get(e.to()).absDouble());
                if (rMin > 0.0) {
                    double edgeLimitRef = e.slipTorqueNm() * rMin;
                    if (refTorque > edgeLimitRef + 1e-9) {
                        beltSlipping = true;
                        maxAllowedRefTorque = Math.min(maxAllowedRefTorque, edgeLimitRef);
                    }
                }
            }
        }
        double effectiveRefTorque = beltSlipping ? maxAllowedRefTorque : refTorque;

        // 5. 各ノードの角速度・伝達トルク・有効消費仕事率とエネルギー収支の算出
        double sourcePowerW = 0.0;
        for (int idx = 0; idx < forwardSources.size(); idx++) {
            if (!activeSrc[idx]) continue;
            int nodeIdx = forwardSources.get(idx);
            double absR = ratios.get(nodeIdx).absDouble();
            double w = absR * omega0;
            SourceSpec src = nodes.get(nodeIdx).source();
            double tau = src.stallTorqueNm() * (1.0 - w / src.maxOmegaRadS());
            sourcePowerW += tau * w;
        }

        double lossPowerW = (tFric + bVisc * omega0 + tBrake + bBrake * omega0) * omega0;
        double loadPowerW = 0.0;

        for (int i = 0; i < n; i++) {
            Rational r = ratios.get(i);
            if (r.num() == 0) continue;
            double absR = r.absDouble();
            double signedOmega = refSign * r.toDouble() * omega0;
            double absOmega = absR * omega0;
            nodeOmega[i] = signedOmega;
            nodeTorque[i] = effectiveRefTorque / absR;

            LoadSpec load = nodes.get(i).load();
            if (load.active()) {
                double p = (load.reqTorqueNm() + load.viscousLoadNmPerRadS() * absOmega) * absOmega;
                nodeLoadPower[i] = p;
                loadPowerW += p;
            }
        }

        return new SolveResult(
                KineticStatus.RUNNING,
                -1,
                refSign,
                omega0,
                effectiveRefTorque,
                sourcePowerW,
                lossPowerW,
                loadPowerW,
                beltSlipping,
                ratios,
                nodeOmega,
                nodeTorque,
                nodeLoadPower
        );
    }

    /** トポロジ解析と閉形式解法を一括実行するユーティリティ。 */
    public static SolveResult solveAll(List<NodeSpec> nodes, List<EdgeSpec> edges) {
        Topology topology = analyzeTopology(nodes.size(), edges);
        return solve(topology, nodes);
    }
}
