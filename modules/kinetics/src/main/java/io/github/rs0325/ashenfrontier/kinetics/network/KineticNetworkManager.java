package io.github.rs0325.ashenfrontier.kinetics.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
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
 * - トポロジBFS再構築はブロック設置/破壊/向き変更/クラッチ切替/チャンク読込・アンロード時のみ実行（定常時は0回）。
 * - 出力/負荷変更時は解析済みトポロジを再利用して閉形式一次式のみO(1)で再評価する。
 * - 摩耗・シャーピン検査は稼働中ネットワークのみ20 tick（1 REAL秒）ごとに実行する。
 */
public final class KineticNetworkManager {
    private static final int WEAR_INTERVAL_TICKS = 20;
    private static final int OVERSIZE_COLLECT_CAP = 4096;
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
        NeoForge.EVENT_BUS.addListener((ChunkEvent.Unload event) -> {
            if (event.getLevel() instanceof ServerLevel serverLevel) {
                KineticNetworkManager mgr = LEVELS.get(serverLevel);
                if (mgr != null) mgr.onChunkUnload(event.getChunk().getPos());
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

    /** 現在管理中の全回転動力ネットワークの総ノード数を返す。 */
    public int totalNodeCount() {
        return posToNetwork.size();
    }

    /** チャンクアンロード時に該当チャンクを含む動力網を解体し、他チャンクの残存ノードを再評価対象へ戻す。 */
    public void onChunkUnload(ChunkPos chunkPos) {
        Set<Long> affected = new HashSet<>();
        for (Map.Entry<BlockPos, Long> entry : posToNetwork.entrySet()) {
            if (ChunkPos.asLong(entry.getKey()) == chunkPos.toLong()) {
                affected.add(entry.getValue());
            }
        }
        for (Long netId : affected) {
            ManagedNetwork old = networks.remove(netId);
            dirtyPowerNetworks.remove(netId);
            if (old == null) continue;
            for (BlockPos member : old.positions) {
                posToNetwork.remove(member);
                if (ChunkPos.asLong(member) != chunkPos.toLong()) {
                    dirtyTopology.add(member);
                }
            }
        }
        dirtyTopology.removeIf(p -> ChunkPos.asLong(p) == chunkPos.toLong());
    }

    /** ブロック設置・破壊・向き変更・ベルト接続・クラッチ切替・チャンク読込時にトポロジ再構築を予約する。 */
    public void markTopologyDirty(BlockPos pos) {
        addDirtyWithNetwork(pos);
        for (Direction dir : Direction.values()) {
            addDirtyWithNetwork(pos.relative(dir));
        }
        KineticNode node = KineticNode.Registry.find(level, pos);
        if (node != null) {
            for (KineticNode.Edge edge : node.kineticEdges(level)) {
                addDirtyWithNetwork(edge.target());
            }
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
            markTopologyDirty(pos);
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
        disbandNetworksFor(seeds);

        Set<BlockPos> visited = new HashSet<>();
        List<BlockPos> seedList = new ArrayList<>(seeds);
        for (int sIdx = 0; sIdx < seedList.size(); sIdx++) {
            BlockPos seed = seedList.get(sIdx);
            if (visited.contains(seed)) continue;
            KineticNode startNode = KineticNode.Registry.find(level, seed);
            if (startNode == null) {
                posToNetwork.remove(seed);
                continue;
            }

            List<BlockPos> component = new ArrayList<>();
            Map<BlockPos, List<KineticNode.Edge>> rawEdges = new HashMap<>();
            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
            visited.add(seed);
            queue.add(seed);

            // 256ノード上限を超えても連結成分全体（安全上限4096）を回収して全体をJAMMED停止し、孤立・部分稼働を防ぐ
            while (!queue.isEmpty() && component.size() < OVERSIZE_COLLECT_CAP) {
                BlockPos current = queue.poll();
                // 非隣接ベルト等で既存別網へ到達した場合は即解体し、ゾンビ網の並存を防ぐ
                Long foreignNet = posToNetwork.get(current);
                if (foreignNet != null) {
                    ManagedNetwork old = networks.remove(foreignNet);
                    dirtyPowerNetworks.remove(foreignNet);
                    if (old != null) {
                        for (BlockPos m : old.positions) {
                            posToNetwork.remove(m);
                            if (seeds.add(m)) seedList.add(m);
                        }
                    }
                }
                KineticNode node = KineticNode.Registry.find(level, current);
                if (node == null) continue;
                component.add(current);
                List<KineticNode.Edge> edges = node.kineticEdges(level);
                rawEdges.put(current, edges);
                for (KineticNode.Edge edge : edges) {
                    BlockPos target = edge.target().immutable();
                    if (!visited.contains(target) && isMutualTarget(target, current)) {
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

    private void disbandNetworksFor(Set<BlockPos> seeds) {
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
    }

    private boolean isMutualTarget(BlockPos target, BlockPos source) {
        KineticNode targetNode = KineticNode.Registry.find(level, target);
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
        for (BlockPos pos : net.positions) {
            KineticNode node = KineticNode.Registry.find(level, pos);
            if (node == null) {
                markTopologyDirty(pos);
                return;
            }
            specs.add(node.kineticSpec(level));
        }
        KineticSolver.SolveResult result = KineticSolver.solve(net.topology, specs);
        net.result = result;

        BlockPos jamPos = result.jamNodeIndex() >= 0 && result.jamNodeIndex() < net.positions.size()
                ? net.positions.get(result.jamNodeIndex())
                : null;

        for (int i = 0; i < net.positions.size(); i++) {
            BlockPos pos = net.positions.get(i);
            KineticNode node = KineticNode.Registry.find(level, pos);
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
                KineticNode node = KineticNode.Registry.find(level, pos);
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
}
