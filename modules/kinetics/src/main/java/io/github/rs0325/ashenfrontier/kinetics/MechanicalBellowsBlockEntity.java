package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.environment.ForcedDraftQuery;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNode;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticSolver;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;

import java.util.List;
import java.util.Locale;

/**
 * 木製箱ふいご（mechanical_bellows）のBlockEntity。
 * 回転角速度に応じた強制送風量（最大 0.020 m³/s）を ForcedDraftQuery で隣接炉へ供給する。
 */
public final class MechanicalBellowsBlockEntity extends BlockEntity implements KineticNode {
    private static final double OVERLOAD_GRACE_SECONDS = 60.0;
    private static boolean listenerInstalled;

    private NodeState kineticState = NodeState.IDLE;
    private double overloadSeconds;
    private double wearRatio;
    private boolean wornOut;

    public MechanicalBellowsBlockEntity(BlockPos pos, BlockState state) {
        super(KineticsContent.MECHANICAL_BELLOWS_ENTITY.get(), pos, state);
    }

    public static void installForcedDraftListener() {
        if (listenerInstalled) return;
        listenerInstalled = true;
        NeoForge.EVENT_BUS.addListener((ForcedDraftQuery query) -> {
            ServerLevel level = query.level();
            BlockPos targetPos = query.position();
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                BlockPos neighborPos = targetPos.relative(dir);
                if (!level.hasChunkAt(neighborPos)) continue;
                if (level.getBlockEntity(neighborPos) instanceof MechanicalBellowsBlockEntity bellows) {
                    Direction nozzle = bellows.getBlockState().getValue(MechanicalBellowsBlock.FACING);
                    if (neighborPos.relative(nozzle).equals(targetPos)) {
                        double airflow = bellows.currentAirflowM3PerSec();
                        if (airflow > 0.0) {
                            query.addAirflow(airflow);
                        }
                    }
                }
            }
        });
    }

    public NodeState kineticState() { return kineticState; }
    public boolean isWornOut() { return wornOut; }

    public KineticStatus effectiveStatus() {
        if (wornOut) return KineticStatus.WORN_OUT;
        if (kineticState.status() != KineticStatus.RUNNING) return kineticState.status();
        return Math.abs(kineticState.omegaRadS()) < RotaryMachinePhysics.BELLOWS_MIN_OMEGA - 1e-9
                ? KineticStatus.UNDERSPEED
                : KineticStatus.RUNNING;
    }

    public double currentAirflowM3PerSec() {
        if (wornOut || kineticState.status() != KineticStatus.RUNNING) return 0.0;
        return RotaryMachinePhysics.bellowsAirflowM3PerSec(kineticState.omegaRadS());
    }

    public void repair() {
        wearRatio = 0.0;
        overloadSeconds = 0.0;
        wornOut = false;
        setChanged();
    }

    public void describe(ServerPlayer player) {
        KineticStatus st = effectiveStatus();
        player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.inspect_bellows",
                Component.translatable(st.translationKey()),
                String.format(Locale.ROOT, "%.2f", Math.abs(kineticState.omegaRadS())),
                String.format(Locale.ROOT, "%.4f", currentAirflowM3PerSec()),
                String.format(Locale.ROOT, "%.1f", kineticState.torqueNm())), true);
    }

    @Override
    public int coaxialPortSign(ServerLevel level, Direction face) {
        if (wornOut) return 0;
        return face == getBlockState().getValue(MechanicalBellowsBlock.FACING).getOpposite() ? 1 : 0;
    }

    @Override
    public List<Edge> kineticEdges(ServerLevel level) {
        if (wornOut) return List.of();
        return coaxialNeighborEdges(level, worldPosition);
    }

    @Override
    public KineticSolver.NodeSpec kineticSpec(ServerLevel level) {
        KineticSolver.LoadSpec load = wornOut
                ? KineticSolver.LoadSpec.NONE
                : new KineticSolver.LoadSpec(
                        true,
                        RotaryMachinePhysics.BELLOWS_REQ_TORQUE_NM,
                        RotaryMachinePhysics.BELLOWS_VISCOUS,
                        RotaryMachinePhysics.BELLOWS_MIN_OMEGA
                );
        return new KineticSolver.NodeSpec(
                RotaryMachinePhysics.BELLOWS_IDLE_FRICTION_NM,
                0.0,
                RotaryMachinePhysics.BELLOWS_RATED_TORQUE_NM,
                RotaryMachinePhysics.BELLOWS_RATED_OMEGA,
                KineticSolver.SourceSpec.NONE,
                load
        );
    }

    @Override
    public void onKineticState(ServerLevel level, NodeState state) {
        this.kineticState = state;
    }

    @Override
    public void onKineticWearTick(ServerLevel level, NodeState current, double dtSeconds) {
        if (wornOut || current.status() != KineticStatus.RUNNING) return;
        boolean exceeded = Math.abs(current.torqueNm()) > RotaryMachinePhysics.BELLOWS_RATED_TORQUE_NM + 1e-6
                || Math.abs(current.omegaRadS()) > RotaryMachinePhysics.BELLOWS_RATED_OMEGA + 1e-6;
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
        tag.putDouble("overload_seconds", overloadSeconds);
        tag.putDouble("wear_ratio", wearRatio);
        tag.putBoolean("worn_out", wornOut);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        overloadSeconds = tag.getDouble("overload_seconds");
        wearRatio = tag.getDouble("wear_ratio");
        wornOut = tag.getBoolean("worn_out");
    }
}
