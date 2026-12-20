package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceKey;
import io.github.rs0325.ashenfrontier.core.water.WaterTransfers;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNode;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticSolver;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;

import java.util.List;
import java.util.Locale;

/**
 * 木製水車のBlockEntity。
 * 100 tick（5 REAL秒）周期で流れのある河川表流水（静水は {@code NO_FLOW} 停止）・非対称落差・完全水没・凍結・同軸/同一平面3B干渉を評価し、
 * 水源台帳の残量を一切消費せずに動力網へ出力を供給する。
 */
public final class WaterwheelBlockEntity extends BlockEntity implements KineticNode {
    public static final int EVAL_INTERVAL_TICKS = 100;
    private static final double DEFAULT_UNCONNECTED_TEMP_K = 293.15;

    private NodeState state = NodeState.IDLE;
    private NaturalPrimeMoverModel.WaterwheelEvaluation evaluation = NaturalPrimeMoverModel.WaterwheelEvaluation.IDLE;
    private double syncedOmega = Double.NaN;
    private KineticStatus syncedStatus = null;
    private long lastScheduledEvalTick = Long.MIN_VALUE;

    public WaterwheelBlockEntity(BlockPos pos, BlockState blockState) {
        super(KineticsContent.WATERWHEEL_ENTITY.get(), pos, blockState);
    }

    public Direction facing() {
        return getBlockState().hasProperty(WaterwheelBlock.FACING)
                ? getBlockState().getValue(WaterwheelBlock.FACING)
                : Direction.NORTH;
    }

    public Direction.Axis axis() {
        return facing().getAxis();
    }

    public NodeState kineticState() { return state; }
    public double omegaRadS() { return state.omegaRadS(); }
    public double torqueNm() { return state.torqueNm(); }
    public NaturalPrimeMoverModel.WaterwheelMode mode() { return evaluation.mode(); }

    public KineticStatus status() {
        if (evaluation.status() != KineticStatus.RUNNING && evaluation.status() != KineticStatus.IDLE) {
            return evaluation.status();
        }
        return state.status();
    }

    /** 未スケジュール時のみ評価tickを予約し、チャンク再読込や向き回転による多重チェーン増殖を防ぐ。 */
    public void scheduleIfAbsent(ServerLevel level, int delayTicks) {
        Block block = getBlockState().getBlock();
        if (!level.getBlockTicks().hasScheduledTick(worldPosition, block)) {
            level.scheduleTick(worldPosition, block, Math.max(1, delayTicks));
        }
    }

    public void onScheduledTick(ServerLevel level) {
        long now = level.getGameTime();
        if (lastScheduledEvalTick != Long.MIN_VALUE && now - lastScheduledEvalTick < EVAL_INTERVAL_TICKS - 1) {
            return;
        }
        lastScheduledEvalTick = now;
        evaluateNow(level);
        scheduleIfAbsent(level, EVAL_INTERVAL_TICKS);
    }

    /** 環境・表流水・同軸干渉を即時評価する（100 tick周期およびGameTest・操作直後）。 */
    public void evaluateNow(ServerLevel level) {
        Direction.Axis myAxis = axis();
        int perpX = myAxis == Direction.Axis.X ? 0 : 1;
        int perpZ = myAxis == Direction.Axis.X ? 1 : 0;

        boolean lowerFlowing = false;
        boolean lowerStill = false;
        boolean lowerDepleted = false;
        for (int du = -1; du <= 1; du++) {
            BlockPos p = worldPosition.offset(du * perpX, -1, du * perpZ);
            var snap = WaterTransfers.inspect(level, p, WaterSourceKey.Kind.SURFACE);
            if (snap.status() == WaterTransfers.Status.SUCCESS) {
                if (snap.flowing()) {
                    lowerFlowing = true;
                } else {
                    lowerStill = true;
                }
            } else if (snap.status() == WaterTransfers.Status.DEPLETED) {
                if (snap.flowing()) {
                    lowerDepleted = true;
                } else {
                    lowerStill = true;
                }
            }
        }

        // 上半分水没判定：上中央が流体、または上段両側が共に流体
        boolean upperCenterFluid = hasFluid(level, worldPosition.above());
        boolean upperNegFluid = hasFluid(level, worldPosition.offset(-perpX, 1, -perpZ));
        boolean upperPosFluid = hasFluid(level, worldPosition.offset(perpX, 1, perpZ));
        boolean upperSubmerged = upperCenterFluid || (upperNegFluid && upperPosFluid);

        // 非対称落差（ΔH >= 1 m）判定：片側の横(dy=0)または斜め上(dy=1)に高水位の河川流水
        // （非枯渇の流水源、または直下が同流体系統の非枯渇流水源である生成落水）があり、
        // 反対側の同高度(dy=0, dy=1)が非水没（空気側へ抜ける落差がある）場合のみ段差モード
        boolean hasHeadDrop = false;
        if (lowerFlowing && !upperSubmerged) {
            boolean negMidFluid = hasFluid(level, worldPosition.offset(-perpX, 0, -perpZ));
            boolean posMidFluid = hasFluid(level, worldPosition.offset(perpX, 0, perpZ));
            boolean negHighWater = isFlowingHighWater(level, worldPosition.offset(-perpX, 0, -perpZ))
                    || isFlowingHighWater(level, worldPosition.offset(-perpX, 1, -perpZ));
            boolean posHighWater = isFlowingHighWater(level, worldPosition.offset(perpX, 0, perpZ))
                    || isFlowingHighWater(level, worldPosition.offset(perpX, 1, perpZ));
            boolean negSideClear = !negMidFluid && !upperNegFluid;
            boolean posSideClear = !posMidFluid && !upperPosFluid;
            hasHeadDrop = (negHighWater && posSideClear) || (posHighWater && negSideClear);
        }

        // 同軸3B以内および同一平面3x3重複の干渉（座標が小さい側を1台目とし、2台目以降を停止）
        boolean interfered = hasCoaxialInterference(level, myAxis);

        // 物理的障害（完全水没・重複干渉）および流水不在（枯渇・静水・陸上）は気候照会(BLOCKED/再生待ち)より先に確定する
        NaturalPrimeMoverModel.WaterwheelEvaluation next;
        if (interfered || upperSubmerged) {
            next = new NaturalPrimeMoverModel.WaterwheelEvaluation(
                    KineticStatus.OBSTRUCTED, KineticSolver.SourceSpec.NONE, NaturalPrimeMoverModel.WaterwheelMode.NONE);
        } else if (!lowerFlowing) {
            next = NaturalPrimeMoverModel.evaluateWaterwheel(
                    false, lowerStill, lowerDepleted, false, false, DEFAULT_UNCONNECTED_TEMP_K, false);
        } else {
            long now = level.getGameTime();
            var query = EnvironmentQuery.queryFirst(level, worldPosition, now, now);
            if (query.values().isPresent() && !query.values().get().isEmpty()) {
                double tempK = query.values().get().getFirst().temperatureK();
                next = NaturalPrimeMoverModel.evaluateWaterwheel(
                        true, lowerStill, lowerDepleted, hasHeadDrop, false, tempK, false);
            } else if (query.reason().isPresent()) {
                next = NaturalPrimeMoverModel.WaterwheelEvaluation.IDLE;
            } else {
                next = NaturalPrimeMoverModel.evaluateWaterwheel(
                        true, lowerStill, lowerDepleted, hasHeadDrop, false, DEFAULT_UNCONNECTED_TEMP_K, false);
            }
        }

        if (!next.equals(this.evaluation)) {
            this.evaluation = next;
            setChanged();
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
            syncIfChanged(level);
        }
    }

    private static boolean hasFluid(ServerLevel level, BlockPos pos) {
        return level.hasChunkAt(pos) && !level.getFluidState(pos).isEmpty();
    }

    private static boolean isFlowingHighWater(ServerLevel level, BlockPos pos) {
        var snap = WaterTransfers.inspect(level, pos, WaterSourceKey.Kind.SURFACE);
        if (snap.status() == WaterTransfers.Status.SUCCESS && snap.flowing()) {
            return true;
        }
        if (!level.hasChunkAt(pos)) return false;
        FluidState fluid = level.getFluidState(pos);
        if (fluid.isEmpty() || fluid.isSource()
                || !fluid.hasProperty(FlowingFluid.FALLING)
                || !fluid.getValue(FlowingFluid.FALLING)) {
            return false;
        }
        BlockPos below = pos.below();
        var belowSnap = WaterTransfers.inspect(level, below, WaterSourceKey.Kind.SURFACE);
        if (belowSnap.status() != WaterTransfers.Status.SUCCESS || !belowSnap.flowing()) {
            return false;
        }
        return level.getFluidState(below).getType().isSame(fluid.getType());
    }

    /** チャンクのBlockEntity一覧を直接走査し、同軸3B以内または同一平面3x3重複の水車干渉を低コストで検出する。 */
    private boolean hasCoaxialInterference(ServerLevel level, Direction.Axis myAxis) {
        int range = NaturalPrimeMoverModel.WATERWHEEL_COAXIAL_INTERFERENCE_RANGE;
        int minChunkX = (worldPosition.getX() - range) >> 4;
        int maxChunkX = (worldPosition.getX() + range) >> 4;
        int minChunkZ = (worldPosition.getZ() - range) >> 4;
        int maxChunkZ = (worldPosition.getZ() + range) >> 4;

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                for (BlockEntity be : level.getChunk(cx, cz).getBlockEntities().values()) {
                    if (!(be instanceof WaterwheelBlockEntity other)) continue;
                    BlockPos otherPos = other.getBlockPos();
                    if (otherPos.equals(worldPosition) || other.axis() != myAxis) continue;
                    int dx = Math.abs(otherPos.getX() - worldPosition.getX());
                    int dy = Math.abs(otherPos.getY() - worldPosition.getY());
                    int dz = Math.abs(otherPos.getZ() - worldPosition.getZ());
                    int axisDist = myAxis == Direction.Axis.X ? dx : dz;
                    int perpDist = myAxis == Direction.Axis.X ? dz : dx;
                    if (axisDist <= range && perpDist <= 2 && dy <= 2 && otherPos.compareTo(worldPosition) < 0) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public void describe(ServerPlayer player) {
        String modeKey = switch (evaluation.mode()) {
            case UNDERSHOT -> "kinetics.ashen_frontier.waterwheel.mode.undershot";
            case BREASTSHOT -> "kinetics.ashen_frontier.waterwheel.mode.breastshot";
            case NONE -> "kinetics.ashen_frontier.waterwheel.mode.none";
        };
        player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.waterwheel.inspect",
                Component.translatable(status().translationKey()),
                Component.translatable(modeKey),
                String.format(Locale.ROOT, "%.2f", Math.abs(state.omegaRadS())),
                String.format(Locale.ROOT, "%.1f", state.torqueNm()),
                String.format(Locale.ROOT, "%.1f", state.sourcePowerW())), true);
    }

    @Override
    public int coaxialPortSign(ServerLevel level, Direction face) {
        return face.getAxis() == axis() ? 1 : 0;
    }

    @Override
    public List<Edge> kineticEdges(ServerLevel level) {
        return coaxialNeighborEdges(level, worldPosition);
    }

    @Override
    public KineticSolver.NodeSpec kineticSpec(ServerLevel level) {
        return new KineticSolver.NodeSpec(
                NaturalPrimeMoverModel.WATERWHEEL_FRICTION_NM,
                0.0,
                NaturalPrimeMoverModel.WATERWHEEL_RATED_TORQUE_NM,
                NaturalPrimeMoverModel.WATERWHEEL_RATED_OMEGA,
                evaluation.source(),
                KineticSolver.LoadSpec.NONE
        );
    }

    @Override
    public void onKineticState(ServerLevel level, NodeState newState) {
        this.state = newState;
        syncIfChanged(level);
    }

    private void syncIfChanged(ServerLevel level) {
        KineticStatus effective = status();
        boolean omegaChanged = Double.isNaN(syncedOmega) || Math.abs(state.omegaRadS() - syncedOmega) > 1e-3;
        boolean statusChanged = syncedStatus != effective;
        if (omegaChanged || statusChanged) {
            syncedOmega = state.omegaRadS();
            syncedStatus = effective;
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel serverLevel) {
            int phaseDelay = 1 + Math.floorMod(worldPosition.hashCode(), EVAL_INTERVAL_TICKS);
            scheduleIfAbsent(serverLevel, phaseDelay);
            KineticNetworkManager.get(serverLevel).markTopologyDirty(worldPosition);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("eval_status", evaluation.status().name());
        tag.putString("mode", evaluation.mode().name());
        if (lastScheduledEvalTick != Long.MIN_VALUE) {
            tag.putLong("last_eval_tick", lastScheduledEvalTick);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        lastScheduledEvalTick = tag.contains("last_eval_tick") ? tag.getLong("last_eval_tick") : Long.MIN_VALUE;
        if (tag.contains("mode")) {
            NaturalPrimeMoverModel.WaterwheelMode savedMode = NaturalPrimeMoverModel.WaterwheelMode.NONE;
            try { savedMode = NaturalPrimeMoverModel.WaterwheelMode.valueOf(tag.getString("mode")); }
            catch (IllegalArgumentException ignored) {}
            KineticStatus savedStatus = KineticStatus.IDLE;
            try { savedStatus = KineticStatus.valueOf(tag.getString("eval_status")); }
            catch (IllegalArgumentException ignored) {}
            KineticSolver.SourceSpec src = switch (savedMode) {
                case UNDERSHOT -> new KineticSolver.SourceSpec(
                        NaturalPrimeMoverModel.WATERWHEEL_UNDERSHOT_STALL_NM,
                        NaturalPrimeMoverModel.WATERWHEEL_UNDERSHOT_MAX_OMEGA, 1);
                case BREASTSHOT -> new KineticSolver.SourceSpec(
                        NaturalPrimeMoverModel.WATERWHEEL_BREASTSHOT_STALL_NM,
                        NaturalPrimeMoverModel.WATERWHEEL_BREASTSHOT_MAX_OMEGA, 1);
                case NONE -> KineticSolver.SourceSpec.NONE;
            };
            evaluation = new NaturalPrimeMoverModel.WaterwheelEvaluation(savedStatus, src, savedMode);
        }
        if (tag.contains("sync_omega")) {
            double omega = tag.getDouble("sync_omega");
            KineticStatus parsed = KineticStatus.IDLE;
            try { parsed = KineticStatus.valueOf(tag.getString("sync_status")); }
            catch (IllegalArgumentException ignored) {}
            state = new NodeState(0, parsed, omega, 0, 0, 0, 0, false, null);
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putDouble("sync_omega", state.omegaRadS());
        tag.putString("sync_status", status().name());
        tag.putString("mode", evaluation.mode().name());
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
