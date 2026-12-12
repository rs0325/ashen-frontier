package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNode;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticSolver;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import io.github.rs0325.ashenfrontier.kinetics.network.Rational;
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
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 伝動機構および人力クランクのBlockEntity。
 * 汎用KineticNode同軸接続・歯車噛み合い・ベルト接続（複製防止）・クラッチ手動/RS分離・潤滑・摩耗/シャーピン保護・変化時同期を担う。
 */
public final class KineticBlockEntity extends BlockEntity implements KineticNode {
    private static final int CRANK_DURATION_TICKS = 30;
    private static final double CRANK_MAX_DIST_SQR = 16.0; // 4.0 m
    private static final double CLUTCH_SHEAR_SECONDS = 10.0;
    private static final double OVERLOAD_GRACE_SECONDS = 60.0;

    private NodeState state = NodeState.IDLE;
    private double syncedOmega = Double.NaN;
    private KineticStatus syncedStatus = null;

    // 人力クランク状態（操作中のみ稼働）
    private UUID crankerUuid;
    private WeakReference<ServerPlayer> crankerRef;
    private long crankUntilTick;

    // ベルト接続相手（プーリー用、dropOwnerで未ロード相方破壊時の複製を防止）
    private BlockPos beltPartner;
    private boolean beltDropOwner;

    // クラッチのレッドストーン立ち上がり・立ち下がり管理（手動切断を隣接更新で上書きしない）
    private boolean lastRedstonePowered;
    private boolean disengagedByRedstone;

    // 潤滑・摩耗・定格超過カウンタ
    private double oilSeconds;
    private double wearRatio;
    private double overloadSeconds;
    private boolean wornOut;

    public KineticBlockEntity(BlockPos pos, BlockState blockState) {
        super(KineticsContent.KINETIC_ENTITY.get(), pos, blockState);
    }

    public KineticPartType partType() {
        return getBlockState().getBlock() instanceof KineticBlock kb ? kb.partType() : KineticPartType.WOODEN_SHAFT;
    }

    public NodeState kineticState() { return state; }
    public double omegaRadS() { return state.omegaRadS(); }
    public double torqueNm() { return state.torqueNm(); }
    public KineticStatus status() { return wornOut ? KineticStatus.WORN_OUT : state.status(); }
    public BlockPos beltPartner() { return beltPartner; }
    public double wearRatio() { return wearRatio; }
    public boolean isWornOut() { return wornOut; }
    public boolean isLubricated() { return oilSeconds > 0.0; }

    public void setBeltLink(BlockPos partner, boolean dropOwner) {
        this.beltPartner = partner;
        this.beltDropOwner = dropOwner;
        setChanged();
        if (level instanceof ServerLevel serverLevel) {
            serverLevel.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    /**
     * ベルトを解除し、この側でwoven_beltをドロップしてよいか返す。
     * 相方がロード済みで相互参照中なら相方も解除してtrue（1本ドロップ）。
     * 相方が未ロードの場合はdropOwner側のみtrueとし、後日相方ロード時に整合を取ることで複製を完全に防ぐ。
     */
    public boolean unlinkBeltOnRemove(ServerLevel level) {
        BlockPos old = this.beltPartner;
        boolean owner = this.beltDropOwner;
        this.beltPartner = null;
        this.beltDropOwner = false;
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        if (old == null) return false;
        if (level.hasChunkAt(old)) {
            if (level.getBlockEntity(old) instanceof KineticBlockEntity other && worldPosition.equals(other.beltPartner)) {
                other.beltPartner = null;
                other.beltDropOwner = false;
                other.setChanged();
                level.sendBlockUpdated(old, other.getBlockState(), other.getBlockState(), Block.UPDATE_CLIENTS);
                return true;
            }
            return false;
        }
        return owner;
    }

    public void initRedstoneState(boolean powered) {
        this.lastRedstonePowered = powered;
        this.disengagedByRedstone = powered;
        setChanged();
    }

    public void setManualClutchEngaged(ServerLevel level, BlockState state, boolean engaged) {
        this.disengagedByRedstone = false;
        level.setBlock(worldPosition, state.setValue(KineticBlock.ENGAGED, engaged), Block.UPDATE_ALL);
        setChanged();
        KineticNetworkManager.get(level).markTopologyDirty(worldPosition);
    }

    public void onRedstoneChanged(ServerLevel level, BlockState state, boolean powered) {
        if (powered == lastRedstonePowered) return;
        lastRedstonePowered = powered;
        if (powered) {
            if (state.getValue(KineticBlock.ENGAGED)) {
                disengagedByRedstone = true;
                level.setBlock(worldPosition, state.setValue(KineticBlock.ENGAGED, false), Block.UPDATE_ALL);
                KineticNetworkManager.get(level).markTopologyDirty(worldPosition);
            }
        } else if (disengagedByRedstone) {
            disengagedByRedstone = false;
            if (!state.getValue(KineticBlock.ENGAGED)) {
                level.setBlock(worldPosition, state.setValue(KineticBlock.ENGAGED, true), Block.UPDATE_ALL);
                KineticNetworkManager.get(level).markTopologyDirty(worldPosition);
            }
        }
        setChanged();
    }

    public void applyLubrication(ServerLevel level, double seconds) {
        oilSeconds = Math.min(3600.0, oilSeconds + seconds);
        setChanged();
        KineticNetworkManager.get(level).markPowerDirty(worldPosition);
    }

    public void repair(ServerLevel level) {
        wearRatio = 0.0;
        overloadSeconds = 0.0;
        wornOut = false;
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    /** 人力クランクの右クリック操作。4m以内で操作継続中のみ駆動する。 */
    public void crank(ServerLevel level, ServerPlayer player) {
        if (partType() != KineticPartType.HAND_CRANK) return;
        if (player.distanceToSqr(worldPosition.getCenter()) > CRANK_MAX_DIST_SQR) {
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.crank_too_far"), true);
            return;
        }
        boolean wasActive = isCrankActive(level);
        crankerUuid = player.getUUID();
        crankerRef = new WeakReference<>(player);
        crankUntilTick = level.getGameTime() + CRANK_DURATION_TICKS;
        level.scheduleTick(worldPosition, getBlockState().getBlock(), 10);
        if (!wasActive) {
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
        }
        KineticNetworkManager.get(level).flushNow();
        if (state.status() == KineticStatus.RUNNING && Math.abs(state.omegaRadS()) > 0.0) {
            ResearchManager.report(player, AshenFrontierCore.id("kinetics_event"), "network_operated");
            if (state.sourcePowerW() > 0.0) {
                ResearchManager.report(player, AshenFrontierCore.id("kinetics_event"), "rotary_processing_ready");
            }
        }
        describe(player);
    }

    public void onScheduledTick(ServerLevel level) {
        if (partType() != KineticPartType.HAND_CRANK) return;
        if (isCrankActive(level)) {
            level.scheduleTick(worldPosition, getBlockState().getBlock(), 10);
        } else if (crankerUuid != null) {
            crankerUuid = null;
            crankerRef = null;
            crankUntilTick = 0;
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
        }
    }

    private boolean isCrankActive(ServerLevel level) {
        if (partType() != KineticPartType.HAND_CRANK || crankerUuid == null) return false;
        if (level.getGameTime() > crankUntilTick) return false;
        var player = level.getPlayerByUUID(crankerUuid);
        if (player == null && crankerRef != null) {
            var cached = crankerRef.get();
            if (cached != null && cached.level() == level && !cached.isRemoved()) {
                player = cached;
            }
        }
        return player != null && player.isAlive() && player.distanceToSqr(worldPosition.getCenter()) <= CRANK_MAX_DIST_SQR;
    }

    public void describe(ServerPlayer player) {
        KineticStatus effective = status();
        String msgKey = effective.translationKey();
        if (effective == KineticStatus.JAMMED && state.jamPos() != null) {
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.inspect_jammed",
                    state.jamPos().getX(), state.jamPos().getY(), state.jamPos().getZ()), true);
            return;
        }
        player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.inspect",
                Component.translatable(msgKey),
                String.format(Locale.ROOT, "%.2f", Math.abs(state.omegaRadS())),
                String.format(Locale.ROOT, "%.1f", state.torqueNm()),
                String.format(Locale.ROOT, "%.1f", state.sourcePowerW()),
                Math.round(wearRatio * 100.0)), true);
    }

    @Override
    public int coaxialPortSign(ServerLevel level, Direction face) {
        if (wornOut) return 0;
        BlockState bs = getBlockState();
        KineticPartType type = partType();
        if (type == KineticPartType.WOODEN_CLUTCH) {
            if (!bs.getValue(KineticBlock.ENGAGED) || !bs.getValue(KineticBlock.PIN_INTACT)) return 0;
        }
        if (type == KineticPartType.HAND_CRANK) {
            return face == bs.getValue(KineticBlock.FACING).getOpposite() ? 1 : 0;
        }
        Direction.Axis axis = bs.getValue(KineticBlock.AXIS);
        if (type.isGearbox()) {
            if (face.getAxis() == axis) return 0;
            return gearboxPortSign(axis, face);
        }
        return face.getAxis() == axis ? 1 : 0;
    }

    private static int gearboxPortSign(Direction.Axis closedAxis, Direction face) {
        return switch (closedAxis) {
            case Y -> (face == Direction.NORTH || face == Direction.SOUTH) ? 1 : -1;
            case X -> (face == Direction.UP || face == Direction.DOWN) ? 1 : -1;
            case Z -> (face == Direction.UP || face == Direction.DOWN) ? 1 : -1;
        };
    }

    @Override
    public List<Edge> kineticEdges(ServerLevel level) {
        if (wornOut) return List.of();
        // 1. 任意のKineticNode（#252/#253/#254およびRelicEquipmentEntityアダプタ含む）との同軸接続
        List<Edge> edges = new ArrayList<>(coaxialNeighborEdges(level, worldPosition));
        KineticPartType type = partType();
        BlockState bs = getBlockState();

        // 2. 平歯車の隣接噛み合い（同一軸・軸直交の4隣接方向）
        if (type.isGear()) {
            Direction.Axis myAxis = bs.getValue(KineticBlock.AXIS);
            for (Direction dir : Direction.values()) {
                if (dir.getAxis() == myAxis) continue;
                BlockPos neighborPos = worldPosition.relative(dir);
                if (!level.hasChunkAt(neighborPos)) continue;
                if (level.getBlockEntity(neighborPos) instanceof KineticBlockEntity neighbor && !neighbor.wornOut) {
                    KineticPartType nType = neighbor.partType();
                    if (nType.isGear() && neighbor.getBlockState().getValue(KineticBlock.AXIS) == myAxis) {
                        Rational meshRatio = gearMeshRatio(type, nType);
                        edges.add(Edge.rigid(neighborPos, meshRatio, KineticPartType.GEAR_MESH_FRICTION_NM));
                    }
                }
            }
        }

        // 3. プーリー＆織布ベルト（平行軸 2〜6B、同方向 1:1 / 1:2 / 2:1、180 N·m保護スリップ）
        if (type == KineticPartType.WOODEN_PULLEY && beltPartner != null && level.hasChunkAt(beltPartner)) {
            if (level.getBlockEntity(beltPartner) instanceof KineticBlockEntity partner
                    && partner.partType() == KineticPartType.WOODEN_PULLEY
                    && !partner.wornOut
                    && worldPosition.equals(partner.beltPartner)
                    && partner.getBlockState().getValue(KineticBlock.AXIS) == bs.getValue(KineticBlock.AXIS)) {
                int myDia = bs.getValue(KineticBlock.LARGE_PULLEY) ? 2 : 1;
                int theirDia = partner.getBlockState().getValue(KineticBlock.LARGE_PULLEY) ? 2 : 1;
                edges.add(Edge.belt(beltPartner, Rational.of(myDia, theirDia), KineticPartType.PULLEY_SLIP_TORQUE_NM));
            }
        }

        return edges;
    }

    private static Rational gearMeshRatio(KineticPartType from, KineticPartType to) {
        if (from == to) return Rational.NEG_ONE;
        return from == KineticPartType.SMALL_WOODEN_GEAR ? Rational.NEG_HALF : Rational.NEG_TWO;
    }

    @Override
    public KineticSolver.NodeSpec kineticSpec(ServerLevel level) {
        KineticPartType type = partType();
        double friction = (type == KineticPartType.WOODEN_BEARING_BLOCK && oilSeconds > 0.0)
                ? type.oiledFrictionNm()
                : type.dryFrictionNm();
        KineticSolver.SourceSpec source = KineticSolver.SourceSpec.NONE;
        if (type == KineticPartType.HAND_CRANK && isCrankActive(level) && !wornOut) {
            source = new KineticSolver.SourceSpec(
                    KineticPartType.HAND_CRANK_STALL_NM,
                    KineticPartType.HAND_CRANK_MAX_OMEGA,
                    1
            );
        }
        return new KineticSolver.NodeSpec(
                friction,
                0.0,
                type.ratedTorqueNm(),
                type.ratedOmegaRadS(),
                source,
                KineticSolver.LoadSpec.NONE
        );
    }

    @Override
    public void onKineticState(ServerLevel level, NodeState newState) {
        this.state = newState;
        boolean omegaChanged = Double.isNaN(syncedOmega) || Math.abs(newState.omegaRadS() - syncedOmega) > 1e-3;
        boolean statusChanged = syncedStatus != newState.status();
        if (omegaChanged || statusChanged) {
            syncedOmega = newState.omegaRadS();
            syncedStatus = newState.status();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public void onKineticWearTick(ServerLevel level, NodeState current, double dtSeconds) {
        if (wornOut || current.status() != KineticStatus.RUNNING) return;
        KineticPartType type = partType();
        boolean exceeded = Math.abs(current.torqueNm()) > type.ratedTorqueNm() + 1e-6
                || Math.abs(current.omegaRadS()) > type.ratedOmegaRadS() + 1e-6;

        if (type == KineticPartType.WOODEN_CLUTCH) {
            if (exceeded) {
                overloadSeconds += dtSeconds;
                if (overloadSeconds >= CLUTCH_SHEAR_SECONDS) {
                    overloadSeconds = 0.0;
                    BlockState bs = getBlockState();
                    if (bs.getValue(KineticBlock.PIN_INTACT)) {
                        level.setBlock(worldPosition, bs.setValue(KineticBlock.PIN_INTACT, false), Block.UPDATE_ALL);
                        KineticNetworkManager.get(level).markTopologyDirty(worldPosition);
                    }
                }
                setChanged();
            } else if (overloadSeconds > 0.0) {
                overloadSeconds = 0.0;
                setChanged();
            }
            return;
        }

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

        if (type == KineticPartType.WOODEN_BEARING_BLOCK && Math.abs(current.omegaRadS()) > 1e-4) {
            boolean oiled = oilSeconds > 0.0;
            if (oiled) {
                oilSeconds = Math.max(0.0, oilSeconds - dtSeconds);
                if (oilSeconds == 0.0) {
                    KineticNetworkManager.get(level).markPowerDirty(worldPosition);
                }
            }
            double wearRate = oiled ? (1.0 / 10800.0) : (1.0 / 3600.0);
            wearRatio = Math.min(1.0, wearRatio + dtSeconds * wearRate);
            if (wearRatio >= 1.0) {
                wornOut = true;
                KineticNetworkManager.get(level).markTopologyDirty(worldPosition);
            }
            setChanged();
        } else if (type == KineticPartType.WOODEN_PULLEY && beltPartner != null && Math.abs(current.omegaRadS()) > 1e-4) {
            // 設計正本 2.4: 織布ベルトの平常定格内摩耗（緩やかに進行し、上限到達で停止・現地修理可能）
            wearRatio = Math.min(1.0, wearRatio + dtSeconds * (1.0 / 10800.0));
            if (wearRatio >= 1.0) {
                wornOut = true;
                KineticNetworkManager.get(level).markTopologyDirty(worldPosition);
            }
            setChanged();
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel serverLevel) {
            // 相方が未ロード中に破壊されていた場合の片側ベルト残留を整合させる
            if (beltPartner != null && serverLevel.hasChunkAt(beltPartner)) {
                boolean valid = serverLevel.getBlockEntity(beltPartner) instanceof KineticBlockEntity other
                        && other.partType() == KineticPartType.WOODEN_PULLEY
                        && worldPosition.equals(other.beltPartner);
                if (!valid) {
                    boolean drop = beltDropOwner;
                    beltPartner = null;
                    beltDropOwner = false;
                    setChanged();
                    if (drop) {
                        Containers.dropItemStack(serverLevel, worldPosition.getX() + 0.5,
                                worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5,
                                new ItemStack(KineticsContent.item("woven_belt")));
                    }
                }
            }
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
        if (beltPartner != null) {
            tag.putLong("belt_partner", beltPartner.asLong());
            tag.putBoolean("belt_drop_owner", beltDropOwner);
        }
        if (lastRedstonePowered) tag.putBoolean("last_rs", true);
        if (disengagedByRedstone) tag.putBoolean("rs_disengaged", true);
        if (oilSeconds > 0.0) tag.putDouble("oil_seconds", oilSeconds);
        if (wearRatio > 0.0) tag.putDouble("wear_ratio", wearRatio);
        if (overloadSeconds > 0.0) tag.putDouble("overload_seconds", overloadSeconds);
        if (wornOut) tag.putBoolean("worn_out", true);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        beltPartner = tag.contains("belt_partner") ? BlockPos.of(tag.getLong("belt_partner")) : null;
        beltDropOwner = tag.getBoolean("belt_drop_owner");
        lastRedstonePowered = tag.getBoolean("last_rs");
        disengagedByRedstone = tag.getBoolean("rs_disengaged");
        oilSeconds = tag.getDouble("oil_seconds");
        wearRatio = tag.getDouble("wear_ratio");
        overloadSeconds = tag.getDouble("overload_seconds");
        wornOut = tag.getBoolean("worn_out");
        if (tag.contains("sync_omega")) {
            double omega = tag.getDouble("sync_omega");
            String st = tag.getString("sync_status");
            KineticStatus parsed = KineticStatus.IDLE;
            try { parsed = KineticStatus.valueOf(st); } catch (IllegalArgumentException ignored) {}
            state = new NodeState(0, parsed, omega, 0, 0, 0, 0, false, null);
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putDouble("sync_omega", state.omegaRadS());
        tag.putString("sync_status", status().name());
        if (beltPartner != null) tag.putLong("belt_partner", beltPartner.asLong());
        tag.putBoolean("worn_out", wornOut);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
