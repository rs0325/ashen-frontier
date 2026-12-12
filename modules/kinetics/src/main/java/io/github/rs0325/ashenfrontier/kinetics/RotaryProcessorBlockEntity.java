package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentRetention;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.logistics.LogisticsEndpoint;
import io.github.rs0325.ashenfrontier.core.logistics.StationPortRules;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.core.recipe.ProcessingStation;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNode;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticSolver;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import io.github.rs0325.ashenfrontier.primitive.StationFoodAging;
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
 * 入力消費・出力生成・食品腐敗履歴（StationFoodAging）・触媒鋸刃摩耗を原子的に確定する。
 */
public final class RotaryProcessorBlockEntity extends BlockEntity implements KineticNode, LogisticsEndpoint {
    private static final double OVERLOAD_GRACE_SECONDS = 60.0;

    private ProcessingStation station = new ProcessingStation(1, 2, 0.000001);
    private final StationFoodAging foodAging = new StationFoodAging(1, 2);
    private UUID operatorTeamId;
    private NodeState kineticState = NodeState.IDLE;
    private KineticStatus localStatus = KineticStatus.IDLE;
    private boolean shaftMode;
    private double overloadSeconds;
    private double wearRatio;
    private boolean wornOut;
    private UUID foodSourceId = UUID.randomUUID();
    private long foodLeaseGeneration;
    private long foodLeaseFrom;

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
        long now = level.getGameTime();
        foodAging.finalizeAll(level, station, worldPosition, now);
        double x = worldPosition.getX() + 0.5;
        double y = worldPosition.getY() + 0.5;
        double z = worldPosition.getZ() + 0.5;
        for (int i = 0; i < station.inputSlots(); i++) {
            ItemStack in = station.input(i);
            if (!in.isEmpty()) {
                Containers.dropItemStack(level, x, y, z, in);
                station.clearInput(level, i);
                foodAging.clearInput(i);
            }
        }
        for (int i = 0; i < station.outputSlots(); i++) {
            ItemStack out = station.output(i);
            if (!out.isEmpty()) {
                Containers.dropItemStack(level, x, y, z, out);
                station.clearOutput(level, i);
                foodAging.clearOutput(i);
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
                StationFoodAging.giveToPlayer(player, prev);
            }
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
            KineticNetworkManager.get(level).flushNow();
            setChanged();
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.saw_blade_installed"), true);
            return;
        }

        long now = level.getGameTime();
        var pending = foodAging.finalizeInput(level, station, worldPosition, 0, now);
        if (pending.isPresent()) {
            player.displayClientMessage(Component.translatable(pending.get()), true);
            setChanged();
            return;
        }
        var prepared = foodAging.prepareIncoming(player, held, now);
        if (prepared.isEmpty()) {
            setChanged();
            return;
        }
        ItemStack incoming = prepared.get();
        int requested = player.isShiftKeyDown() ? held.getCount() : 1;
        ItemStack toInsert = incoming.copyWithCount(requested);
        ItemStack remainder = station.addInput(level, 0, toInsert, false);
        int inserted = requested - remainder.getCount();
        if (inserted > 0) {
            foodAging.onInsertedInput(player, held, inserted, 0, station.input(0));
            syncFoodRetention(level);
            if (!player.isCreative()) {
                held.shrink(inserted);
            }
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
            KineticNetworkManager.get(level).flushNow();
            setChanged();
            LogisticsEndpoint.Registry.notifyChanged(level, worldPosition);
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

        long now = level.getGameTime();
        var pending = foodAging.finalizeAll(level, station, worldPosition, now);
        if (pending.isPresent()) {
            player.displayClientMessage(Component.translatable(pending.get()), true);
            setChanged();
            return;
        }

        boolean collected = collectOutputs(level, player);
        if (player.isShiftKeyDown()) {
            ItemStack in = station.input(0);
            if (!in.isEmpty()) {
                station.setInput(level, 0, ItemStack.EMPTY);
                foodAging.clearInput(0);
                StationFoodAging.giveToPlayer(player, in);
                collected = true;
            }
            ItemStack tool = station.tool();
            if (!tool.isEmpty()) {
                station.setTool(level, ItemStack.EMPTY);
                StationFoodAging.giveToPlayer(player, tool);
                collected = true;
            }
        }
        if (collected) {
            syncFoodRetention(level);
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
            KineticNetworkManager.get(level).flushNow();
            setChanged();
            LogisticsEndpoint.Registry.notifyChanged(level, worldPosition);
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
                    StationFoodAging.giveToPlayer(player, taken);
                    if (station.output(i).isEmpty()) {
                        foodAging.clearOutput(i);
                    }
                    moved = true;
                }
            }
        }
        return moved;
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
            if (!KineticsHelpers.isRecipeResearchUnlocked(level, operatorTeamId, recipe)) continue;
            var slots = recipe.ingredientSlots(input);
            if (slots.isEmpty()) continue;
            if (!KineticsHelpers.satisfiesDryInputs(station, recipe, slots.get())) continue;
            if (recipe.conditions().catalyst().isPresent()) {
                ItemStack tool = station.tool();
                if (tool.isEmpty()) continue;
                var wear = tool.get(ItemProperties.WEAR);
                if (recipe.processing().toolWear() > 0 && (wear == null || wear.value() + recipe.processing().toolWear() > wear.maximum())) {
                    continue;
                }
            }
            if (!KineticsHelpers.hasOutputRoom(station, recipe.outputs())) continue;
            return Optional.of(new RecipeHolder<>(holder.id(), recipe));
        }
        return Optional.empty();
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
                KineticNetworkManager.get(level).markPowerDirty(worldPosition);
                return;
            }
        }

        double powerW = current.loadPowerW();
        if (powerW <= 0.0) {
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
            return;
        }

        localStatus = KineticStatus.RUNNING;
        double energyJ = powerW * dtSeconds;
        station.advance(level, teamOpt, facilityId(), Optional.empty(), energyJ);

        long now = level.getGameTime();
        if (foodAging.hasAny()) {
            foodAging.workAll(level, worldPosition, now);
            syncFoodRetention(level);
        }
        if (foodAging.finalizeInput(level, station, worldPosition, 0, now).isEmpty()
                && station.finish(level, teamOpt, facilityId(), Optional.empty())) {
            foodAging.onFinished(station);
            syncFoodRetention(level);
            LogisticsEndpoint.Registry.notifyChanged(level, worldPosition);
            var next = findStartableRecipe(level);
            if (next.isPresent()) {
                if (!station.start(level, teamOpt, next.get().id(), facilityId(), Optional.empty())) {
                    localStatus = KineticStatus.IDLE;
                    KineticNetworkManager.get(level).markPowerDirty(worldPosition);
                }
            } else {
                localStatus = KineticStatus.IDLE;
                KineticNetworkManager.get(level).markPowerDirty(worldPosition);
            }
        }
        setChanged();
    }

    @Override
    public ItemStack insert(ServerLevel level, Direction side, ItemStack stack, boolean simulate) {
        if (stack.isEmpty() || LogisticsEndpoint.stationInsertSlot(false, side) != StationPortRules.InsertSlot.INPUT) {
            return stack.copy();
        }
        if (kind().requiresSawBlade() && stack.is(KineticsContent.item("flint_saw_blade"))) {
            return stack.copy();
        }
        long now = level.getGameTime();
        ItemStack sanitized = stack.copy();
        sanitized.remove(FoodProperties.STORAGE);
        var incomingRot = sanitized.get(ItemProperties.ROT);
        if (incomingRot != null && incomingRot.lastCalculatedAt() != now) {
            return stack.copy();
        }
        if (simulate) {
            var previewed = foodAging.previewInput(level, station, worldPosition, 0, now);
            if (previewed.isEmpty()) return stack.copy();
            ItemStack cur = previewed.get();
            if (cur.isEmpty()) {
                if (station.active()) return stack.copy();
                int accept = Math.min(sanitized.getCount(), sanitized.getMaxStackSize());
                return sanitized.getCount() > accept ? sanitized.copyWithCount(sanitized.getCount() - accept) : ItemStack.EMPTY;
            }
            if (!ItemStack.isSameItemSameComponents(cur, sanitized)) return stack.copy();
            int space = cur.getMaxStackSize() - cur.getCount();
            if (space <= 0) return stack.copy();
            int accept = Math.min(sanitized.getCount(), space);
            return sanitized.getCount() > accept ? sanitized.copyWithCount(sanitized.getCount() - accept) : ItemStack.EMPTY;
        }
        if (foodAging.finalizeInput(level, station, worldPosition, 0, now).isPresent()) {
            return stack.copy();
        }
        ItemStack remainder = station.addInput(level, 0, sanitized, false);
        if (remainder.getCount() != stack.getCount()) {
            foodAging.trackInput(0, station.input(0));
            syncFoodRetention(level);
            KineticNetworkManager.get(level).markPowerDirty(worldPosition);
            setChanged();
            LogisticsEndpoint.Registry.notifyChanged(level, worldPosition);
        }
        return remainder;
    }

    @Override
    public ItemStack extract(ServerLevel level, Direction side, int maxCount, boolean simulate) {
        if (maxCount <= 0 || !LogisticsEndpoint.stationAllowsExtract(side)) return ItemStack.EMPTY;
        long now = level.getGameTime();
        for (int i = 0; i < station.outputSlots(); i++) {
            ItemStack out = station.output(i);
            if (!out.isEmpty()) {
                if (!simulate && foodAging.finalizeOutput(level, station, worldPosition, i, now).isPresent()) {
                    return ItemStack.EMPTY;
                }
                out = station.output(i);
                int take = Math.min(maxCount, out.getCount());
                if (simulate) {
                    return out.copyWithCount(take);
                }
                ItemStack extracted = station.takeOutput(level, i, take);
                if (!extracted.isEmpty()) {
                    if (station.output(i).isEmpty()) foodAging.clearOutput(i);
                    syncFoodRetention(level);
                    KineticNetworkManager.get(level).markPowerDirty(worldPosition);
                    setChanged();
                    LogisticsEndpoint.Registry.notifyChanged(level, worldPosition);
                }
                return extracted;
            }
        }
        return ItemStack.EMPTY;
    }

    private void syncFoodRetention(ServerLevel level) {
        long now = level.getGameTime();
        if (foodAging.hasAny()) {
            if (foodLeaseGeneration == 0) {
                foodLeaseGeneration = 1;
                foodLeaseFrom = Math.min(now, foodAging.earliestThrough());
            }
            EnvironmentRetention.request(level, foodSourceId, foodLeaseGeneration,
                    worldPosition.above(), foodLeaseFrom, now, 0, EnvironmentRetention.Action.RETAIN);
            EnvironmentRetention.request(level, foodSourceId, foodLeaseGeneration,
                    worldPosition.above(), foodLeaseFrom, Math.min(now, foodAging.earliestThrough()), 0,
                    EnvironmentRetention.Action.COMMIT);
        } else if (foodLeaseGeneration > 0) {
            EnvironmentRetention.request(level, foodSourceId, foodLeaseGeneration,
                    worldPosition.above(), foodLeaseFrom, now, 0, EnvironmentRetention.Action.END);
            EnvironmentRetention.request(level, foodSourceId, foodLeaseGeneration,
                    worldPosition.above(), foodLeaseFrom, now, 0, EnvironmentRetention.Action.COMMIT);
            EnvironmentRetention.request(level, foodSourceId, foodLeaseGeneration,
                    worldPosition.above(), foodLeaseFrom, now, 0, EnvironmentRetention.Action.RELEASE);
            foodLeaseGeneration = 0;
            foodLeaseFrom = 0;
        }
    }

    @Override
    public void setRemoved() {
        if (level instanceof ServerLevel serverLevel && foodLeaseGeneration > 0) {
            long now = serverLevel.getGameTime();
            EnvironmentRetention.request(serverLevel, foodSourceId, foodLeaseGeneration,
                    worldPosition.above(), foodLeaseFrom, now, 0, EnvironmentRetention.Action.END);
            EnvironmentRetention.request(serverLevel, foodSourceId, foodLeaseGeneration,
                    worldPosition.above(), foodLeaseFrom, now, 0, EnvironmentRetention.Action.COMMIT);
            EnvironmentRetention.request(serverLevel, foodSourceId, foodLeaseGeneration,
                    worldPosition.above(), foodLeaseFrom, now, 0, EnvironmentRetention.Action.RELEASE);
            foodLeaseGeneration = 0;
        }
        super.setRemoved();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel serverLevel) {
            if (foodAging.hasAny()) syncFoodRetention(serverLevel);
            KineticNetworkManager.get(serverLevel).markTopologyDirty(worldPosition);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("station", station.save(registries));
        if (foodAging.hasAny()) tag.put("food_aging", foodAging.save());
        if (operatorTeamId != null) tag.putUUID("operator_team", operatorTeamId);
        tag.putBoolean("shaft_mode", shaftMode);
        tag.putDouble("overload_seconds", overloadSeconds);
        tag.putDouble("wear_ratio", wearRatio);
        tag.putBoolean("worn_out", wornOut);
        if (foodLeaseGeneration > 0) {
            tag.putUUID("food_source_id", foodSourceId);
            tag.putLong("food_lease_gen", foodLeaseGeneration);
            tag.putLong("food_lease_from", foodLeaseFrom);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("station")) {
            station = ProcessingStation.load(tag.getCompound("station"), registries, 1, 2);
        }
        if (tag.contains("food_aging")) {
            foodAging.load(tag.getCompound("food_aging"));
        }
        operatorTeamId = tag.hasUUID("operator_team") ? tag.getUUID("operator_team") : null;
        shaftMode = tag.getBoolean("shaft_mode");
        overloadSeconds = tag.getDouble("overload_seconds");
        wearRatio = tag.getDouble("wear_ratio");
        wornOut = tag.getBoolean("worn_out");
        if (tag.hasUUID("food_source_id")) foodSourceId = tag.getUUID("food_source_id");
        foodLeaseGeneration = tag.getLong("food_lease_gen");
        foodLeaseFrom = tag.getLong("food_lease_from");
    }
}
