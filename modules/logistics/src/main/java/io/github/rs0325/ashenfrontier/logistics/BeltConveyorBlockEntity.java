package io.github.rs0325.ashenfrontier.logistics;

import io.github.rs0325.ashenfrontier.core.logistics.LogisticsEndpoint;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNode;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticSolver;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import io.github.rs0325.ashenfrontier.kinetics.network.Rational;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 織布ベルトコンベアのBlockEntity。
 * 同一向き直線連結の最大16 Bを1スパン（1 KineticNetwork負荷ノード）へ集約し、
 * スパン内任意ブロック側面への軸接続で一体駆動する。
 * ItemEntityを一切生成せず、終端満杯時はベルト上で整列停止してスリープする。
 */
public final class BeltConveyorBlockEntity extends BlockEntity implements LogisticsEndpoint {
    private static final int MAX_LINE_SCAN = 256;

    private ItemStack item = ItemStack.EMPTY;
    private double progress; // 0.0..1.0 within this 1m block
    private KineticStatus kineticStatus = KineticStatus.IDLE;
    private double omegaRadS;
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

    public static SpanInfo resolveSpan(ServerLevel level, BlockPos origin) {
        BlockState originState = level.getBlockState(origin);
        if (!(originState.getBlock() instanceof BeltConveyorBlock)) {
            return new SpanInfo(List.of(origin.immutable()), Direction.NORTH, 0,
                    LogisticsMath.beltRequiredTorqueNm(1, 0));
        }
        Direction facing = originState.getValue(BeltConveyorBlock.FACING);

        // 1. 入力側（後方）終端まで遡る
        BlockPos start = origin.immutable();
        Set<BlockPos> seenBack = new HashSet<>();
        seenBack.add(start);
        for (int i = 0; i < MAX_LINE_SCAN; i++) {
            BlockPos prev = prevBeltPos(level, start, facing);
            if (prev == null || !seenBack.add(prev)) break;
            start = prev;
        }

        // 2. 出力側（前方）終端まで直列収集する
        List<BlockPos> line = new ArrayList<>();
        Set<BlockPos> seenFwd = new HashSet<>();
        BlockPos cur = start;
        for (int i = 0; i < MAX_LINE_SCAN && cur != null && seenFwd.add(cur); i++) {
            line.add(cur);
            cur = nextBeltPos(level, cur, facing);
        }

        int idx = line.indexOf(origin);
        if (idx < 0) {
            return new SpanInfo(List.of(origin.immutable()), facing, 0,
                    LogisticsMath.beltRequiredTorqueNm(1, 0));
        }

        // 3. 最大16 Bごとの決定的なスパンへ分割
        int chunkStart = (idx / LogisticsMath.BELT_MAX_SPAN) * LogisticsMath.BELT_MAX_SPAN;
        int chunkEnd = Math.min(line.size(), chunkStart + LogisticsMath.BELT_MAX_SPAN);
        List<BlockPos> spanBlocks = List.copyOf(line.subList(chunkStart, chunkEnd));

        int asc = 0;
        int desc = 0;
        for (BlockPos p : spanBlocks) {
            BeltSlope slope = level.getBlockState(p).getValue(BeltConveyorBlock.SLOPE);
            if (slope == BeltSlope.ASCENDING) asc++;
            else if (slope == BeltSlope.DESCENDING) desc++;
        }
        int deltaY = Math.max(0, asc - desc);
        double tauReq = LogisticsMath.beltRequiredTorqueNm(spanBlocks.size(), deltaY);
        return new SpanInfo(spanBlocks, facing, deltaY, tauReq);
    }

    private static BlockPos nextBeltPos(ServerLevel level, BlockPos pos, Direction facing) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof BeltConveyorBlock)) return null;
        BeltSlope slope = state.getValue(BeltConveyorBlock.SLOPE);
        if (slope == BeltSlope.ASCENDING) {
            BlockPos up = pos.relative(facing).above();
            return isMatchingBelt(level, up, facing, BeltSlope.FLAT, BeltSlope.ASCENDING) ? up : null;
        }
        if (slope == BeltSlope.FLAT) {
            BlockPos fwd = pos.relative(facing);
            if (isMatchingBelt(level, fwd, facing, BeltSlope.FLAT, BeltSlope.ASCENDING)) return fwd;
            BlockPos down = pos.relative(facing).below();
            if (isMatchingBelt(level, down, facing, BeltSlope.DESCENDING)) return down;
            return null;
        }
        // DESCENDING
        BlockPos down = pos.relative(facing).below();
        return isMatchingBelt(level, down, facing, BeltSlope.DESCENDING, BeltSlope.FLAT) ? down : null;
    }

    private static BlockPos prevBeltPos(ServerLevel level, BlockPos pos, Direction facing) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof BeltConveyorBlock)) return null;
        BeltSlope slope = state.getValue(BeltConveyorBlock.SLOPE);
        Direction back = facing.getOpposite();
        if (slope == BeltSlope.DESCENDING) {
            BlockPos upBack = pos.relative(back).above();
            return isMatchingBelt(level, upBack, facing, BeltSlope.FLAT, BeltSlope.DESCENDING) ? upBack : null;
        }
        // FLAT or ASCENDING
        BlockPos downBack = pos.relative(back).below();
        if (isMatchingBelt(level, downBack, facing, BeltSlope.ASCENDING)) return downBack;
        BlockPos flatBack = pos.relative(back);
        if (isMatchingBelt(level, flatBack, facing, BeltSlope.FLAT)) return flatBack;
        if (slope == BeltSlope.FLAT) {
            BlockPos upBack = pos.relative(back).above();
            if (isMatchingBelt(level, upBack, facing, BeltSlope.DESCENDING)) return upBack;
        }
        return null;
    }

    private static boolean isMatchingBelt(ServerLevel level, BlockPos pos, Direction facing, BeltSlope... allowed) {
        if (!level.hasChunkAt(pos)) return false;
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

    /** スパンの構成（長さ・傾斜）変化時に接続中の動力網トポロジを再評価する。 */
    public static void notifySpanTopologyChanged(ServerLevel level, BlockPos pos) {
        SpanInfo span = resolveSpan(level, pos);
        KineticNetworkManager mgr = KineticNetworkManager.get(level);
        List<BlockPos> attachments = findAttachmentBlocks(level, span);
        if (attachments.isEmpty()) {
            propagateKineticState(level, span, KineticNode.NodeState.IDLE);
        } else {
            for (BlockPos attach : attachments) {
                mgr.markTopologyDirty(attach);
            }
        }
        mgr.markTopologyDirty(pos);
        if (level.getBlockEntity(span.controller()) instanceof BeltConveyorBlockEntity ctrl) {
            ctrl.wakeSpan(level);
        }
    }

    /** 隣接ブロック変化時に軸接続の有無と下流空きを再確認する。 */
    void onNeighborChanged(ServerLevel level) {
        SpanInfo span = resolveSpan(level, worldPosition);
        List<BlockPos> attachments = findAttachmentBlocks(level, span);
        if (attachments.isEmpty() && (kineticStatus != KineticStatus.IDLE || omegaRadS != 0.0)) {
            propagateKineticState(level, span, KineticNode.NodeState.IDLE);
        }
        wakeSpan(level);
    }

    /** スパン内で側面（CW/CCW）に外部KineticNodeが接続されているブロック一覧を返す。 */
    private static List<BlockPos> findAttachmentBlocks(ServerLevel level, SpanInfo span) {
        List<BlockPos> result = new ArrayList<>();
        Direction cw = span.facing().getClockWise();
        Direction ccw = span.facing().getCounterClockWise();
        for (BlockPos p : span.blocks()) {
            if (isNonBeltKineticNeighbor(level, p.relative(cw), cw.getOpposite())
                    || isNonBeltKineticNeighbor(level, p.relative(ccw), ccw.getOpposite())) {
                result.add(p);
            }
        }
        return result;
    }

    private static boolean isNonBeltKineticNeighbor(ServerLevel level, BlockPos neighborPos, Direction sideOnNeighbor) {
        if (!level.hasChunkAt(neighborPos)) return false;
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
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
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
        boolean hasCw = isNonBeltKineticNeighbor(level, selfPos.relative(cw), cw.getOpposite());
        boolean hasCcw = isNonBeltKineticNeighbor(level, selfPos.relative(ccw), ccw.getOpposite());
        if (!hasCw && !hasCcw) return null;

        return new KineticNode() {
            @Override
            public int coaxialPortSign(ServerLevel srv, Direction face) {
                return (face == cw || face == ccw) ? 1 : 0;
            }

            @Override
            public List<Edge> kineticEdges(ServerLevel srv) {
                List<Edge> edges = new ArrayList<>();
                if (isNonBeltKineticNeighbor(srv, selfPos.relative(cw), cw.getOpposite())) {
                    KineticNode n = KineticNode.Registry.find(srv, selfPos.relative(cw));
                    if (n != null) {
                        int s = n.coaxialPortSign(srv, cw.getOpposite());
                        if (s != 0) edges.add(Edge.rigid(selfPos.relative(cw), Rational.of(s, 1), 0.0));
                    }
                }
                if (isNonBeltKineticNeighbor(srv, selfPos.relative(ccw), ccw.getOpposite())) {
                    KineticNode n = KineticNode.Registry.find(srv, selfPos.relative(ccw));
                    if (n != null) {
                        int s = n.coaxialPortSign(srv, ccw.getOpposite());
                        if (s != 0) edges.add(Edge.rigid(selfPos.relative(ccw), Rational.of(s, 1), 0.0));
                    }
                }
                // 同一スパンに複数の軸接続がある場合は1:1剛体連結し、二重負荷にならないようにする
                SpanInfo span = resolveSpan(srv, selfPos);
                List<BlockPos> attachments = findAttachmentBlocks(srv, span);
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
                List<BlockPos> attachments = findAttachmentBlocks(srv, span);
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
        };
    }

    /** スパンコントローラ（先頭/入力端ブロック）を起床させる。 */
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
        // コントローラでなくなっていたら新コントローラへ委譲
        if (!worldPosition.equals(span.controller())) {
            if (level.getBlockEntity(span.controller()) instanceof BeltConveyorBlockEntity ctrl) {
                ctrl.wakeAsController(level, span);
            }
            return;
        }
        if (kineticStatus != KineticStatus.RUNNING || Math.abs(omegaRadS) < LogisticsMath.BELT_MIN_OMEGA_RAD_S) {
            return;
        }

        ticking = true;
        try {
            executedTickCount++;
            double dtSeconds = LogisticsMath.BELT_INTERVAL_TICKS / 20.0;
            double step = LogisticsMath.beltSpeedMps(omegaRadS) * dtSeconds;
            int len = span.length();
            boolean anyChanged = false;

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
                        // 下流LogisticsEndpointへ移送（ItemEntityは一切生成しない）
                        Optional<EndpointWithSide> down = resolveExitEndpoint(level, posI, span.facing());
                        if (down.isPresent()) {
                            ItemStack leftover = down.get().endpoint().insert(level, down.get().side(), beltI.item.copy(), false);
                            if (leftover.getCount() != beltI.item.getCount()) {
                                beltI.item = leftover;
                                beltI.progress = leftover.isEmpty() ? 0.0 : 1.0;
                                beltI.syncClient(level);
                                anyChanged = true;
                                LogisticsWakeup.wakeAdjacent(level, posI);
                                continue;
                            }
                        }
                        // 下流満杯・未接続時はベルト終端で整列停止
                        if (beltI.progress < 1.0) {
                            beltI.progress = 1.0;
                            beltI.syncClient(level);
                            anyChanged = true;
                        }
                    } else {
                        beltI.progress = nextProg;
                        beltI.syncClient(level);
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
                        } else if (beltI.progress < 1.0) {
                            beltI.progress = 1.0;
                            beltI.syncClient(level);
                            anyChanged = true;
                        }
                    } else {
                        beltI.progress = Math.min(1.0, nextProg);
                        beltI.syncClient(level);
                        anyChanged = true;
                    }
                }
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
        if (kineticStatus != KineticStatus.RUNNING || Math.abs(omegaRadS) < LogisticsMath.BELT_MIN_OMEGA_RAD_S) {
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
                    if (down.get().endpoint().insert(level, down.get().side(), probe, true).isEmpty()) {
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
        return topEp.map(ep -> new EndpointWithSide(ep, Direction.UP));
    }

    private void syncClient(ServerLevel level) {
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
        if (!simulate) {
            item.shrink(take);
            if (item.isEmpty()) {
                item = ItemStack.EMPTY;
                progress = 0.0;
            }
            syncClient(level);
            wakeSpan(level);
        }
        return out;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel serverLevel) {
            notifySpanTopologyChanged(serverLevel, worldPosition);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!item.isEmpty()) tag.put("item", item.save(registries));
        tag.putDouble("progress", progress);
        tag.putString("kinetic_status", kineticStatus.name());
        tag.putDouble("omega", omegaRadS);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        item = tag.contains("item") ? ItemStack.parseOptional(registries, tag.getCompound("item")) : ItemStack.EMPTY;
        progress = tag.getDouble("progress");
        try {
            kineticStatus = tag.contains("kinetic_status") ? KineticStatus.valueOf(tag.getString("kinetic_status")) : KineticStatus.IDLE;
        } catch (IllegalArgumentException ignored) {
            kineticStatus = KineticStatus.IDLE;
        }
        omegaRadS = tag.getDouble("omega");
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
