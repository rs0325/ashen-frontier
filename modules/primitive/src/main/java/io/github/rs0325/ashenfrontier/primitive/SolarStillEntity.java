package io.github.rs0325.ashenfrontier.primitive;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentRetention;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.core.recipe.ProcessingStation;
import io.github.rs0325.ashenfrontier.core.recipe.WaterMass;
import io.github.rs0325.ashenfrontier.core.recipe.WaterTank;
import io.github.rs0325.ashenfrontier.core.water.WaterTankOwner;
import io.github.rs0325.ashenfrontier.core.water.WaterTransfers;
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
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;

/** 太陽熱蒸留器の状態。非揮発性汚染代表のcontaminated_water 4 kgから清浄水2 kg＋濃縮残水2 kgを生成する。 */
public final class SolarStillEntity extends BlockEntity implements WaterTankOwner {
    private static final ResourceLocation RECIPE = AshenFrontierCore.id("primitive/solar_distill");
    private static final ResourceLocation FACILITY = AshenFrontierCore.id("solar_still");
    private static final ResourceLocation CONTAMINATED = AshenFrontierCore.id("contaminated_water");

    private ProcessingStation station = new ProcessingStation(1, 1, 4.0);
    private long residueMg;
    private double accumulatedSolarJ;
    private String lastStopReason = "";
    private UUID worker;
    private UUID environmentOwner = UUID.randomUUID();
    private long environmentGeneration;
    private long environmentFrom;
    private boolean environmentActive;
    private long lastTick;
    private boolean clockPending;

    public SolarStillEntity(BlockPos pos, BlockState state) { super(PrimitiveContent.SOLAR_STILL_ENTITY.get(), pos, state); }

    ProcessingStation station() { return station; }
    @Override
    public WaterTank waterTank() { return station.water(); }
    long residueMg() { return residueMg; }
    double accumulatedSolarJ() { return accumulatedSolarJ; }
    String lastStopReason() { return lastStopReason; }

    public void interact(ServerPlayer player, InteractionHand hand, Direction face) {
        if (station.active() && worker != null && !worker.equals(player.getUUID())) {
            player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.busy"));
            return;
        }
        work();
        var held = player.getItemInHand(hand);
        var storedKg = held.get(RelicProperties.CONTENT_MASS.get());
        if (storedKg != null && storedKg >= 0 && storedKg <= WaterMass.MAX_KG) {
            held.set(RelicProperties.CONTENT_MASS, WaterMass.toKg(WaterMass.fromKg(storedKg)));
        }
        if (held.isEmpty() && player.isShiftKeyDown()) {
            if (face == Direction.DOWN && residueMg > 0) {
                residueMg = 0;
                player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.residue_disposed"));
            } else {
                station.cancel(player);
                accumulatedSolarJ = 0;
                worker = null;
                if (face != Direction.UP) {
                    give(player, station.input(0));
                    station.setInput(player, 0, ItemStack.EMPTY);
                    give(player, station.takeOutput(player, 0, 1));
                }
            }
        } else if (residueMg > 0 && player.isShiftKeyDown() && held.is(PrimitiveContent.item("ceramic_pot"))
                && held.getCount() == 1) {
            long moved = withdrawResidue(held, residueMg);
            if (moved > 0) {
                residueMg -= moved;
                player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.residue_withdrawn", WaterMass.toKg(moved)));
            } else {
                player.sendSystemMessage(Component.translatable("water.ashen_frontier.invalid_container", 0.0));
            }
        } else if (held.has(RelicProperties.CONTENT_MASS.get()) && (!held.is(PrimitiveContent.item("ceramic_pot"))
                || held.getOrDefault(RelicProperties.CONTENT_MASS.get(), 0.0) > 0 || player.isShiftKeyDown())) {
            var result = player.isShiftKeyDown()
                    ? WaterTransfers.tankToContainer(player, hand, this, 4)
                    : WaterTransfers.containerToTank(player, hand, this, 4);
            if (result.movedMg() > 0) {
                station.cancel(player);
                accumulatedSolarJ = 0;
                worker = null;
            }
            player.sendSystemMessage(result.message());
        } else if (!station.active() && held.is(PrimitiveContent.item("ceramic_pot"))
                && held.getOrDefault(RelicProperties.CONTENT_MASS.get(), 0.0) == 0
                && !Boolean.TRUE.equals(held.get(NatureProperties.CONCENTRATED_RESIDUE.get()))
                && station.input(0).isEmpty()) {
            station.setInput(player, 0, held.split(1));
        } else if (held.isEmpty()) {
            if (!station.output(0).isEmpty()) {
                give(player, station.takeOutput(player, 0, 1));
            } else if (residueMg > 0) {
                player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.residue_blocking"));
            } else {
                long now = level.getGameTime();
                retainEnvironment(now);
                var environment = EnvironmentQuery.sample((ServerLevel) level, worldPosition, now, now);
                if (station.active() || station.start(player, RECIPE, FACILITY, environment)) {
                    worker = player.getUUID();
                    lastTick = now;
                    clockPending = false;
                    station.advance(player, FACILITY, environment, 0, OptionalDouble.empty(), 0);
                    level.scheduleTick(worldPosition, getBlockState().getBlock(), 200);
                } else {
                    player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.distill_requirements"));
                }
            }
        }
        if (worker == null || !station.active()) releaseEnvironment();
        describe(player);
        setChanged();
    }

    public void work() {
        if (!(level instanceof ServerLevel server) || worker == null || !station.active()) return;
        var entity = server.getPlayerByUUID(worker);
        if (!(entity instanceof ServerPlayer player)) {
            worker = null;
            releaseEnvironment();
            return;
        }
        long now = server.getGameTime();
        if (clockPending) {
            lastTick = now;
            clockPending = false;
        }
        if (now <= lastTick) {
            level.scheduleTick(worldPosition, getBlockState().getBlock(), 200);
            return;
        }
        var request = EnvironmentQuery.query(server, worldPosition, lastTick, now);
        var environment = request.values();
        if (environment.isEmpty()) {
            lastStopReason = request.reason().orElse("primitive.ashen_frontier.environment_missing");
            level.scheduleTick(worldPosition, getBlockState().getBlock(), 200);
            return;
        }
        lastStopReason = "";
        for (var sample : environment.get()) {
            boolean skyOpen = !sample.covered();
            double gainedJ = SolarStillPhysics.effectiveSolarJoulesM2(
                    sample.solarJoulesM2(), sample.temperatureK(), sample.pressurePa(), skyOpen);
            if (!skyOpen) lastStopReason = "primitive.ashen_frontier.shaded";
            else if (sample.temperatureK() <= 273.15) lastStopReason = "primitive.ashen_frontier.frozen";
            else if (sample.solarJoulesM2() == 0) lastStopReason = "primitive.ashen_frontier.no_sunlight";
            else if (gainedJ == 0) lastStopReason = "primitive.ashen_frontier.unsuitable_environment";
            else lastStopReason = "";

            if (station.advanceInterval(player, FACILITY, sample, gainedJ, OptionalDouble.empty(),
                    gainedJ > 0 ? Double.MAX_VALUE : 0)) {
                accumulatedSolarJ = Math.min(SolarStillPhysics.BATCH_SOLAR_JOULES_M2, accumulatedSolarJ + gainedJ);
            }
            if (station.finish(player, FACILITY, Optional.of(sample))) {
                residueMg += SolarStillPhysics.RESIDUE_MG;
                accumulatedSolarJ = 0;
                worker = null;
                player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.distill_finished"));
                break;
            }
        }
        lastTick = now;
        if (environmentActive) environment(EnvironmentRetention.Action.COMMIT, lastTick);
        if (!station.active()) releaseEnvironment();
        else level.scheduleTick(worldPosition, getBlockState().getBlock(), 200);
        setChanged();
    }

    static long withdrawResidue(ItemStack pot, long availableMg) {
        if (availableMg <= 0 || pot.getCount() != 1) return 0;
        Double stored = pot.get(RelicProperties.CONTENT_MASS.get());
        if (stored == null || !Double.isFinite(stored) || stored < 0 || stored > WaterMass.MAX_KG) return 0;
        long contained = WaterMass.fromKg(stored);
        if (contained > 4_000_000L) return 0;
        if (contained > 0 && (!Boolean.TRUE.equals(pot.get(NatureProperties.CONCENTRATED_RESIDUE.get()))
                || !CONTAMINATED.equals(pot.get(NatureProperties.QUALITY.get())))) {
            return 0;
        }
        long moved = Math.min(availableMg, 4_000_000L - contained);
        if (moved <= 0) return 0;
        pot.set(RelicProperties.CONTENT_MASS, WaterMass.toKg(contained + moved));
        pot.set(NatureProperties.QUALITY, CONTAMINATED);
        pot.set(NatureProperties.CONCENTRATED_RESIDUE, true);
        return moved;
    }

    private void describe(ServerPlayer player) {
        var water = station.water().contents();
        player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.still_status",
                water.massKg(),
                water.quality().<Component>map(q -> Component.translatable("fluid_type." + q.getNamespace() + "." + q.getPath()))
                        .orElseGet(() -> Component.literal("-")),
                WaterMass.toKg(residueMg)));
        player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.solar_progress",
                String.format(java.util.Locale.ROOT, "%.2f", accumulatedSolarJ / 1_000_000.0)));
        if (!lastStopReason.isEmpty()) player.sendSystemMessage(Component.translatable(lastStopReason));
        level.getRecipeManager().byKey(RECIPE).ifPresent(h -> {
            if (h.value() instanceof CommonRecipe recipe)
                recipe.serverDisplayLines(player).forEach(player::sendSystemMessage);
        });
    }

    private void retainEnvironment(long now) {
        if (environmentActive) return;
        environmentGeneration = Math.incrementExact(environmentGeneration);
        environmentFrom = now;
        lastTick = now;
        environmentActive = true;
        var accepted = environment(EnvironmentRetention.Action.RETAIN, now);
        if (accepted.isPresent() && !accepted.get()) {
            environmentOwner = UUID.randomUUID();
            environmentGeneration = 1;
            environment(EnvironmentRetention.Action.RETAIN, now);
        }
    }

    private Optional<Boolean> environment(EnvironmentRetention.Action action, long tick) {
        return EnvironmentRetention.request((ServerLevel) level, environmentOwner,
                environmentGeneration, worldPosition.above(), environmentFrom, tick, 0, action);
    }

    private void releaseEnvironment() {
        if (!environmentActive || !(level instanceof ServerLevel)) return;
        environment(EnvironmentRetention.Action.END, lastTick);
        environment(EnvironmentRetention.Action.COMMIT, lastTick);
        environment(EnvironmentRetention.Action.RELEASE, lastTick);
        environmentActive = false;
        setChanged();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel) releaseEnvironment();
    }

    private static void give(ServerPlayer player, ItemStack stack) {
        if (!stack.isEmpty() && !player.getInventory().add(stack)) player.drop(stack, false);
    }

    public void dropStored() {
        if (level.isClientSide) return;
        releaseEnvironment();
        var stack = new ItemStack(getBlockState().getBlock());
        saveToItem(stack, level.registryAccess());
        Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, stack);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("processing", station.save(registries));
        tag.putLong("residue_mg", residueMg);
        tag.putDouble("accumulated_solar_j", accumulatedSolarJ);
        tag.putUUID("environment_owner", environmentOwner);
        tag.putLong("environment_generation", environmentGeneration);
        tag.putLong("environment_from", environmentFrom);
        tag.putBoolean("environment_active", environmentActive);
        tag.putLong("environment_tick", lastTick);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("processing")) station = ProcessingStation.load(tag.getCompound("processing"), registries);
        residueMg = tag.getLong("residue_mg");
        accumulatedSolarJ = tag.getDouble("accumulated_solar_j");
        if (tag.hasUUID("environment_owner")) environmentOwner = tag.getUUID("environment_owner");
        environmentGeneration = tag.getLong("environment_generation");
        environmentFrom = tag.getLong("environment_from");
        environmentActive = tag.getBoolean("environment_active");
        lastTick = tag.getLong("environment_tick");
        worker = null;
        clockPending = true;
    }
}
