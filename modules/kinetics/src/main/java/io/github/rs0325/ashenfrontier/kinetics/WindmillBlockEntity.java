package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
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
 * 帆布風車のBlockEntity。
 * 100 tick（5 REAL秒）周期で屋外風ベクトル・空気密度・露天・5×5＋前方4B障害物・前後6B離隔・暴風保護を評価する。
 */
public final class WindmillBlockEntity extends BlockEntity implements KineticNode {
    public static final int EVAL_INTERVAL_TICKS = 100;

    private NodeState state = NodeState.IDLE;
    private NaturalPrimeMoverModel.WindmillEvaluation evaluation = NaturalPrimeMoverModel.WindmillEvaluation.IDLE;
    private double syncedOmega = Double.NaN;
    private KineticStatus syncedStatus = null;

    private boolean braked;
    private boolean hasSpringGovernor;
    private double sailWear;
    private double stormExposureSeconds;
    private boolean sailDamaged;

    public WindmillBlockEntity(BlockPos pos, BlockState blockState) {
        super(KineticsContent.WINDMILL_ENTITY.get(), pos, blockState);
    }

    public Direction facing() {
        return getBlockState().hasProperty(WindmillBlock.FACING)
                ? getBlockState().getValue(WindmillBlock.FACING)
                : Direction.NORTH;
    }

    public Direction.Axis axis() {
        return facing().getAxis();
    }

    public NodeState kineticState() { return state; }
    public double omegaRadS() { return state.omegaRadS(); }
    public double torqueNm() { return state.torqueNm(); }
    public boolean isBraked() { return braked; }
    public boolean hasSpringGovernor() { return hasSpringGovernor; }
    public double sailWear() { return sailWear; }
    public boolean isSailDamaged() { return sailDamaged; }
    public NaturalPrimeMoverModel.WindmillEvaluation evaluation() { return evaluation; }

    public KineticStatus status() {
        if (sailDamaged) return KineticStatus.WORN_OUT;
        if (evaluation.status() != KineticStatus.RUNNING && evaluation.status() != KineticStatus.IDLE) {
            return evaluation.status();
        }
        return state.status();
    }

    public void toggleBrake(ServerLevel level) {
        this.braked = !this.braked;
        setChanged();
        evaluateNow(level);
    }

    public void installSpringGovernor(ServerLevel level) {
        this.hasSpringGovernor = true;
        setChanged();
        evaluateNow(level);
    }

    public void repairSail(ServerLevel level) {
        this.sailWear = 0.0;
        this.stormExposureSeconds = 0.0;
        this.sailDamaged = false;
        setChanged();
        evaluateNow(level);
    }

    public void onScheduledTick(ServerLevel level) {
        evaluateAndAdvance(level, EVAL_INTERVAL_TICKS / 20.0);
        level.scheduleTick(worldPosition, getBlockState().getBlock(), EVAL_INTERVAL_TICKS);
    }

    /** 時間経過なしで環境・障害物・出力を即時評価する。 */
    public void evaluateNow(ServerLevel level) {
        evaluateAndAdvance(level, 0.0);
    }

    /** 環境・障害物・暴風摩耗（dtSeconds）を評価して動力網へ反映する。 */
    public void evaluateAndAdvance(ServerLevel level, double dtSeconds) {
        Direction face = facing();
        boolean obstructed = hasClearanceObstruction(level, face);
        boolean rotorInterfered = hasRotorInterference(level, face);

        long now = level.getGameTime();
        var query = EnvironmentQuery.queryFirst(level, worldPosition, now, now);
        NaturalPrimeMoverModel.WindmillEvaluation next;
        if (query.values().isEmpty() || query.values().get().isEmpty()) {
            next = sailDamaged
                    ? new NaturalPrimeMoverModel.WindmillEvaluation(KineticStatus.WORN_OUT, KineticSolver.SourceSpec.NONE, 0, 0, false, false, braked)
                    : (obstructed || rotorInterfered)
                    ? new NaturalPrimeMoverModel.WindmillEvaluation(KineticStatus.OBSTRUCTED, KineticSolver.SourceSpec.NONE, 0, 0, false, false, braked)
                    : new NaturalPrimeMoverModel.WindmillEvaluation(KineticStatus.IDLE, KineticSolver.SourceSpec.NONE, 0, 0, false, false, braked);
        } else {
            EnvironmentSample sample = query.values().get().getFirst();
            next = NaturalPrimeMoverModel.evaluateWindmill(
                    sample.covered(),
                    obstructed,
                    rotorInterfered,
                    braked,
                    hasSpringGovernor,
                    sailDamaged,
                    sample.windXMps(),
                    sample.windZMps(),
                    face.getStepX(),
                    face.getStepZ(),
                    sample.pressurePa(),
                    sample.temperatureK()
            );

            boolean unprotectedStorm = next.stormActive()
                    && !braked
                    && !hasSpringGovernor
                    && !sailDamaged
                    && !sample.covered()
                    && !obstructed
                    && !rotorInterfered;
            if (dtSeconds > 0.0 && unprotectedStorm) {
                var wearRes = NaturalPrimeMoverModel.advanceStormWear(sailWear, stormExposureSeconds, dtSeconds, true);
                if (wearRes.sailWear() != sailWear || wearRes.stormSeconds() != stormExposureSeconds || wearRes.sailDamaged() != sailDamaged) {
                    sailWear = wearRes.sailWear();
                    stormExposureSeconds = wearRes.stormSeconds();
                    sailDamaged = wearRes.sailDamaged();
                    setChanged();
                    if (sailDamaged) {
                        next = NaturalPrimeMoverModel.evaluateWindmill(
                                sample.covered(), obstructed, rotorInterfered, braked, hasSpringGovernor, true,
                                sample.windXMps(), sample.windZMps(), face.getStepX(), face.getStepZ(),
                                sample.pressurePa(), sample.temperatureK());
                    }
                }
            }
        }

        if (!next.equals(this.evaluation)) {
            this.evaluation = next;
            setChanged();
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
            syncIfChanged(level);
        }
    }

    /** 5×5回転面（ハブ除く）および前方4ブロックに固体障害物があるか検査する。 */
    private boolean hasClearanceObstruction(ServerLevel level, Direction face) {
        int fx = face.getStepX();
        int fz = face.getStepZ();
        Direction side = face.getClockWise();
        int sx = side.getStepX();
        int sz = side.getStepZ();

        for (int df = 0; df <= NaturalPrimeMoverModel.WINDMILL_FORWARD_CLEARANCE; df++) {
            for (int ds = -2; ds <= 2; ds++) {
                for (int dy = -2; dy <= 2; dy++) {
                    if (df == 0 && ds == 0 && dy == 0) continue;
                    BlockPos p = worldPosition.offset(df * fx + ds * sx, dy, df * fz + ds * sz);
                    if (!level.hasChunkAt(p)) continue;
                    BlockState bs = level.getBlockState(p);
                    if (!bs.isAir() && !bs.getCollisionShape(level, p).isEmpty()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** 他風車ローターとの前後離隔が6ブロック未満（5ブロック以下）でないか検査する。 */
    private boolean hasRotorInterference(ServerLevel level, Direction face) {
        int fx = face.getStepX();
        int fz = face.getStepZ();
        Direction side = face.getClockWise();
        int sx = side.getStepX();
        int sz = side.getStepZ();
        int maxDist = NaturalPrimeMoverModel.WINDMILL_MIN_ROTOR_SEPARATION - 1; // 5B以下は離隔不足

        for (int df = -maxDist; df <= maxDist; df++) {
            for (int ds = -4; ds <= 4; ds++) {
                for (int dy = -4; dy <= 4; dy++) {
                    if (df == 0 && ds == 0 && dy == 0) continue;
                    BlockPos p = worldPosition.offset(df * fx + ds * sx, dy, df * fz + ds * sz);
                    if (!level.hasChunkAt(p)) continue;
                    if (level.getBlockEntity(p) instanceof WindmillBlockEntity) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public void describe(ServerPlayer player) {
        Component statusComp;
        if (braked) {
            statusComp = Component.translatable("kinetics.ashen_frontier.status.braked");
        } else if (evaluation.autoFeathered()) {
            statusComp = Component.translatable("kinetics.ashen_frontier.status.feathered");
        } else {
            statusComp = Component.translatable(status().translationKey());
        }
        player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.windmill.inspect",
                statusComp,
                String.format(Locale.ROOT, "%.1f", evaluation.effectiveWindMps()),
                String.format(Locale.ROOT, "%.2f", Math.abs(state.omegaRadS())),
                String.format(Locale.ROOT, "%.1f", state.torqueNm()),
                String.format(Locale.ROOT, "%.1f", state.sourcePowerW()),
                Math.round(sailWear * 100.0)), true);
    }

    @Override
    public int coaxialPortSign(ServerLevel level, Direction face) {
        return face == facing().getOpposite() ? 1 : 0;
    }

    @Override
    public List<Edge> kineticEdges(ServerLevel level) {
        return coaxialNeighborEdges(level, worldPosition);
    }

    @Override
    public KineticSolver.NodeSpec kineticSpec(ServerLevel level) {
        return new KineticSolver.NodeSpec(
                NaturalPrimeMoverModel.WINDMILL_FRICTION_NM,
                0.0,
                NaturalPrimeMoverModel.WINDMILL_RATED_TORQUE_NM,
                NaturalPrimeMoverModel.WINDMILL_RATED_OMEGA,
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
        if (braked) tag.putBoolean("braked", true);
        if (hasSpringGovernor) tag.putBoolean("spring_governor", true);
        if (sailWear > 0.0) tag.putDouble("sail_wear", sailWear);
        if (stormExposureSeconds > 0.0) tag.putDouble("storm_seconds", stormExposureSeconds);
        if (sailDamaged) tag.putBoolean("sail_damaged", true);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        braked = tag.getBoolean("braked");
        hasSpringGovernor = tag.getBoolean("spring_governor");
        sailWear = tag.getDouble("sail_wear");
        stormExposureSeconds = tag.getDouble("storm_seconds");
        sailDamaged = tag.getBoolean("sail_damaged");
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
        tag.putBoolean("braked", braked);
        tag.putBoolean("spring_governor", hasSpringGovernor);
        tag.putBoolean("sail_damaged", sailDamaged);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
