package io.github.rs0325.ashenfrontier.kinetics.network;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ディメンション単位の回転動力ネットワーク管理。
 * - トポロジBFS再構築はブロック設置/破壊/向き変更/クラッチ切替/チャンク読込時のみ実行（定常時は0回）。
 * - 出力/負荷変更時は解析済みトポロジを再利用して閉形式一次式のみO(1)で再評価する。
 * - 摩耗・シャーピン検査は稼働中ネットワークのみ20 tick（1 REAL秒）ごとに実行する。
 */
public final class KineticNetworkManager {
    private static final int WEAR_INTERVAL_TICKS = 20;
    private static final Map<ServerLevel, KineticNetworkManager> LEVELS = new IdentityHashMap<>();
    private static boolean installed;

    private final ServerLevel level;
    private final Map<Long, ManagedNetwork> networks = new HashMap<>();
    private final Map<BlockPos, Long> posToNetwork = new HashMap<>();
    private final Set<BlockPos> dirtyTopology = new HashSet<>();
    private final Set<Long> dirtyPowerNetworks = new HashSet<>();
    private long nextNetworkId = 1;
    private long lastWearTick = Long.MIN_VALUE;

    private static final class ManagedNetwork {
        final long id;
        final List<BlockPos> positions;
        final KineticSolver.Topology topology;
        KineticSolver.SolveResult result;

        ManagedNetwork(long id, List<BlockPos> positions, KineticSolver.Topology topology) {
            this.id = id;
            this.positions = positions;
            this.topology = topology;
        }
    }

    private KineticNetworkManager(ServerLevel level) {
        this.level = level;
    }

    public static void install() {
        if (installed) return;
        installed = true;
        NeoForge.EVENT_BUS.addListener((LevelTickEvent.Post event) -> {
            if (event.getLevel() instanceof ServerLevel serverLevel) {
                KineticNetworkManager mgr = LEVELS.get(serverLevel);
                if (mgr != null) mgr.tick();
            }
        });
        NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
            if (event.getLevel() instanceof ServerLevel serverLevel) {
                LEVELS.remove(serverLevel);
            }
        });
    }

    public static KineticNetworkManager get(ServerLevel level) {
        if (!level.getServer().isSameThread()) {
            throw new IllegalStateException("動力網操作はサーバースレッド専用です");
        }
        return LEVELS.computeIfAbsent(level, KineticNetworkManager::new);
    }

    /** ブロック設置・破壊・向き変更・ベルト接続・クラッチ切替・チャンク読込時にトポロジ再構築を予約する。 */
    public void markTopologyDirty(BlockPos pos) {
        addDirtyWithNetwork(pos);
        for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.values()) {
            addDirtyWithNetwork(pos.relative(dir));
        }
    }

    private void addDirtyWithNetwork(BlockPos pos) {
        BlockPos immutable = pos.immutable();
        dirtyTopology.add(immutable);
        Long existing = posToNetwork.get(immutable);
        if (existing != null) {
            ManagedNetwork net = networks.get(existing);
            if (net != null) {
                dirtyTopology.addAll(net.positions);
            }
        }
    }

    /** 構造変更なしで原動機出力や消費機械の稼働状態だけが変わったとき、閉形式計算のみ再評価を予約する。 */
    public void markPowerDirty(BlockPos pos) {
        Long netId = posToNetwork.get(pos);
        if (netId != null) {
            dirtyPowerNetworks.add(netId);
        } else {
            dirtyTopology.add(pos.immutable());
        }
    }

    /** テストや即時操作後に保留中の再構築・再評価を即時反映する。 */
    public void flushNow() {
        processDirtyTopology();
        processDirtyPower();
    }

    public int networkCount() {
        return networks.size();
    }

    private void tick() {
        processDirtyTopology();
        processDirtyPower();

        long now = level.getGameTime();
        if (lastWearTick == Long.MIN_VALUE || now - lastWearTick >= WEAR_INTERVAL_TICKS) {
            double dt = lastWearTick == Long.MIN_VALUE ? 1.0 : (now - lastWearTick) / 20.0;
            lastWearTick = now;
            if (dt > 0.0 && dt <= 60.0) {
                runWearTick(dt);
            }
        }
    }

    private void processDirtyTopology() {
        if (dirtyTopology.isEmpty()) return;

        Set<BlockPos> seeds = new HashSet<>(dirtyTopology);
        dirtyTopology.clear();

        // 影響を受ける既存ネットワークを解体し、メンバーも再探索シードに加える
        Set<Long> affectedNets = new HashSet<>();
        for (BlockPos pos : seeds) {
            Long netId = posToNetwork.get(pos);
            if (netId != null) affectedNets.add(netId);
        }
        for (Long netId : affectedNets) {
            ManagedNetwork old = networks.remove(netId);
            dirtyPowerNetworks.remove(netId);
            if (old != null) {
                for (BlockPos member : old.positions) {
                    posToNetwork.remove(member);
                    seeds.add(member);
                }
            }
        }

        // 連結成分をBFSで再構築（最小座標をノード0として基準軸にする）
        Set<BlockPos> visited = new HashSet<>();
        for (BlockPos seed : seeds) {
            if (visited.contains(seed)) continue;
            KineticNode startNode = nodeAt(seed);
            if (startNode == null) {
                posToNetwork.remove(seed);
                continue;
            }

            List<BlockPos> component = new ArrayList<>();
            Map<BlockPos, List<KineticNode.Edge>> rawEdges = new HashMap<>();
            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
            visited.add(seed);
            queue.add(seed);

            while (!queue.isEmpty() && component.size() <= KineticSolver.MAX_NODES) {
                BlockPos current = queue.poll();
                KineticNode node = nodeAt(current);
                if (node == null) continue;
                component.add(current);
                List<KineticNode.Edge> edges = node.kineticEdges(level);
                rawEdges.put(current, edges);
                for (KineticNode.Edge edge : edges) {
                    BlockPos target = edge.target().immutable();
                    if (!visited.contains(target) && nodeAt(target) != null && isMutualOrValidTarget(target, current)) {
                        visited.add(target);
                        queue.add(target);
                    }
                }
            }

            if (component.isEmpty()) continue;

            // 最小座標ノードを基準ノード0にする（決定性保証）
            component.sort(Comparator.comparingInt((BlockPos p) -> p.getX())
                    .thenComparingInt(BlockPos::getY)
                    .thenComparingInt(BlockPos::getZ));

            Map<BlockPos, Integer> indexMap = new HashMap<>(component.size() * 2);
            for (int i = 0; i < component.size(); i++) {
                indexMap.put(component.get(i), i);
            }

            List<KineticSolver.EdgeSpec> edgeSpecs = new ArrayList<>();
            for (int i = 0; i < component.size(); i++) {
                BlockPos pos = component.get(i);
                List<KineticNode.Edge> edges = rawEdges.getOrDefault(pos, List.of());
                for (KineticNode.Edge edge : edges) {
                    Integer j = indexMap.get(edge.target());
                    if (j != null && j != i) {
                        edgeSpecs.add(new KineticSolver.EdgeSpec(i, j, edge.ratioToTarget(), edge.meshFrictionNm(), edge.slipTorqueNm()));
                    }
                }
            }

            KineticSolver.Topology topology = KineticSolver.analyzeTopology(component.size(), edgeSpecs);
            long id = nextNetworkId++;
            ManagedNetwork network = new ManagedNetwork(id, List.copyOf(component), topology);
            networks.put(id, network);
            for (BlockPos member : component) {
                posToNetwork.put(member, id);
            }
            solveAndNotify(network);
        }
    }

    private boolean isMutualOrValidTarget(BlockPos target, BlockPos source) {
        KineticNode targetNode = nodeAt(target);
        if (targetNode == null) return false;
        for (KineticNode.Edge reverse : targetNode.kineticEdges(level)) {
            if (reverse.target().equals(source)) return true;
        }
        return false;
    }

    private void processDirtyPower() {
        if (dirtyPowerNetworks.isEmpty()) return;
        List<Long> toSolve = new ArrayList<>(dirtyPowerNetworks);
        dirtyPowerNetworks.clear();
        for (Long netId : toSolve) {
            ManagedNetwork net = networks.get(netId);
            if (net != null) {
                solveAndNotify(net);
            }
        }
    }

    private void solveAndNotify(ManagedNetwork net) {
        List<KineticSolver.NodeSpec> specs = new ArrayList<>(net.positions.size());
        for (int i = 0; i < net.positions.size(); i++) {
            BlockPos pos = net.positions.get(i);
            KineticNode node = nodeAt(pos);
            if (node == null) {
                markTopologyDirty(pos);
                return;
            }
            KineticSolver.NodeSpec raw = node.kineticSpec(level);
            specs.add(new KineticSolver.NodeSpec(
                    i,
                    raw.coulombFrictionNm(),
                    raw.viscousCoeffNmPerRadS(),
                    raw.ratedTorqueNm(),
                    raw.ratedOmegaRadS(),
                    raw.source(),
                    raw.load()
            ));
        }
        KineticSolver.SolveResult result = KineticSolver.solve(net.topology, specs);
        net.result = result;

        BlockPos jamPos = result.jamNodeIndex() >= 0 && result.jamNodeIndex() < net.positions.size()
                ? net.positions.get(result.jamNodeIndex())
                : null;

        for (int i = 0; i < net.positions.size(); i++) {
            BlockPos pos = net.positions.get(i);
            KineticNode node = nodeAt(pos);
            if (node == null) continue;
            KineticNode.NodeState state = new KineticNode.NodeState(
                    net.id,
                    result.status(),
                    result.nodeOmegaRadS()[i],
                    result.nodeTorqueNm()[i],
                    result.nodeLoadPowerW()[i],
                    result.sourcePowerW(),
                    result.lossPowerW(),
                    result.beltSlipping(),
                    jamPos
            );
            node.onKineticState(level, state);
        }
    }

    private void runWearTick(double dtSeconds) {
        List<ManagedNetwork> snapshot = new ArrayList<>(networks.values());
        for (ManagedNetwork net : snapshot) {
            KineticSolver.SolveResult result = net.result;
            if (result == null || result.status() != KineticStatus.RUNNING) continue;
            for (int i = 0; i < net.positions.size(); i++) {
                BlockPos pos = net.positions.get(i);
                KineticNode node = nodeAt(pos);
                if (node == null) continue;
                KineticNode.NodeState state = new KineticNode.NodeState(
                        net.id,
                        result.status(),
                        result.nodeOmegaRadS()[i],
                        result.nodeTorqueNm()[i],
                        result.nodeLoadPowerW()[i],
                        result.sourcePowerW(),
                        result.lossPowerW(),
                        result.beltSlipping(),
                        null
                );
                node.onKineticWearTick(level, state, dtSeconds);
            }
        }
    }

    private KineticNode nodeAt(BlockPos pos) {
        if (!level.hasChunkAt(pos)) return null;
        BlockEntity be = level.getBlockEntity(pos);
        return be instanceof KineticNode node && !be.isRemoved() ? node : null;
    }
}
