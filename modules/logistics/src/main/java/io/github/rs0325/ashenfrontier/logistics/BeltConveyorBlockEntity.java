package io.github.rs0325.ashenfrontier.logistics;

import io.github.rs0325.ashenfrontier.core.logistics.LogisticsEndpoint;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNode;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticSolver;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import io.github.rs0325.ashenfrontier.kinetics.network.Rational;
import io.github.rs0325.ashenfrontier.primitive.StationFoodAging;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 織布ベルトコンベアのBlockEntity。
 * 同一向き直線連結の最大16 Bを1スパン（1 KineticNetwork負荷ノード）へ集約し、
 * スパン内任意ブロック側面への軸接続で一体駆動する。
 * ItemEntityを一切生成せず、終端満杯時はベルト上で整列停止してスリープする。
 * 同期は離散状態変化（搬入出・速度変化・整列停止切替）時のみ送り、クライアントで時刻補間する。
 */
public final class BeltConveyorBlockEntity extends BlockEntity implements LogisticsEndpoint {
    private static final int MAX_LINE_SCAN = 256;
    private static final double OVERLOAD_GRACE_SECONDS = 60.0;
    private static final Map<ServerLevel, Set<BlockPos>> LOADED_BELTS = new IdentityHashMap<>();

    private ItemStack item = ItemStack.EMPTY;
    private double progress; // 0.0..1.0 within this 1m block
    private long lastSyncGameTime;
    private KineticStatus kineticStatus = KineticStatus.IDLE;
    private double omegaRadS;
    private double overloadSeconds;
    private double wearRatio;
    private boolean wornOut;
    private boolean scheduled;
    private boolean ticking;
    private int executedTickCount;

    public BeltConveyorBlockEntity(BlockPos pos, BlockState state) {
        super(LogisticsContent.BELT_CONVEYOR_ENTITY.get(), pos, state);
    }

    public ItemStack item() {
        return item;
    }

    public double progress() {
        return progress;
    }

    public long lastSyncGameTime() {
        return lastSyncGameTime;
    }

    public KineticStatus kineticStatus() {
        return kineticStatus;
    }

    public double omegaRadS() {
        return omegaRadS;
    }

    public boolean isSleeping() {
        return !scheduled;
    }

    public int executedTickCount() {
        return executedTickCount;
    }

    public double wearRatio() {
        return wearRatio;
    }

    public boolean isWornOut() {
        return wornOut;
    }

    /** 摩耗停止したコンベアスパンを現地修理する。 */
    public void repairSpan(ServerLevel level) {
        SpanInfo span = resolveSpan(level, worldPosition);
        if (level.getBlockEntity(span.controller()) instanceof BeltConveyorBlockEntity ctrl) {
            ctrl.overloadSeconds = 0.0;
            ctrl.wearRatio = 0.0;
            ctrl.wornOut = false;
            ctrl.syncClient(level);
            ctrl.wakeSpan(level);
        }
    }

    /** 同一向き直線連結の最大16 Bスパン情報。 */
    public record SpanInfo(List<BlockPos> blocks, Direction facing, int deltaY, double requiredTorqueNm) {
        public BlockPos controller() {
            return blocks.getFirst();
        }

        public BlockPos head() {
            return blocks.getLast();
        }

        public int length() {
            return blocks.size();
        }
    }

    /** 直線連結されたベルト列全体を収集する（unloadingChunkが指定されていればそのチャンクを除外する）。 */
    public static List<BlockPos> collectFullLine(ServerLevel level, BlockPos origin, ChunkPos unloadingChunk) {
        if (!isLoaded(level, origin, unloadingChunk)) return List.of();
        BlockState originState = level.getBlockState(origin);
        if (!(originState.getBlock() instanceof BeltConveyorBlock)) return List.of();
        Direction facing = originState.getValue(BeltConveyorBlock.FACING);

        BlockPos start = origin.immutable();
        Set<BlockPos> seenBack = new HashSet<>();
        seenBack.add(start);
        for (int i = 0; i < MAX_LINE_SCAN; i++) {
            BlockPos prev = prevBeltPos(level, start, facing, unloadingChunk);
            if (prev == null || !seenBack.add(prev)) break;
            start = prev;
        }

        List<BlockPos> line = new ArrayList<>();
        Set<BlockPos> seenFwd = new HashSet<>();
        BlockPos cur = start;
        for (int i = 0; i < MAX_LINE_SCAN && cur != null && seenFwd.add(cur); i++) {
            line.add(cur);
            cur = nextBeltPos(level, cur, facing, unloadingChunk);
        }
        return line;
    }

    /** 直線連結列を最大16 Bごとのスパン一覧へ分割する。 */
    public static List<SpanInfo> splitLineToSpans(ServerLevel level, List<BlockPos> line, Direction facing) {
        if (line.isEmpty()) return List.of();
        List<SpanInfo> spans = new ArrayList<>();
        for (int start = 0; start < line.size(); start += LogisticsMath.BELT_MAX_SPAN) {
            int end = Math.min(line.size(), start + LogisticsMath.BELT_MAX_SPAN);
            List<BlockPos> sub = List.copyOf(line.subList(start, end));
            int asc = 0;
            int desc = 0;
            for (BlockPos p : sub) {
                BeltSlope slope = level.getBlockState(p).getValue(BeltConveyorBlock.SLOPE);
                if (slope == BeltSlope.ASCENDING) asc++;
                else if (slope == BeltSlope.DESCENDING) desc++;
            }
            int deltaY = Math.max(0, asc - desc);
            double tauReq = LogisticsMath.beltRequiredTorqueNm(sub.size(), deltaY);
            spans.add(new SpanInfo(sub, facing, deltaY, tauReq));
        }
        return spans;
    }

    public static SpanInfo resolveSpan(ServerLevel level, BlockPos origin) {
        return resolveSpan(level, origin, null);
    }

    public static SpanInfo resolveSpan(ServerLevel level, BlockPos origin, ChunkPos unloadingChunk) {
        if (!isLoaded(level, origin, unloadingChunk)) {
            return new SpanInfo(List.of(origin.immutable()), Direction.NORTH, 0,
                    LogisticsMath.beltRequiredTorqueNm(1, 0));
        }
        BlockState originState = level.getBlockState(origin);
        if (!(originState.getBlock() instanceof BeltConveyorBlock)) {
            return new SpanInfo(List.of(origin.immutable()), Direction.NORTH, 0,
                    LogisticsMath.beltRequiredTorqueNm(1, 0));
        }
        Direction facing = originState.getValue(BeltConveyorBlock.FACING);
        List<BlockPos> line = collectFullLine(level, origin, unloadingChunk);
        int idx = line.indexOf(origin);
        if (idx < 0) {
            return new SpanInfo(List.of(origin.immutable()), facing, 0,
                    LogisticsMath.beltRequiredTorqueNm(1, 0));
        }
        List<SpanInfo> spans = splitLineToSpans(level, line, facing);
        return spans.get(idx / LogisticsMath.BELT_MAX_SPAN);
    }

    private static boolean isLoaded(ServerLevel level, BlockPos pos, ChunkPos unloadingChunk) {
        if (!level.hasChunkAt(pos)) return false;
        if (unloadingChunk != null && ChunkPos.asLong(pos) == unloadingChunk.toLong()) return false;
        return true;
    }

    private static BlockPos nextBeltPos(ServerLevel level, BlockPos pos, Direction facing, ChunkPos unloadingChunk) {
        if (!isLoaded(level, pos, unloadingChunk)) return null;
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof BeltConveyorBlock)) return null;
        BeltSlope slope = state.getValue(BeltConveyorBlock.SLOPE);
        if (slope == BeltSlope.ASCENDING) {
            BlockPos up = pos.relative(facing).above();
            return isMatchingBelt(level, up, facing, unloadingChunk, BeltSlope.FLAT, BeltSlope.ASCENDING) ? up : null;
        }
        if (slope == BeltSlope.FLAT) {
            BlockPos fwd = pos.relative(facing);
            if (isMatchingBelt(level, fwd, facing, unloadingChunk, BeltSlope.FLAT, BeltSlope.ASCENDING)) return fwd;
            BlockPos down = pos.relative(facing).below();
            if (isMatchingBelt(level, down, facing, unloadingChunk, BeltSlope.DESCENDING)) return down;
            return null;
        }
        // DESCENDING
        BlockPos down = pos.relative(facing).below();
        return isMatchingBelt(level, down, facing, unloadingChunk, BeltSlope.DESCENDING, BeltSlope.FLAT) ? down : null;
    }

    private static BlockPos prevBeltPos(ServerLevel level, BlockPos pos, Direction facing, ChunkPos unloadingChunk) {
        if (!isLoaded(level, pos, unloadingChunk)) return null;
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof BeltConveyorBlock)) return null;
        BeltSlope slope = state.getValue(BeltConveyorBlock.SLOPE);
        Direction back = facing.getOpposite();
        if (slope == BeltSlope.DESCENDING) {
            BlockPos upBack = pos.relative(back).above();
            return isMatchingBelt(level, upBack, facing, unloadingChunk, BeltSlope.FLAT, BeltSlope.DESCENDING) ? upBack : null;
        }
        BlockPos downBack = pos.relative(back).below();
        if (isMatchingBelt(level, downBack, facing, unloadingChunk, BeltSlope.ASCENDING)) return downBack;
        BlockPos flatBack = pos.relative(back);
        if (isMatchingBelt(level, flatBack, facing, unloadingChunk, BeltSlope.FLAT)) return flatBack;
        if (slope == BeltSlope.FLAT) {
            BlockPos upBack = pos.relative(back).above();
            if (isMatchingBelt(level, upBack, facing, unloadingChunk, BeltSlope.DESCENDING)) return upBack;
        }
        return null;
    }

    private static boolean isMatchingBelt(ServerLevel level, BlockPos pos, Direction facing,
                                          ChunkPos unloadingChunk, BeltSlope... allowed) {
        if (!isLoaded(level, pos, unloadingChunk)) return false;
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof BeltConveyorBlock) || s.getValue(BeltConveyorBlock.FACING) != facing) {
            return false;
        }
        BeltSlope slope = s.getValue(BeltConveyorBlock.SLOPE);
        for (BeltSlope a : allowed) {
            if (slope == a) return true;
        }
        return false;
    }

    /**
     * 対象位置の直線ベルト列全体（16B分割後の全サブスパン含む）のトポロジ・動力状態を再評価する。
     */
    public static void notifySpanTopologyChanged(ServerLevel level, BlockPos pos) {
        notifySpanTopologyChanged(level, pos, null);
    }

    public static void notifySpanTopologyChanged(ServerLevel level, BlockPos pos, ChunkPos unloadingChunk) {
        KineticNetworkManager mgr = KineticNetworkManager.get(level);
        if (!isLoaded(level, pos, unloadingChunk)
                || !(level.getBlockState(pos).getBlock() instanceof BeltConveyorBlock)) {
            mgr.markTopologyDirty(pos);
            return;
        }
        Direction facing = level.getBlockState(pos).getValue(BeltConveyorBlock.FACING);
        List<BlockPos> fullLine = collectFullLine(level, pos, unloadingChunk);
        List<SpanInfo> spans = splitLineToSpans(level, fullLine, facing);
        for (SpanInfo span : spans) {
            refreshSingleSpan(level, span, unloadingChunk);
        }
        mgr.markTopologyDirty(pos);
    }

    /** 向き反転・傾斜変更・破壊で分断された旧スパン群と現在位置の両方を確実に再評価する。 */
    public static void notifySplitSeedsChanged(ServerLevel level, Set<BlockPos> seeds) {
        Set<BlockPos> visited = new HashSet<>();
        KineticNetworkManager mgr = KineticNetworkManager.get(level);
        for (BlockPos seed : seeds) {
            mgr.markTopologyDirty(seed);
            if (!level.hasChunkAt(seed)) continue;
            if (!(level.getBlockState(seed).getBlock() instanceof BeltConveyorBlock)) continue;
            if (visited.contains(seed)) continue;
            Direction facing = level.getBlockState(seed).getValue(BeltConveyorBlock.FACING);
            List<BlockPos> fullLine = collectFullLine(level, seed, null);
            visited.addAll(fullLine);
            for (SpanInfo span : splitLineToSpans(level, fullLine, facing)) {
                refreshSingleSpan(level, span, null);
            }
        }
    }

    private static void refreshSingleSpan(ServerLevel level, SpanInfo span, ChunkPos unloadingChunk) {
        KineticNetworkManager mgr = KineticNetworkManager.get(level);
        List<BlockPos> attachments = findAttachmentBlocks(level, span, unloadingChunk);
        if (attachments.isEmpty()) {
            propagateKineticState(level, span, KineticNode.NodeState.IDLE);
        } else {
            for (BlockPos attach : attachments) {
                mgr.markTopologyDirty(attach);
            }
        }
        if (level.getBlockEntity(span.controller()) instanceof BeltConveyorBlockEntity ctrl) {
            ctrl.wakeSpan(level);
        }
    }

    /** チャンクアンロード時: アンロード対象チャンクに隣接するロード済みベルトスパンを再評価し、無動力稼働・旧トルクを防ぐ。 */
    public static void onChunkUnload(ServerLevel level, ChunkPos unloaded) {
        Set<BlockPos> tracked = LOADED_BELTS.get(level);
        if (tracked == null || tracked.isEmpty()) return;
        List<BlockPos> affected = new ArrayList<>();
        for (BlockPos pos : List.copyOf(tracked)) {
            int dx = Math.abs((pos.getX() >> 4) - unloaded.x);
            int dz = Math.abs((pos.getZ() >> 4) - unloaded.z);
            if (dx == 0 && dz == 0) {
                tracked.remove(pos);
            } else if (dx <= 1 && dz <= 1 && (dx + dz == 1)) {
                affected.add(pos);
            }
        }
        Set<BlockPos> handled = new HashSet<>();
        for (BlockPos pos : affected) {
            if (handled.contains(pos) || !isLoaded(level, pos, unloaded)) continue;
            if (!(level.getBlockState(pos).getBlock() instanceof BeltConveyorBlock)) continue;
            Direction facing = level.getBlockState(pos).getValue(BeltConveyorBlock.FACING);
            List<BlockPos> line = collectFullLine(level, pos, unloaded);
            handled.addAll(line);
            for (SpanInfo span : splitLineToSpans(level, line, facing)) {
                refreshSingleSpan(level, span, unloaded);
            }
        }
    }

    /** チャンクロード時: 隣接チャンクのロード済みベルトや搬送設備を再同期・起床させる。 */
    public static void onChunkLoad(ServerLevel level, ChunkPos loaded) {
        Set<BlockPos> tracked = LOADED_BELTS.get(level);
        if (tracked == null || tracked.isEmpty()) return;
        Set<BlockPos> seeds = new HashSet<>();
        for (BlockPos pos : List.copyOf(tracked)) {
            int dx = Math.abs((pos.getX() >> 4) - loaded.x);
            int dz = Math.abs((pos.getZ() >> 4) - loaded.z);
            if (dx <= 1 && dz <= 1 && (dx + dz <= 1)) {
                seeds.add(pos);
            }
        }
        if (!seeds.isEmpty()) {
            notifySplitSeedsChanged(level, seeds);
        }
    }

    public static void onLevelUnload(ServerLevel level) {
        LOADED_BELTS.remove(level);
    }

    /** 隣接ブロック変化時に軸接続の有無と下流空きを再確認する。 */
    void onNeighborChanged(ServerLevel level) {
        SpanInfo span = resolveSpan(level, worldPosition);
        List<BlockPos> attachments = findAttachmentBlocks(level, span, null);
        if (attachments.isEmpty() && (kineticStatus != KineticStatus.IDLE || omegaRadS != 0.0)) {
            propagateKineticState(level, span, KineticNode.NodeState.IDLE);
        }
        wakeSpan(level);
    }

    /** スパン内で側面（CW/CCW）に外部KineticNodeが接続されているブロック一覧を返す。 */
    private static List<BlockPos> findAttachmentBlocks(ServerLevel level, SpanInfo span, ChunkPos unloadingChunk) {
        List<BlockPos> result = new ArrayList<>();
        Direction cw = span.facing().getClockWise();
        Direction ccw = span.facing().getCounterClockWise();
        for (BlockPos p : span.blocks()) {
            if (isNonBeltKineticNeighbor(level, p.relative(cw), cw.getOpposite(), unloadingChunk)
                    || isNonBeltKineticNeighbor(level, p.relative(ccw), ccw.getOpposite(), unloadingChunk)) {
                result.add(p);
            }
        }
        return result;
    }

    private static boolean isNonBeltKineticNeighbor(ServerLevel level, BlockPos neighborPos,
                                                    Direction sideOnNeighbor, ChunkPos unloadingChunk) {
        if (!isLoaded(level, neighborPos, unloadingChunk)) return false;
        BlockEntity be = level.getBlockEntity(neighborPos);
        if (be == null || be.isRemoved() || be instanceof BeltConveyorBlockEntity) return false;
        KineticNode node = KineticNode.Registry.find(level, neighborPos);
        return node != null && node.coaxialPortSign(level, sideOnNeighbor) != 0;
    }

    private static void propagateKineticState(ServerLevel level, SpanInfo span, KineticNode.NodeState state) {
        for (BlockPos p : span.blocks()) {
            if (level.getBlockEntity(p) instanceof BeltConveyorBlockEntity belt) {
                belt.applyKineticState(level, state);
            }
        }
        if (state.status() == KineticStatus.RUNNING
                && Math.abs(state.omegaRadS()) >= LogisticsMath.BELT_MIN_OMEGA_RAD_S
                && level.getBlockEntity(span.controller()) instanceof BeltConveyorBlockEntity ctrl) {
            ctrl.wakeSpan(level);
        }
    }

    private void applyKineticState(ServerLevel level, KineticNode.NodeState state) {
        boolean changed = this.kineticStatus != state.status() || Math.abs(this.omegaRadS - state.omegaRadS()) > 1e-4;
        this.kineticStatus = state.status();
        this.omegaRadS = state.omegaRadS();
        if (changed) {
            syncClient(level);
        }
    }

    /**
     * KineticNode.Registryアダプタ。
     * スパン内で軸接続を持つブロックのみをKineticNodeとして公開し、1スパン＝1負荷ノードを実現する。
     */
    public static KineticNode kineticAdapter(ServerLevel level, BeltConveyorBlockEntity entity) {
        BlockPos selfPos = entity.getBlockPos();
        BlockState state = entity.getBlockState();
        if (!(state.getBlock() instanceof BeltConveyorBlock)) return null;
        Direction facing = state.getValue(BeltConveyorBlock.FACING);
        Direction cw = facing.getClockWise();
        Direction ccw = facing.getCounterClockWise();
        boolean hasCw = isNonBeltKineticNeighbor(level, selfPos.relative(cw), cw.getOpposite(), null);
        boolean hasCcw = isNonBeltKineticNeighbor(level, selfPos.relative(ccw), ccw.getOpposite(), null);
        if (!hasCw && !hasCcw) return null;

        return new KineticNode() {
            @Override
            public int coaxialPortSign(ServerLevel srv, Direction face) {
                return (face == cw || face == ccw) ? 1 : 0;
            }

            @Override
            public List<Edge> kineticEdges(ServerLevel srv) {
                List<Edge> edges = new ArrayList<>();
                if (isNonBeltKineticNeighbor(srv, selfPos.relative(cw), cw.getOpposite(), null)) {
                    KineticNode n = KineticNode.Registry.find(srv, selfPos.relative(cw));
                    if (n != null) {
                        int s = n.coaxialPortSign(srv, cw.getOpposite());
                        if (s != 0) edges.add(Edge.rigid(selfPos.relative(cw), Rational.of(s, 1), 0.0));
                    }
                }
                if (isNonBeltKineticNeighbor(srv, selfPos.relative(ccw), ccw.getOpposite(), null)) {
                    KineticNode n = KineticNode.Registry.find(srv, selfPos.relative(ccw));
                    if (n != null) {
                        int s = n.coaxialPortSign(srv, ccw.getOpposite());
                        if (s != 0) edges.add(Edge.rigid(selfPos.relative(ccw), Rational.of(s, 1), 0.0));
                    }
                }
                SpanInfo span = resolveSpan(srv, selfPos);
                List<BlockPos> attachments = findAttachmentBlocks(srv, span, null);
                if (attachments.size() > 1) {
                    BlockPos primary = attachments.getFirst();
                    if (selfPos.equals(primary)) {
                        for (int i = 1; i < attachments.size(); i++) {
                            edges.add(Edge.rigid(attachments.get(i), Rational.ONE, 0.0));
                        }
                    } else {
                        edges.add(Edge.rigid(primary, Rational.ONE, 0.0));
                    }
                }
                return edges;
            }

            @Override
            public KineticSolver.NodeSpec kineticSpec(ServerLevel srv) {
                SpanInfo span = resolveSpan(srv, selfPos);
                List<BlockPos> attachments = findAttachmentBlocks(srv, span, null);
                boolean isPrimary = attachments.isEmpty() || selfPos.equals(attachments.getFirst());
                KineticSolver.LoadSpec load = isPrimary
                        ? new KineticSolver.LoadSpec(true, span.requiredTorqueNm(), 0.0, LogisticsMath.BELT_MIN_OMEGA_RAD_S)
                        : KineticSolver.LoadSpec.NONE;
                return new KineticSolver.NodeSpec(
                        0.0, 0.0,
                        LogisticsMath.BELT_RATED_TORQUE_NM,
                        LogisticsMath.BELT_RATED_OMEGA_RAD_S,
                        KineticSolver.SourceSpec.NONE,
                        load
                );
            }

            @Override
            public void onKineticState(ServerLevel srv, NodeState nodeState) {
                SpanInfo span = resolveSpan(srv, selfPos);
                propagateKineticState(srv, span, nodeState);
            }

            @Override
            public void onKineticWearTick(ServerLevel srv, NodeState current, double dtSeconds) {
                if (current.status() != KineticStatus.RUNNING) return;
                SpanInfo span = resolveSpan(srv, selfPos);
                List<BlockPos> attachments = findAttachmentBlocks(srv, span, null);
                boolean isPrimary = attachments.isEmpty() || selfPos.equals(attachments.getFirst());
                if (!isPrimary) return;
                if (!(srv.getBlockEntity(span.controller()) instanceof BeltConveyorBlockEntity ctrl) || ctrl.wornOut) {
                    return;
                }
                boolean exceeded = Math.abs(current.torqueNm()) > LogisticsMath.BELT_RATED_TORQUE_NM + 1e-6
                        || Math.abs(current.omegaRadS()) > LogisticsMath.BELT_RATED_OMEGA_RAD_S + 1e-6;
                if (exceeded) {
                    ctrl.overloadSeconds += dtSeconds;
                    if (ctrl.overloadSeconds >= OVERLOAD_GRACE_SECONDS) {
                        ctrl.wearRatio = Math.min(1.0, ctrl.wearRatio + dtSeconds * 0.05);
                        if (ctrl.wearRatio >= 1.0) {
                            ctrl.wornOut = true;
                            ctrl.syncClient(srv);
                        }
                    }
                    ctrl.setChanged();
                } else {
                    if (ctrl.overloadSeconds > 0.0) {
                        ctrl.overloadSeconds = 0.0;
                    }
                    if (Math.abs(current.omegaRadS()) >= LogisticsMath.BELT_MIN_OMEGA_RAD_S) {
                        // 設計正本 2.4: 織布ベルトの平常定格内摩耗
                        ctrl.wearRatio = Math.min(1.0, ctrl.wearRatio + dtSeconds * (1.0 / 10800.0));
                        if (ctrl.wearRatio >= 1.0) {
                            ctrl.wornOut = true;
                            ctrl.syncClient(srv);
                        }
                    }
                    ctrl.setChanged();
                }
            }
        };
    }

    /** スパンコントローラ（入力端ブロック）を起床させる。 */
    public void wakeSpan(ServerLevel level) {
        if (isRemoved()) return;
        SpanInfo span = resolveSpan(level, worldPosition);
        if (level.getBlockEntity(span.controller()) instanceof BeltConveyorBlockEntity ctrl) {
            ctrl.wakeAsController(level, span);
        }
    }

    private void wakeAsController(ServerLevel level, SpanInfo span) {
        if (isRemoved() || scheduled || ticking) return;
        if (canSpanAdvance(level, span)) {
            scheduled = true;
            level.scheduleTick(worldPosition, getBlockState().getBlock(), LogisticsMath.BELT_INTERVAL_TICKS);
        }
    }

    public void onScheduledTick(ServerLevel level) {
        scheduled = false;
        if (isRemoved()) return;
        SpanInfo span = resolveSpan(level, worldPosition);
        if (!worldPosition.equals(span.controller())) {
            if (level.getBlockEntity(span.controller()) instanceof BeltConveyorBlockEntity ctrl) {
                ctrl.wakeAsController(level, span);
            }
            return;
        }
        if (wornOut || kineticStatus != KineticStatus.RUNNING || Math.abs(omegaRadS) < LogisticsMath.BELT_MIN_OMEGA_RAD_S) {
            return;
        }

        ticking = true;
        try {
            executedTickCount++;
            double dtSeconds = LogisticsMath.BELT_INTERVAL_TICKS / 20.0;
            double step = LogisticsMath.beltSpeedMps(omegaRadS) * dtSeconds;
            int len = span.length();
            boolean anyChanged = false;
            boolean tailFreed = false;

            // 出力側（len-1）から入力側（0）へ逆順処理し、終端満杯時はベルト上で整列停止する
            for (int i = len - 1; i >= 0; i--) {
                BlockPos posI = span.blocks().get(i);
                if (!(level.getBlockEntity(posI) instanceof BeltConveyorBlockEntity beltI)) continue;
                if (beltI.item.isEmpty()) {
                    beltI.progress = 0.0;
                    continue;
                }

                double nextProg = beltI.progress + step;
                if (i == len - 1) {
                    if (nextProg >= 1.0) {
                        Optional<EndpointWithSide> down = resolveExitEndpoint(level, posI, span.facing());
                        if (down.isPresent()) {
                            var finalized = StationFoodAging.finalizeTransferStack(level, posI, beltI.item, level.getGameTime());
                            if (finalized.isPresent()) {
                                ItemStack leftover = down.get().endpoint().insert(level, down.get().side(), finalized.get(), false);
                                if (leftover.getCount() != beltI.item.getCount()) {
                                    beltI.item = leftover;
                                    beltI.progress = leftover.isEmpty() ? 0.0 : 1.0;
                                    beltI.syncClient(level);
                                    anyChanged = true;
                                    if (i == 0 && leftover.isEmpty()) tailFreed = true;
                                    LogisticsWakeup.wakeAdjacent(level, posI);
                                    continue;
                                }
                            }
                        }
                        // 下流満杯・未接続時はベルト終端で整列停止（変化時のみ同期）
                        if (beltI.progress < 1.0) {
                            beltI.progress = 1.0;
                            beltI.syncClient(level);
                            anyChanged = true;
                        }
                    } else {
                        // 同一ブロック内の滑らか前進はクライアント時刻補間に任せ、過剰同期を抑える
                        beltI.progress = nextProg;
                        beltI.setChanged();
                        anyChanged = true;
                    }
                } else {
                    BlockPos posNext = span.blocks().get(i + 1);
                    if (nextProg >= 1.0 && level.getBlockEntity(posNext) instanceof BeltConveyorBlockEntity beltNext) {
                        if (beltNext.item.isEmpty()) {
                            beltNext.item = beltI.item;
                            beltNext.progress = Math.min(1.0, nextProg - 1.0);
                            beltI.item = ItemStack.EMPTY;
                            beltI.progress = 0.0;
                            beltNext.syncClient(level);
                            beltI.syncClient(level);
                            anyChanged = true;
                            if (i == 0) tailFreed = true;
                        } else if (beltI.progress < 1.0) {
                            beltI.progress = 1.0;
                            beltI.syncClient(level);
                            anyChanged = true;
                        }
                    } else {
                        beltI.progress = Math.min(1.0, nextProg);
                        beltI.setChanged();
                        anyChanged = true;
                    }
                }
            }

            // 入力端（i == 0）が空いたら上流スパン・シュート・仕分け器を起床させ、17B+連結の永久停止を防ぐ
            if (tailFreed) {
                LogisticsWakeup.wakeAdjacent(level, span.controller());
            }

            if (canSpanAdvance(level, span)) {
                scheduled = true;
                level.scheduleTick(worldPosition, getBlockState().getBlock(), LogisticsMath.BELT_INTERVAL_TICKS);
            } else if (anyChanged) {
                setChanged();
            }
        } finally {
            ticking = false;
        }
    }

    private boolean canSpanAdvance(ServerLevel level, SpanInfo span) {
        if (wornOut || kineticStatus != KineticStatus.RUNNING || Math.abs(omegaRadS) < LogisticsMath.BELT_MIN_OMEGA_RAD_S) {
            return false;
        }
        int len = span.length();
        for (int i = len - 1; i >= 0; i--) {
            BlockPos posI = span.blocks().get(i);
            if (!(level.getBlockEntity(posI) instanceof BeltConveyorBlockEntity beltI) || beltI.item.isEmpty()) {
                continue;
            }
            if (beltI.progress < 1.0 - 1e-9) {
                return true;
            }
            if (i == len - 1) {
                Optional<EndpointWithSide> down = resolveExitEndpoint(level, posI, span.facing());
                if (down.isPresent()) {
                    ItemStack probe = beltI.item.copy();
                    probe.setCount(1);
                    var finalizedProbe = StationFoodAging.finalizeTransferStack(level, posI, probe, level.getGameTime());
                    if (finalizedProbe.isPresent()
                            && down.get().endpoint().insert(level, down.get().side(), finalizedProbe.get(), true).isEmpty()) {
                        return true;
                    }
                }
            } else {
                BlockPos posNext = span.blocks().get(i + 1);
                if (level.getBlockEntity(posNext) instanceof BeltConveyorBlockEntity beltNext && beltNext.item.isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    private record EndpointWithSide(LogisticsEndpoint endpoint, Direction side) {}

    private static Optional<EndpointWithSide> resolveExitEndpoint(ServerLevel level, BlockPos headPos, Direction facing) {
        BeltSlope slope = level.getBlockState(headPos).getValue(BeltConveyorBlock.SLOPE);
        BlockPos exitPos = switch (slope) {
            case FLAT -> headPos.relative(facing);
            case ASCENDING -> headPos.relative(facing).above();
            case DESCENDING -> headPos.relative(facing).below();
        };
        Direction entrySide = facing.getOpposite();
        Optional<LogisticsEndpoint> sideEp = LogisticsEndpoint.Registry.find(level, exitPos, entrySide);
        if (sideEp.isPresent()) {
            return Optional.of(new EndpointWithSide(sideEp.get(), entrySide));
        }
        Optional<LogisticsEndpoint> topEp = LogisticsEndpoint.Registry.find(level, exitPos, Direction.UP);
        if (topEp.isPresent()) {
            return Optional.of(new EndpointWithSide(topEp.get(), Direction.UP));
        }
        // 16B境界で FLAT -> DESCENDING へ接続する下流ベルトを受け渡し可能にする
        if (slope == BeltSlope.FLAT) {
            BlockPos stepDown = headPos.relative(facing).below();
            if (level.hasChunkAt(stepDown)) {
                BlockState downState = level.getBlockState(stepDown);
                if (downState.getBlock() instanceof BeltConveyorBlock
                        && downState.getValue(BeltConveyorBlock.FACING) == facing
                        && downState.getValue(BeltConveyorBlock.SLOPE) == BeltSlope.DESCENDING) {
                    Optional<LogisticsEndpoint> downEp = LogisticsEndpoint.Registry.find(level, stepDown, entrySide);
                    if (downEp.isPresent()) {
                        return Optional.of(new EndpointWithSide(downEp.get(), entrySide));
                    }
                }
            }
        }
        return Optional.empty();
    }

    private void syncClient(ServerLevel level) {
        this.lastSyncGameTime = level.getGameTime();
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    public boolean acceptsSide(Direction side) {
        return side != Direction.DOWN;
    }

    @Override
    public ItemStack insert(ServerLevel level, Direction side, ItemStack stack, boolean simulate) {
        if (stack.isEmpty() || !acceptsSide(side)) return stack.copy();
        if (item.isEmpty()) {
            int move = Math.min(stack.getMaxStackSize(), stack.getCount());
            if (!simulate) {
                item = stack.copy();
                item.setCount(move);
                progress = 0.0;
                syncClient(level);
                wakeSpan(level);
            }
            if (move >= stack.getCount()) return ItemStack.EMPTY;
            ItemStack leftover = stack.copy();
            leftover.setCount(stack.getCount() - move);
            return leftover;
        }
        if (progress <= 0.25 && ItemStack.isSameItemSameComponents(item, stack)) {
            int space = item.getMaxStackSize() - item.getCount();
            if (space > 0) {
                int move = Math.min(space, stack.getCount());
                if (!simulate) {
                    item.grow(move);
                    syncClient(level);
                    wakeSpan(level);
                }
                if (move >= stack.getCount()) return ItemStack.EMPTY;
                ItemStack leftover = stack.copy();
                leftover.setCount(stack.getCount() - move);
                return leftover;
            }
        }
        return stack.copy();
    }

    @Override
    public ItemStack extract(ServerLevel level, Direction side, int maxCount, boolean simulate) {
        if (item.isEmpty() || maxCount <= 0) return ItemStack.EMPTY;
        int take = Math.min(maxCount, item.getCount());
        ItemStack out = item.copy();
        out.setCount(take);
        var finalized = StationFoodAging.finalizeTransferStack(level, worldPosition, out, level.getGameTime());
        if (finalized.isEmpty()) return ItemStack.EMPTY;
        if (!simulate) {
            item.shrink(take);
            if (item.isEmpty()) {
                item = ItemStack.EMPTY;
                progress = 0.0;
            }
            syncClient(level);
            wakeSpan(level);
        }
        return finalized.get();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel serverLevel) {
            LOADED_BELTS.computeIfAbsent(serverLevel, k -> new HashSet<>()).add(worldPosition.immutable());
            notifySpanTopologyChanged(serverLevel, worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level instanceof ServerLevel serverLevel) {
            Set<BlockPos> set = LOADED_BELTS.get(serverLevel);
            if (set != null) set.remove(worldPosition);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!item.isEmpty()) tag.put("item", item.save(registries));
        tag.putDouble("progress", progress);
        tag.putLong("sync_tick", lastSyncGameTime);
        tag.putString("kinetic_status", kineticStatus.name());
        tag.putDouble("omega", omegaRadS);
        if (overloadSeconds > 0.0) tag.putDouble("overload_seconds", overloadSeconds);
        if (wearRatio > 0.0) tag.putDouble("wear_ratio", wearRatio);
        if (wornOut) tag.putBoolean("worn_out", true);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        item = tag.contains("item") ? ItemStack.parseOptional(registries, tag.getCompound("item")) : ItemStack.EMPTY;
        progress = tag.getDouble("progress");
        lastSyncGameTime = tag.getLong("sync_tick");
        try {
            kineticStatus = tag.contains("kinetic_status") ? KineticStatus.valueOf(tag.getString("kinetic_status")) : KineticStatus.IDLE;
        } catch (IllegalArgumentException ignored) {
            kineticStatus = KineticStatus.IDLE;
        }
        omegaRadS = tag.getDouble("omega");
        overloadSeconds = tag.getDouble("overload_seconds");
        wearRatio = tag.getDouble("wear_ratio");
        wornOut = tag.getBoolean("worn_out");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        saveAdditional(tag, registries);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
