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

import java.util.List;
import java.util.Locale;

/**
 * 木製水車のBlockEntity。
 * 100 tick（5 REAL秒）周期で有限表流水・段差・完全水没・凍結・同軸3B以内干渉を評価し、
 * 水源台帳の残量を一切消費せずに動力網へ出力を供給する。
 */
public final class WaterwheelBlockEntity extends BlockEntity implements KineticNode {
    public static final int EVAL_INTERVAL_TICKS = 100;
    private static final double DEFAULT_UNCONNECTED_TEMP_K = 293.15;

    private NodeState state = NodeState.IDLE;
    private NaturalPrimeMoverModel.WaterwheelEvaluation evaluation = NaturalPrimeMoverModel.WaterwheelEvaluation.IDLE;
    private double syncedOmega = Double.NaN;
    private KineticStatus syncedStatus = null;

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

    public void onScheduledTick(ServerLevel level) {
        evaluateNow(level);
        level.scheduleTick(worldPosition, getBlockState().getBlock(), EVAL_INTERVAL_TICKS);
    }

    /** 環境・表流水・同軸干渉を即時評価する（100 tick周期およびGameTest・操作直後）。 */
    public void evaluateNow(ServerLevel level) {
        Direction.Axis myAxis = axis();
        int perpX = myAxis == Direction.Axis.X ? 0 : 1;
        int perpZ = myAxis == Direction.Axis.X ? 1 : 0;

        boolean lowerActive = false;
        boolean lowerDepleted = false;
        for (int du = -1; du <= 1; du++) {
            BlockPos p = worldPosition.offset(du * perpX, -1, du * perpZ);
            var snap = WaterTransfers.inspect(level, p, WaterSourceKey.Kind.SURFACE);
            if (snap.status() == WaterTransfers.Status.SUCCESS) {
                lowerActive = true;
            } else if (snap.status() == WaterTransfers.Status.DEPLETED) {
                lowerDepleted = true;
            }
        }

        // 上半分水没判定：上中央が流体、または上段3ブロックすべてが流体
        int upperFluidCount = 0;
        boolean upperCenterFluid = false;
        for (int du = -1; du <= 1; du++) {
            BlockPos p = worldPosition.offset(du * perpX, 1, du * perpZ);
            if (level.hasChunkAt(p) && !level.getFluidState(p).isEmpty()) {
                upperFluidCount++;
                if (du == 0) upperCenterFluid = true;
            }
        }
        boolean upperSubmerged = upperCenterFluid || upperFluidCount >= 3;

        // 横（dy=0, du=±1）または斜め上（dy=1, du=±1）に非枯渇表流水があれば落差ΔH >= 1mの段差モード
        boolean hasHeadDrop = false;
        if (lowerActive && !upperSubmerged) {
            for (int du : new int[]{-1, 1}) {
                for (int dy : new int[]{0, 1}) {
                    BlockPos p = worldPosition.offset(du * perpX, dy, du * perpZ);
                    if (WaterTransfers.inspect(level, p, WaterSourceKey.Kind.SURFACE).status() == WaterTransfers.Status.SUCCESS) {
                        hasHeadDrop = true;
                        break;
                    }
                }
                if (hasHeadDrop) break;
            }
        }

        // 同軸3ブロック以内の重複水車（座標が小さい側を1台目とし、2台目以降を乱流干渉停止）
        boolean interfered = hasCoaxialInterference(level, myAxis);

        // 局所気温（climate接続時は実サンプル、再生待ちは待機、未接続は常温）
        long now = level.getGameTime();
        var query = EnvironmentQuery.queryFirst(level, worldPosition, now, now);
        NaturalPrimeMoverModel.WaterwheelEvaluation next;
        if (query.values().isPresent() && !query.values().get().isEmpty()) {
            double tempK = query.values().get().getFirst().temperatureK();
            next = NaturalPrimeMoverModel.evaluateWaterwheel(
                    lowerActive, lowerDepleted, hasHeadDrop, upperSubmerged, tempK, interfered);
        } else if (query.reason().isPresent()) {
            // 環境履歴再生待ちの間は安全側で待機
            next = NaturalPrimeMoverModel.WaterwheelEvaluation.IDLE;
        } else {
            next = NaturalPrimeMoverModel.evaluateWaterwheel(
                    lowerActive, lowerDepleted, hasHeadDrop, upperSubmerged, DEFAULT_UNCONNECTED_TEMP_K, interfered);
        }

        if (!next.equals(this.evaluation)) {
            this.evaluation = next;
            setChanged();
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
            syncIfChanged(level);
        }
    }

    private boolean hasCoaxialInterference(ServerLevel level, Direction.Axis myAxis) {
        int range = NaturalPrimeMoverModel.WATERWHEEL_COAXIAL_INTERFERENCE_RANGE;
        int axX = myAxis == Direction.Axis.X ? 1 : 0;
        int axZ = myAxis == Direction.Axis.Z ? 1 : 0;
        int perpX = 1 - axX;
        int perpZ = 1 - axZ;

        for (int da = -range; da <= range; da++) {
            if (da == 0) continue;
            for (int du = -2; du <= 2; du++) {
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos otherPos = worldPosition.offset(da * axX + du * perpX, dy, da * axZ + du * perpZ);
                    if (!level.hasChunkAt(otherPos)) continue;
                    if (level.getBlockEntity(otherPos) instanceof WaterwheelBlockEntity other
                            && other.axis() == myAxis
                            && otherPos.compareTo(worldPosition) < 0) {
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
            serverLevel.scheduleTick(worldPosition, getBlockState().getBlock(), 1);
            KineticNetworkManager.get(serverLevel).markTopologyDirty(worldPosition);
        }
    }

    @Override
    public void onChunkUnloaded() {
        super.onChunkUnloaded();
        if (level instanceof ServerLevel serverLevel) {
            KineticNetworkManager.get(serverLevel).markTopologyDirty(worldPosition);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("eval_status", evaluation.status().name());
        tag.putString("mode", evaluation.mode().name());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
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
