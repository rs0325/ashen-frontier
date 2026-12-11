package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.recipe.WaterMass;
import io.github.rs0325.ashenfrontier.core.recipe.WaterTank;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceAccessProvider;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceKey;
import io.github.rs0325.ashenfrontier.core.water.WaterSources;
import io.github.rs0325.ashenfrontier.core.water.WaterTankOwner;
import io.github.rs0325.ashenfrontier.core.water.WaterTransfers;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNode;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticSolver;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import io.github.rs0325.ashenfrontier.primitive.HandPumpPhysics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * 動力揚水ポンプ（mechanical_pump）のBlockEntity。
 * #110 hand_pump と同じ局所気圧吸上げ限界・凍結停止判定・Access.exactHeadY() を共有し、
 * WaterTransfers.sourceToMachineTank により有限水源から16 kg水槽へ無人・原子的に揚水する。
 */
public final class MechanicalPumpBlockEntity extends BlockEntity implements KineticNode, WaterTankOwner {
    private static final int MAX_WELL_SCAN_DEPTH = 16;
    private static final int OVERLOAD_RECHECK_TICKS = 100;
    private static final double OVERLOAD_GRACE_SECONDS = 60.0;

    private record Intake(BlockPos pos, WaterSourceKey.Kind kind, double headY, WaterTransfers.Snapshot snapshot) {}

    private WaterTank waterTank = new WaterTank(RotaryMachinePhysics.PUMP_TANK_CAPACITY_KG);
    private NodeState kineticState = NodeState.IDLE;
    private KineticStatus localStatus = KineticStatus.IDLE;
    private boolean pumpable;
    private boolean liftTooHigh;
    private double liftHeadM;
    private double overloadSeconds;
    private double wearRatio;
    private boolean wornOut;

    public MechanicalPumpBlockEntity(BlockPos pos, BlockState state) {
        super(KineticsContent.MECHANICAL_PUMP_ENTITY.get(), pos, state);
    }

    @Override
    public WaterTank waterTank() { return waterTank; }

    public NodeState kineticState() { return kineticState; }
    public boolean isWornOut() { return wornOut; }
    public boolean isLiftTooHigh() { return liftTooHigh; }
    public double liftHeadM() { return liftHeadM; }

    public KineticStatus effectiveStatus() {
        if (wornOut) return KineticStatus.WORN_OUT;
        if (localStatus == KineticStatus.FROZEN || localStatus == KineticStatus.DEPLETED
                || localStatus == KineticStatus.OBSTRUCTED) {
            return localStatus;
        }
        if (kineticState.status() != KineticStatus.RUNNING) return kineticState.status();
        return localStatus;
    }

    public void repair() {
        wearRatio = 0.0;
        overloadSeconds = 0.0;
        wornOut = false;
        setChanged();
    }

    public void interactContainer(ServerLevel level, ServerPlayer player, InteractionHand hand) {
        var held = player.getItemInHand(hand);
        var storedKg = held.get(RelicProperties.CONTENT_MASS.get());
        if (storedKg != null && storedKg >= 0 && storedKg <= WaterMass.MAX_KG) {
            held.set(RelicProperties.CONTENT_MASS, WaterMass.toKg(WaterMass.fromKg(storedKg)));
        }
        double req = player.isShiftKeyDown() ? RotaryMachinePhysics.PUMP_TANK_CAPACITY_KG : 1.0;
        var result = WaterTransfers.tankToContainer(player, hand, this, req);
        player.displayClientMessage(result.message(), true);
        if (result.movedMg() > 0) {
            refreshIntake(level);
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
            KineticNetworkManager.get(level).flushNow();
        }
    }

    public void describe(ServerPlayer player) {
        KineticStatus st = effectiveStatus();
        String statusKey = liftTooHigh ? "kinetics.ashen_frontier.status.lift_too_high" : st.translationKey();
        var contents = waterTank.contents();
        player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.inspect_pump",
                Component.translatable(statusKey),
                String.format(Locale.ROOT, "%.2f", contents.massKg()),
                String.format(Locale.ROOT, "%.1f", contents.capacityKg()),
                String.format(Locale.ROOT, "%.1f", liftHeadM),
                String.format(Locale.ROOT, "%.2f", Math.abs(kineticState.omegaRadS()))), true);
    }

    /** 過負荷停止中に水位回復等で揚程が下がった場合、100 tick 間隔で再評価して自動復帰する。 */
    public void onScheduledRecheck(ServerLevel level) {
        if (wornOut || kineticState.status() != KineticStatus.OVERLOADED) return;
        boolean wasPumpable = pumpable;
        double oldHead = liftHeadM;
        refreshIntake(level);
        if (wasPumpable != pumpable || Math.abs(oldHead - liftHeadM) > 1e-3) {
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
        } else {
            level.scheduleTick(worldPosition, getBlockState().getBlock(), OVERLOAD_RECHECK_TICKS);
        }
    }

    /** 直下水源と局所環境（気温・気圧）を再評価し、揚程と稼働可否を更新する。 */
    public Optional<Intake> refreshIntake(ServerLevel level) {
        liftTooHigh = false;
        if (wornOut) {
            pumpable = false;
            localStatus = KineticStatus.WORN_OUT;
            return Optional.empty();
        }
        long now = level.getGameTime();
        var envOpt = EnvironmentQuery.sample(level, worldPosition, now, now);
        if (envOpt.isEmpty()) {
            pumpable = false;
            localStatus = KineticStatus.IDLE;
            return Optional.empty();
        }
        var sample = envOpt.get();
        if (HandPumpPhysics.isFrozen(sample.temperatureK())) {
            pumpable = false;
            localStatus = KineticStatus.FROZEN;
            return Optional.empty();
        }
        var intakeOpt = resolveIntake(level, worldPosition);
        if (intakeOpt.isEmpty()) {
            pumpable = false;
            liftHeadM = 0.0;
            localStatus = KineticStatus.IDLE;
            return Optional.empty();
        }
        Intake intake = intakeOpt.get();
        liftHeadM = HandPumpPhysics.suctionLiftM(worldPosition.getY(), intake.headY());
        if (intake.snapshot().status() == WaterTransfers.Status.DEPLETED) {
            pumpable = false;
            localStatus = KineticStatus.DEPLETED;
            return Optional.empty();
        }
        if (!HandPumpPhysics.canLift(worldPosition.getY(), intake.headY(), sample.pressurePa())) {
            pumpable = false;
            liftTooHigh = true;
            localStatus = KineticStatus.OBSTRUCTED;
            return Optional.empty();
        }
        var contents = waterTank.contents();
        if (WaterMass.fromKg(contents.massKg()) >= WaterMass.fromKg(contents.capacityKg())) {
            pumpable = false;
            localStatus = KineticStatus.IDLE;
            return Optional.empty();
        }
        var sourceQuality = intake.snapshot().definition().orElseThrow().quality();
        if (contents.massKg() > 0 && !contents.quality().orElseThrow().equals(sourceQuality)) {
            pumpable = false;
            localStatus = KineticStatus.IDLE;
            return Optional.empty();
        }
        pumpable = true;
        localStatus = KineticStatus.RUNNING;
        return Optional.of(intake);
    }

    private static Optional<Intake> resolveIntake(ServerLevel level, BlockPos pumpPos) {
        var provider = WaterSources.accessProvider(level);
        if (provider.isEmpty()) return Optional.empty();
        for (int depth = 1; depth <= MAX_WELL_SCAN_DEPTH; depth++) {
            BlockPos probe = pumpPos.below(depth);
            if (probe.getY() < level.getMinBuildHeight() || !level.hasChunkAt(probe)) break;
            var surface = WaterTransfers.inspect(level, probe, WaterSourceKey.Kind.SURFACE);
            if (surface.definition().isPresent()) {
                return Optional.of(new Intake(probe, WaterSourceKey.Kind.SURFACE, probe.getY(), surface));
            }
            var aquifer = checkAquifer(level, probe, provider.get());
            if (aquifer.isPresent()) return aquifer;
            if (level.getBlockState(probe).isAir()) {
                for (Direction dir : Direction.Plane.HORIZONTAL) {
                    var side = checkAquifer(level, probe.relative(dir), provider.get());
                    if (side.isPresent()) return side;
                }
            } else if (level.getFluidState(probe).isEmpty()) {
                break;
            }
        }
        return Optional.empty();
    }

    private static Optional<Intake> checkAquifer(ServerLevel level, BlockPos pos, WaterSourceAccessProvider provider) {
        var snap = WaterTransfers.inspect(level, pos, WaterSourceKey.Kind.AQUIFER);
        if (snap.definition().isEmpty()) return Optional.empty();
        var access = provider.resolve(level, pos, WaterSourceKey.Kind.AQUIFER);
        if (access.isEmpty()) return Optional.empty();
        double headY = access.get().headY() == Integer.MAX_VALUE ? pos.getY() : access.get().exactHeadY();
        return Optional.of(new Intake(pos, WaterSourceKey.Kind.AQUIFER, headY, snap));
    }

    @Override
    public int coaxialPortSign(ServerLevel level, Direction face) {
        if (wornOut) return 0;
        Direction back = getBlockState().getValue(MechanicalPumpBlock.FACING).getOpposite();
        return (face == back || face == Direction.UP) ? 1 : 0;
    }

    @Override
    public List<Edge> kineticEdges(ServerLevel level) {
        if (wornOut) return List.of();
        return coaxialNeighborEdges(level, worldPosition);
    }

    @Override
    public KineticSolver.NodeSpec kineticSpec(ServerLevel level) {
        refreshIntake(level);
        KineticSolver.LoadSpec load = pumpable
                ? new KineticSolver.LoadSpec(
                        true,
                        RotaryMachinePhysics.pumpRequiredTorqueNm(liftHeadM),
                        RotaryMachinePhysics.PUMP_VISCOUS,
                        RotaryMachinePhysics.PUMP_MIN_OMEGA
                )
                : KineticSolver.LoadSpec.NONE;
        return new KineticSolver.NodeSpec(
                RotaryMachinePhysics.PUMP_IDLE_FRICTION_NM,
                0.0,
                RotaryMachinePhysics.PUMP_RATED_TORQUE_NM,
                RotaryMachinePhysics.PUMP_RATED_OMEGA,
                KineticSolver.SourceSpec.NONE,
                load
        );
    }

    @Override
    public void onKineticState(ServerLevel level, NodeState state) {
        this.kineticState = state;
        if (state.status() == KineticStatus.OVERLOADED && !wornOut) {
            level.scheduleTick(worldPosition, getBlockState().getBlock(), OVERLOAD_RECHECK_TICKS);
        }
        if (state.status() == KineticStatus.RUNNING && pumpable
                && Math.abs(state.omegaRadS()) < RotaryMachinePhysics.PUMP_MIN_OMEGA - 1e-9) {
            this.localStatus = KineticStatus.UNDERSPEED;
        }
    }

    @Override
    public void onKineticWearTick(ServerLevel level, NodeState current, double dtSeconds) {
        if (wornOut || current.status() != KineticStatus.RUNNING) return;
        boolean exceeded = Math.abs(current.torqueNm()) > RotaryMachinePhysics.PUMP_RATED_TORQUE_NM + 1e-6
                || Math.abs(current.omegaRadS()) > RotaryMachinePhysics.PUMP_RATED_OMEGA + 1e-6;
        if (exceeded) {
            overloadSeconds += dtSeconds;
            if (overloadSeconds >= OVERLOAD_GRACE_SECONDS) {
                wearRatio = Math.min(1.0, wearRatio + dtSeconds * 0.05);
                if (wearRatio >= 1.0) {
                    wornOut = true;
                    KineticNetworkManager.get(level).markTopologyDirty(worldPosition);
                }
            }
            setChanged();
        } else if (overloadSeconds > 0.0) {
            overloadSeconds = 0.0;
            setChanged();
        }

        boolean wasPumpable = pumpable;
        double oldHead = liftHeadM;
        var intakeOpt = refreshIntake(level);
        if (wasPumpable != pumpable || Math.abs(oldHead - liftHeadM) > 1e-3) {
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
        }
        if (intakeOpt.isEmpty()) return;

        double absOmega = Math.abs(current.omegaRadS());
        if (absOmega < RotaryMachinePhysics.PUMP_MIN_OMEGA - 1e-9) {
            localStatus = KineticStatus.UNDERSPEED;
            return;
        }
        double volumeKg = RotaryMachinePhysics.pumpVolumeKg(absOmega, dtSeconds);
        if (volumeKg < 0.001) return;

        Intake intake = intakeOpt.get();
        var result = WaterTransfers.sourceToMachineTank(level, intake.pos(), intake.kind(), this, volumeKg);
        if (result.status() == WaterTransfers.Status.DEPLETED) {
            pumpable = false;
            localStatus = KineticStatus.DEPLETED;
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
        } else if (result.status() == WaterTransfers.Status.FULL
                || result.status() == WaterTransfers.Status.QUALITY_MISMATCH
                || WaterMass.fromKg(waterTank.contents().massKg()) >= WaterMass.fromKg(waterTank.contents().capacityKg())) {
            pumpable = false;
            localStatus = KineticStatus.IDLE;
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
        }
        setChanged();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel serverLevel) {
            KineticNetworkManager.get(serverLevel).markTopologyDirty(worldPosition);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("water", WaterTank.Contents.CODEC.encodeStart(NbtOps.INSTANCE, waterTank.contents()).getOrThrow());
        tag.putDouble("overload_seconds", overloadSeconds);
        tag.putDouble("wear_ratio", wearRatio);
        tag.putBoolean("worn_out", wornOut);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("water")) {
            waterTank = new WaterTank(WaterTank.Contents.CODEC.parse(NbtOps.INSTANCE, tag.get("water")).getOrThrow());
        }
        overloadSeconds = tag.getDouble("overload_seconds");
        wearRatio = tag.getDouble("wear_ratio");
        wornOut = tag.getBoolean("worn_out");
    }
}
