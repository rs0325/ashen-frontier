package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.logistics.LogisticsEndpoint;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.core.recipe.ProcessingStation;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNode;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticSolver;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * 石臼（millstone）および木枠製材機（sawmill）の無人連続加工BlockEntity。
 * 回転動力網から供給される実仕事率 P_m [W] を ProcessingStation の無人オーバーロードへ渡し、
 * 入力消費・出力生成・食品属性継承・触媒鋸刃摩耗を原子的に確定する。
 */
public final class RotaryProcessorBlockEntity extends BlockEntity implements KineticNode, LogisticsEndpoint {
    private static final double OVERLOAD_GRACE_SECONDS = 60.0;

    private ProcessingStation station = new ProcessingStation(1, 2, 0.000001);
    private UUID operatorTeamId;
    private NodeState kineticState = NodeState.IDLE;
    private KineticStatus localStatus = KineticStatus.IDLE;
    private boolean shaftMode;
    private double overloadSeconds;
    private double wearRatio;
    private boolean wornOut;

    public RotaryProcessorBlockEntity(BlockPos pos, BlockState state) {
        super(KineticsContent.ROTARY_PROCESSOR_ENTITY.get(), pos, state);
    }

    public RotaryProcessorBlock.Kind kind() {
        return getBlockState().getBlock() instanceof RotaryProcessorBlock block
                ? block.kind()
                : RotaryProcessorBlock.Kind.MILLSTONE;
    }

    public ResourceLocation facilityId() {
        return AshenFrontierCore.id(kind().facilityPath());
    }

    public ProcessingStation station() { return station; }
    public NodeState kineticState() { return kineticState; }
    public double omegaRadS() { return kineticState.omegaRadS(); }
    public boolean isWornOut() { return wornOut; }
    public double wearRatio() { return wearRatio; }

    public KineticStatus effectiveStatus() {
        if (wornOut) return KineticStatus.WORN_OUT;
        if (kineticState.status() != KineticStatus.RUNNING) return kineticState.status();
        return localStatus;
    }

    public void recordOperator(ServerPlayer player) {
        if (player.getServer() == null) return;
        this.operatorTeamId = UUID.fromString(TeamData.get(player.getServer()).ensurePersonalTeam(player).id());
        setChanged();
    }

    public void repair(ServerLevel level) {
        wearRatio = 0.0;
        overloadSeconds = 0.0;
        wornOut = false;
        setChanged();
    }

    public void dropContents(ServerLevel level) {
        double x = worldPosition.getX() + 0.5;
        double y = worldPosition.getY() + 0.5;
        double z = worldPosition.getZ() + 0.5;
        for (int i = 0; i < station.inputSlots(); i++) {
            ItemStack in = station.input(i);
            if (!in.isEmpty()) {
                Containers.dropItemStack(level, x, y, z, in);
                station.clearInput(level, i);
            }
        }
        for (int i = 0; i < station.outputSlots(); i++) {
            ItemStack out = station.output(i);
            if (!out.isEmpty()) {
                Containers.dropItemStack(level, x, y, z, out);
                station.clearOutput(level, i);
            }
        }
        ItemStack tool = station.tool();
        if (!tool.isEmpty()) {
            Containers.dropItemStack(level, x, y, z, tool);
            station.setTool(level, ItemStack.EMPTY);
        }
    }

    public void interactWithItem(ServerLevel level, ServerPlayer player, InteractionHand hand, ItemStack held) {
        recordOperator(player);
        RotaryProcessorBlock.Kind k = kind();
        if (k.requiresSawBlade() && held.is(KineticsContent.item("flint_saw_blade"))) {
            ItemStack prev = station.tool();
            station.setTool(level, held.copyWithCount(1));
            if (!player.isCreative()) {
                held.shrink(1);
            }
            if (!prev.isEmpty()) {
                giveOrDrop(player, prev);
            }
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
            KineticNetworkManager.get(level).flushNow();
            setChanged();
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.saw_blade_installed"), true);
            return;
        }

        int requested = player.isShiftKeyDown() ? held.getCount() : 1;
        ItemStack toInsert = held.copyWithCount(requested);
        ItemStack remainder = station.addInput(level, 0, toInsert, false);
        int inserted = requested - remainder.getCount();
        if (inserted > 0) {
            if (!player.isCreative()) {
                held.shrink(inserted);
            }
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
            KineticNetworkManager.get(level).flushNow();
            setChanged();
            describe(player);
        } else {
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.input_rejected"), true);
        }
    }

    public void interactEmptyHand(ServerLevel level, ServerPlayer player, Direction face) {
        recordOperator(player);
        if (kind() == RotaryProcessorBlock.Kind.SAWMILL && player.isShiftKeyDown() && face == Direction.UP) {
            shaftMode = !shaftMode;
            if (station.active()) station.cancel(level);
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
            KineticNetworkManager.get(level).flushNow();
            setChanged();
            player.displayClientMessage(Component.translatable(
                    shaftMode ? "kinetics.ashen_frontier.sawmill_mode_shaft" : "kinetics.ashen_frontier.sawmill_mode_board"), true);
            return;
        }
        boolean collected = collectOutputs(level, player);
        if (player.isShiftKeyDown()) {
            ItemStack in = station.input(0);
            if (!in.isEmpty()) {
                station.setInput(level, 0, ItemStack.EMPTY);
                giveOrDrop(player, in);
                collected = true;
            }
            ItemStack tool = station.tool();
            if (!tool.isEmpty()) {
                station.setTool(level, ItemStack.EMPTY);
                giveOrDrop(player, tool);
                collected = true;
            }
        }
        if (collected) {
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
            KineticNetworkManager.get(level).flushNow();
            setChanged();
        }
        describe(player);
    }

    private boolean collectOutputs(ServerLevel level, ServerPlayer player) {
        boolean moved = false;
        for (int i = 0; i < station.outputSlots(); i++) {
            ItemStack out = station.output(i);
            if (!out.isEmpty()) {
                ItemStack taken = station.takeOutput(level, i, out.getCount());
                if (!taken.isEmpty()) {
                    giveOrDrop(player, taken);
                    moved = true;
                }
            }
        }
        return moved;
    }

    private static void giveOrDrop(ServerPlayer player, ItemStack stack) {
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }

    public void describe(ServerPlayer player) {
        KineticStatus st = effectiveStatus();
        player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.inspect",
                Component.translatable(st.translationKey()),
                String.format(Locale.ROOT, "%.2f", Math.abs(kineticState.omegaRadS())),
                String.format(Locale.ROOT, "%.1f", kineticState.torqueNm()),
                String.format(Locale.ROOT, "%.1f", kineticState.loadPowerW()),
                Math.round(wearRatio * 100.0)), true);
    }

    private Optional<RecipeHolder<CommonRecipe>> findStartableRecipe(ServerLevel level) {
        if (station.input(0).isEmpty()) return Optional.empty();
        ResourceLocation facility = facilityId();
        RecipeInput input = new RecipeInput() {
            @Override public ItemStack getItem(int slot) { return station.input(slot); }
            @Override public int size() { return station.inputSlots(); }
        };
        for (var holder : level.getRecipeManager().getRecipes()) {
            if (!(holder.value() instanceof CommonRecipe recipe)) continue;
            if (!recipe.conditions().facility().filter(facility::equals).isPresent()) continue;
            if (kind() == RotaryProcessorBlock.Kind.SAWMILL) {
                boolean isShaftRecipe = holder.id().getPath().contains("wooden_shaft");
                if (shaftMode != isShaftRecipe) continue;
            }
            if (recipe.ingredientSlots(input).isEmpty()) continue;
            if (recipe.conditions().catalyst().isPresent()) {
                ItemStack tool = station.tool();
                if (tool.isEmpty()) continue;
                var wear = tool.get(ItemProperties.WEAR);
                if (recipe.processing().toolWear() > 0 && (wear == null || wear.value() + recipe.processing().toolWear() > wear.maximum())) {
                    continue;
                }
            }
            if (!hasOutputRoom(recipe.outputs())) continue;
            return Optional.of(new RecipeHolder<>(holder.id(), recipe));
        }
        return Optional.empty();
    }

    private boolean hasOutputRoom(List<ItemStack> products) {
        ItemStack[] sim = new ItemStack[station.outputSlots()];
        for (int i = 0; i < sim.length; i++) sim[i] = station.output(i);
        for (ItemStack product : products) {
            int remaining = product.getCount();
            for (ItemStack s : sim) {
                if (!s.isEmpty() && ItemStack.isSameItemSameComponents(s, product)) {
                    int space = s.getMaxStackSize() - s.getCount();
                    int add = Math.min(remaining, space);
                    s.grow(add);
                    remaining -= add;
                    if (remaining <= 0) break;
                }
            }
            for (int i = 0; i < sim.length && remaining > 0; i++) {
                if (sim[i].isEmpty()) {
                    int add = Math.min(remaining, product.getMaxStackSize());
                    sim[i] = product.copyWithCount(add);
                    remaining -= add;
                }
            }
            if (remaining > 0) return false;
        }
        return true;
    }

    private boolean hasWork(ServerLevel level) {
        if (wornOut) return false;
        if (station.active()) return true;
        return findStartableRecipe(level).isPresent();
    }

    @Override
    public int coaxialPortSign(ServerLevel level, Direction face) {
        if (wornOut) return 0;
        Direction back = getBlockState().getValue(RotaryProcessorBlock.FACING).getOpposite();
        if (kind() == RotaryProcessorBlock.Kind.MILLSTONE) {
            return (face == Direction.UP || face == Direction.DOWN || face == back) ? 1 : 0;
        }
        return face == back ? 1 : 0;
    }

    @Override
    public List<Edge> kineticEdges(ServerLevel level) {
        if (wornOut) return List.of();
        return coaxialNeighborEdges(level, worldPosition);
    }

    @Override
    public KineticSolver.NodeSpec kineticSpec(ServerLevel level) {
        RotaryProcessorBlock.Kind k = kind();
        boolean active = hasWork(level);
        KineticSolver.LoadSpec load = active
                ? new KineticSolver.LoadSpec(true, k.reqTorqueNm(), k.viscousLoad(), k.minOmega())
                : KineticSolver.LoadSpec.NONE;
        return new KineticSolver.NodeSpec(
                k.idleFrictionNm(),
                0.0,
                k.ratedTorqueNm(),
                k.ratedOmega(),
                KineticSolver.SourceSpec.NONE,
                load
        );
    }

    @Override
    public void onKineticState(ServerLevel level, NodeState state) {
        this.kineticState = state;
        if (state.status() != KineticStatus.RUNNING) {
            this.localStatus = state.status();
        } else if (hasWork(level) && Math.abs(state.omegaRadS()) < kind().minOmega() - 1e-9) {
            this.localStatus = KineticStatus.UNDERSPEED;
        } else {
            this.localStatus = hasWork(level) ? KineticStatus.RUNNING : KineticStatus.IDLE;
        }
    }

    @Override
    public void onKineticWearTick(ServerLevel level, NodeState current, double dtSeconds) {
        if (wornOut || current.status() != KineticStatus.RUNNING) return;
        RotaryProcessorBlock.Kind k = kind();
        boolean exceeded = Math.abs(current.torqueNm()) > k.ratedTorqueNm() + 1e-6
                || Math.abs(current.omegaRadS()) > k.ratedOmega() + 1e-6;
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

        double absOmega = Math.abs(current.omegaRadS());
        if (absOmega < k.minOmega() - 1e-9) {
            localStatus = hasWork(level) ? KineticStatus.UNDERSPEED : KineticStatus.IDLE;
            return;
        }

        Optional<UUID> teamOpt = Optional.ofNullable(operatorTeamId);
        if (!station.active()) {
            var candidate = findStartableRecipe(level);
            if (candidate.isEmpty()) {
                localStatus = KineticStatus.IDLE;
                return;
            }
            if (!station.start(level, teamOpt, candidate.get().id(), facilityId(), Optional.empty())) {
                localStatus = KineticStatus.IDLE;
                return;
            }
        }

        localStatus = KineticStatus.RUNNING;
        double powerW = current.loadPowerW();
        if (powerW <= 0.0) {
            powerW = (k.reqTorqueNm() + k.viscousLoad() * absOmega) * absOmega;
        }
        double energyJ = powerW * dtSeconds;
        station.advance(level, teamOpt, facilityId(), Optional.empty(), energyJ);
        if (station.finish(level, teamOpt, facilityId(), Optional.empty())) {
            // 次バッチが開始可能なら連続稼働、不可なら負荷解除を動力網へ通知
            var next = findStartableRecipe(level);
            if (next.isPresent()) {
                station.start(level, teamOpt, next.get().id(), facilityId(), Optional.empty());
            } else {
                localStatus = KineticStatus.IDLE;
                KineticNetworkManager.get(level).markPowerDirty(worldPosition);
            }
        }
        setChanged();
    }

    @Override
    public ItemStack insert(ServerLevel level, Direction side, ItemStack stack, boolean simulate) {
        ItemStack remainder = station.addInput(level, 0, stack, simulate);
        if (!simulate && remainder.getCount() != stack.getCount()) {
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
            setChanged();
        }
        return remainder;
    }

    @Override
    public ItemStack extract(ServerLevel level, Direction side, int maxCount, boolean simulate) {
        if (maxCount <= 0) return ItemStack.EMPTY;
        for (int i = 0; i < station.outputSlots(); i++) {
            ItemStack out = station.output(i);
            if (!out.isEmpty()) {
                int take = Math.min(maxCount, out.getCount());
                if (simulate) {
                    return out.copyWithCount(take);
                }
                ItemStack extracted = station.takeOutput(level, i, take);
                if (!extracted.isEmpty()) {
                    KineticNetworkManager.get(level).markPowerDirty(worldPosition);
                    setChanged();
                }
                return extracted;
            }
        }
        return ItemStack.EMPTY;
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
        tag.put("station", station.save(registries));
        if (operatorTeamId != null) tag.putUUID("operator_team", operatorTeamId);
        tag.putBoolean("shaft_mode", shaftMode);
        tag.putDouble("overload_seconds", overloadSeconds);
        tag.putDouble("wear_ratio", wearRatio);
        tag.putBoolean("worn_out", wornOut);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("station")) {
            station = ProcessingStation.load(tag.getCompound("station"), registries, 1, 2);
        }
        operatorTeamId = tag.hasUUID("operator_team") ? tag.getUUID("operator_team") : null;
        shaftMode = tag.getBoolean("shaft_mode");
        overloadSeconds = tag.getDouble("overload_seconds");
        wearRatio = tag.getDouble("wear_ratio");
        wornOut = tag.getBoolean("worn_out");
    }
}
