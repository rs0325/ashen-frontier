package io.github.rs0325.ashenfrontier.primitive;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.MaterialData;
import io.github.rs0325.ashenfrontier.core.ToolWearEvent;
import io.github.rs0325.ashenfrontier.core.catalog.FuelData;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.environment.CombustionEvent;
import io.github.rs0325.ashenfrontier.core.environment.CombustionSourceQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentBudget;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentRetention;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import io.github.rs0325.ashenfrontier.core.logistics.LogisticsEndpoint;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.core.recipe.ProcessingStation;
import io.github.rs0325.ashenfrontier.core.recipe.WaterMass;
import io.github.rs0325.ashenfrontier.core.recipe.WaterTank;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.time.GameTime;
import io.github.rs0325.ashenfrontier.core.water.WaterTankOwner;
import io.github.rs0325.ashenfrontier.core.water.WaterTransfers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.common.NeoForge;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * 燃料式蒸留器の状態。3 kW燃料入力・熱利用20%で4 kg汚染水を2 kg清浄水＋2 kg濃縮残水へ蒸留する。
 * CombustionEvent（sourceId/sequence）とEnvironmentRetention（#135/#137契約）を遵守する。
 */
public final class FuelStillEntity extends BlockEntity implements WaterTankOwner, LogisticsEndpoint {
    private static final ResourceLocation RECIPE = AshenFrontierCore.id("primitive/fuel_distill");
    private static final ResourceLocation FACILITY = AshenFrontierCore.id("fuel_still");
    private static final Map<MinecraftServer, Map<UUID, WeakReference<FuelStillEntity>>> SOURCES = new WeakHashMap<>();

    private ProcessingStation station = new ProcessingStation(1, 1, 4.0);
    private final FuelStillHeat heat = new FuelStillHeat();
    private long residueMg;
    private ItemStack fuel = ItemStack.EMPTY;
    private ItemStack tinder = ItemStack.EMPTY;
    private ItemStack ignitionTool = ItemStack.EMPTY;
    private ResourceLocation fuelProfile;
    private UUID sourceId = UUID.randomUUID();
    private long notificationSequence;
    private UUID worker;
    private long workTick;
    private long lastTick = -1;
    private long coolingTarget = -1, workTarget = -1;
    private long leaseGeneration, leaseFrom, handoffTick = -1;
    private BlockPos heatReference;
    private double frictionSeconds;
    private boolean igniting;
    private boolean lit;
    private boolean restored, discardClosed;

    public FuelStillEntity(BlockPos pos, BlockState state) { super(PrimitiveContent.FUEL_STILL_ENTITY.get(), pos, state); }

    ProcessingStation station() { return station; }
    FuelStillHeat heat() { return heat; }
    @Override
    public WaterTank waterTank() { return station.water(); }
    long residueMg() { return residueMg; }
    boolean lit() { return lit; }
    private static boolean dry(ItemStack stack) { return stack.getOrDefault(NatureProperties.MOISTURE.get(), 0.0) == 0; }

    public void interact(ServerPlayer player, InteractionHand hand, Direction face) {
        if (worker != null && !worker.equals(player.getUUID()) && (station.active() || igniting)) {
            player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.busy"));
            return;
        }
        workBudgeted();
        var held = player.getItemInHand(hand);
        if (lastTick < level.getGameTime()) {
            if (held.isEmpty() && !player.isShiftKeyDown() && !station.output(0).isEmpty()) {
                give(player, station.takeOutput(player, 0, 1));
                setChanged();
                return;
            }
            player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.environment_missing"));
            return;
        }
        var storedKg = held.get(RelicProperties.CONTENT_MASS.get());
        if (storedKg != null && storedKg >= 0 && storedKg <= WaterMass.MAX_KG) {
            held.set(RelicProperties.CONTENT_MASS, WaterMass.toKg(WaterMass.fromKg(storedKg)));
        }
        if (held.isEmpty() && player.isShiftKeyDown()) {
            if (face == Direction.DOWN) {
                if (lit || igniting || station.active()) {
                    station.cancel(player);
                    releaseHeat(heat.resetWater());
                    igniting = false;
                    frictionSeconds = 0;
                    setLit(false);
                } else if (residueMg > 0) {
                    residueMg = 0;
                    player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.residue_disposed"));
                }
            } else if (station.active() || igniting) {
                station.cancel(player);
                releaseHeat(heat.resetWater());
                igniting = false;
                frictionSeconds = 0;
            } else if (face != Direction.UP) {
                give(player, station.input(0));
                station.setInput(player, 0, ItemStack.EMPTY);
                give(player, fuel);
                fuel = ItemStack.EMPTY;
                give(player, tinder);
                tinder = ItemStack.EMPTY;
                give(player, station.takeOutput(player, 0, 1));
            }
        } else if (residueMg > 0 && player.isShiftKeyDown() && held.is(PrimitiveContent.item("ceramic_pot"))
                && held.getCount() == 1) {
            long moved = SolarStillEntity.withdrawResidue(held, residueMg);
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
                releaseHeat(heat.resetWater());
            }
            player.sendSystemMessage(result.message());
        } else if (held.is(PrimitiveContent.item("fire_drill")) && hand == InteractionHand.MAIN_HAND && !lit) {
            var environment = EnvironmentQuery.sample(player.serverLevel(), worldPosition, level.getGameTime(), level.getGameTime());
            if (!tinder.isEmpty() && dry(tinder) && dry(held) && PrimitiveToolItem.usable(held)
                    && (!fuel.isEmpty() || heat.fuelJoules() > 0)
                    && environment.filter(e -> e.covered() && e.ventilated()).isPresent()) {
                igniting = true;
                ignitionTool = held.copy();
                resume(player, false);
            } else {
                player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.fire_requirements"));
            }
        } else if (!held.isEmpty() && !igniting) {
            if (held.is(PrimitiveContent.item("tinder"))) {
                tinder = insert(player, held, tinder);
            } else if (fuelData(held).isPresent()) {
                if (dry(held)) fuel = insert(player, held, fuel);
                else player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.fire_requirements"));
            } else if (!station.active() && held.is(PrimitiveContent.item("ceramic_pot"))
                    && held.getOrDefault(RelicProperties.CONTENT_MASS.get(), 0.0) == 0
                    && !Boolean.TRUE.equals(held.get(NatureProperties.CONCENTRATED_RESIDUE.get()))
                    && station.input(0).isEmpty()) {
                station.setInput(player, 0, held.split(1));
            }
        } else if (held.isEmpty()) {
            if (!station.output(0).isEmpty()) {
                give(player, station.takeOutput(player, 0, 1));
            } else if (residueMg > 0) {
                player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.residue_blocking"));
            } else {
                long now = level.getGameTime();
                var environment = EnvironmentQuery.sample((ServerLevel) level, worldPosition, now, now);
                boolean continuing = station.active();
                if (continuing) {
                    resume(player, true);
                } else if (suitable(environment) && station.start(player, RECIPE, FACILITY, environment)) {
                    releaseHeat(heat.resetWater());
                    resume(player, false);
                } else {
                    player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.distill_requirements"));
                    if (lit) resume(player, false);
                }
            }
        }
        describe(player);
        setChanged();
    }

    public void work() { work(System.nanoTime() + 300_000); }

    void scheduledWork() { workBudgeted(); }

    private void workBudgeted() {
        if (!(level instanceof ServerLevel server)) return;
        long start = System.nanoTime();
        long remaining = EnvironmentBudget.remaining(server);
        if (remaining <= 0) {
            level.scheduleTick(worldPosition, getBlockState().getBlock(), 1);
            return;
        }
        try {
            work(start + Math.min(300_000, remaining));
        } finally {
            EnvironmentBudget.charge(server, System.nanoTime() - start);
        }
    }

    private void work(long deadline) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        retainEnvironment(serverLevel);
        if (worker == null) {
            boolean complete = false;
            for (int count = 0; count < 128; count++) {
                long before = lastTick;
                complete = coolTo(serverLevel, level.getGameTime());
                if (complete || before == lastTick || System.nanoTime() >= deadline) break;
            }
            if (!complete) level.scheduleTick(worldPosition, getBlockState().getBlock(), 1);
            return;
        }
        var entity = serverLevel.getPlayerByUUID(worker);
        if (!(entity instanceof ServerPlayer serverPlayer) || !entity.isAlive()) {
            worker = null;
            work(deadline);
            return;
        }
        long now = level.getGameTime();
        long from = workTick;
        if (workTarget < 0) workTarget = now;
        var request = coolTo(serverLevel, from) ? EnvironmentQuery.queryFirst(serverLevel, worldPosition, from, workTarget) : null;
        var environment = request == null ? Optional.<List<EnvironmentSample>>empty() : request.values();
        if (environment.isEmpty()) {
            serverPlayer.sendSystemMessage(Component.translatable(request == null
                    ? "primitive.ashen_frontier.environment_missing"
                    : request.reason().orElse("primitive.ashen_frontier.environment_missing")));
            level.scheduleTick(worldPosition, getBlockState().getBlock(), 20);
            setChanged();
            return;
        }
        var sample = environment.get().getFirst();
        workInterval(serverLevel, serverPlayer, sample);
        workTick = sample.endTick();
        if (workTick == workTarget) workTarget = -1;
        if (station.active() || igniting || lit) {
            level.scheduleTick(worldPosition, getBlockState().getBlock(), workTick < now ? 1 : 20);
        } else {
            worker = null;
        }
        setChanged();
    }

    private void workInterval(ServerLevel serverLevel, ServerPlayer serverPlayer, EnvironmentSample sample) {
        long from = sample.startTick();
        long now = sample.endTick();
        double seconds = GameTime.realSeconds(now - from);
        double gameSeconds = GameTime.gameSeconds(Math.max(0, now - from), sample.ticksPerDay());
        var environment = Optional.of(sample);
        boolean newlyLit = false;
        if (igniting) {
            var held = serverPlayer.getMainHandItem();
            if (serverPlayer.distanceToSqr(worldPosition.getCenter()) > 16 || !suitable(environment)
                    || !ItemStack.isSameItemSameComponents(held, ignitionTool) || !dry(held)
                    || !dry(tinder) || tinder.isEmpty()) {
                igniting = false;
            } else {
                frictionSeconds += seconds;
                if (frictionSeconds >= 30) {
                    tinder.shrink(1);
                    var wear = held.get(ItemProperties.WEAR);
                    held.set(ItemProperties.WEAR, ItemProperties.Wear.of(
                            wear.value() + ToolWearEvent.committed(serverPlayer, 1),
                            wear.maximum()));
                    frictionSeconds = 0;
                    igniting = false;
                    setLit(true);
                    newlyLit = true;
                    ResearchManager.report(serverPlayer, AshenFrontierCore.id("primitive_event"), "friction_ignition");
                }
            }
        }
        boolean envSuitable = suitable(environment);
        boolean fuelConsumed = false;
        while (!newlyLit && lit && envSuitable && heat.fuelJoules() < FuelStillHeat.FUEL_POWER_W * seconds && !fuel.isEmpty()) {
            var properties = fuelData(fuel);
            if (properties.isEmpty() || heat.fuelJoules() > 0
                    && heat.heatingValueJKg() != properties.get().heatingValueJKg().orElseThrow()) break;
            fuelProfile = properties.get().profile();
            heat.addFuel(MaterialData.get(fuel.getItem()).orElseThrow().massKg(),
                    properties.get().heatingValueJKg().orElseThrow());
            fuel.shrink(1);
            fuelConsumed = true;
        }
        if (fuelConsumed) {
            LogisticsEndpoint.Registry.notifyChanged(serverLevel, worldPosition);
        }
        var step = heat.advance(newlyLit ? 0 : seconds, gameSeconds, sample.temperatureK(), sample.pressurePa(),
                !newlyLit && lit && envSuitable, station.active() && envSuitable);
        lastTick = now;
        if (lit && heat.fuelJoules() == 0 && fuel.isEmpty()) setLit(false);

        double extraReleasedJ = 0.0;
        if (station.active()) {
            if (envSuitable && step.activeSeconds() > 0) {
                var procTemp = Double.isFinite(step.temperatureK()) ? OptionalDouble.of(step.temperatureK()) : OptionalDouble.empty();
                station.advanceInterval(serverPlayer, FACILITY, sample, step.vaporJoulesAdded(), procTemp, step.activeSeconds());
                if (!station.active()) {
                    extraReleasedJ = heat.resetWater();
                } else if (station.finish(serverPlayer, FACILITY, environment, procTemp)) {
                    residueMg += FuelStillHeat.RESIDUE_MG;
                    heat.completeWater();
                    LogisticsEndpoint.Registry.notifyChanged(serverLevel, worldPosition);
                    serverPlayer.sendSystemMessage(Component.translatable("primitive.ashen_frontier.distill_finished"));
                }
            } else {
                station.advanceInterval(serverPlayer, FACILITY, sample, 0, OptionalDouble.empty(), 0);
                if (!station.active()) extraReleasedJ = heat.resetWater();
            }
        }
        double totalRetained = step.retainedJoules() + extraReleasedJ;
        if (fuelProfile != null && (step.chemicalJoules() > 0 || totalRetained != 0)) {
            long sequence = nextSequence();
            NeoForge.EVENT_BUS.post(new CombustionEvent(serverLevel, reference(), from, now, fuelProfile,
                    step.burnedKg(), step.chemicalJoules(), totalRetained, sourceId, sequence));
        }
        commitEnvironment(serverLevel, now);
    }

    private boolean coolTo(ServerLevel serverLevel, long now) {
        retainEnvironment(serverLevel);
        if (handoffTick >= 0 && lastTick >= handoffTick) handoff(serverLevel);
        if (lastTick < 0 || !Double.isFinite(heat.temperatureK())) {
            if (handoffTick >= 0) {
                lastTick = Math.min(now, handoffTick);
                if (lastTick >= handoffTick) handoff(serverLevel);
            }
            lastTick = now;
            commitEnvironment(serverLevel, lastTick);
            setChanged();
            return true;
        }
        if (now <= lastTick) return true;
        long end = handoffTick >= 0 ? Math.min(now, handoffTick) : now;
        if (coolingTarget < 0) coolingTarget = Math.min(end, lastTick + 600);
        var environment = EnvironmentQuery.queryFirst(serverLevel, reference(), lastTick, coolingTarget).values();
        if (environment.isEmpty()) return false;
        var sample = environment.get().getFirst();
        double gameSeconds = GameTime.gameSeconds(sample.endTick() - sample.startTick(), sample.ticksPerDay());
        double retained = heat.cool(gameSeconds, sample.temperatureK());
        if (fuelProfile != null && retained != 0) {
            NeoForge.EVENT_BUS.post(new CombustionEvent(serverLevel, reference(), sample.startTick(), sample.endTick(),
                    fuelProfile, 0, 0, retained, sourceId, nextSequence()));
        }
        lastTick = sample.endTick();
        commitEnvironment(serverLevel, lastTick);
        coolingTarget = -1;
        if (handoffTick >= 0 && lastTick >= handoffTick) handoff(serverLevel);
        setChanged();
        return lastTick >= now;
    }

    boolean settleDiscarded(ServerLevel server, long until) {
        if (!coolTo(server, until)) return false;
        var environment = EnvironmentQuery.sample(server, reference(), until, until);
        if (environment.isEmpty()) return false;
        double retained = heat.resetWater();
        if (retained != 0 && fuelProfile != null) {
            NeoForge.EVENT_BUS.post(new CombustionEvent(server, reference(), until, until, fuelProfile,
                    0, 0, retained, sourceId, nextSequence()));
        }
        EnvironmentRetention.request(server, sourceId, leaseGeneration,
                reference().above(), leaseFrom, until, notificationSequence,
                EnvironmentRetention.Action.END);
        commitEnvironment(server, until);
        if (handoffTick >= 0) {
            EnvironmentRetention.request(server, sourceId, leaseGeneration + 1,
                    worldPosition.above(), handoffTick, until, notificationSequence,
                    EnvironmentRetention.Action.END);
            EnvironmentRetention.request(server, sourceId, leaseGeneration + 1,
                    worldPosition.above(), handoffTick, until, notificationSequence,
                    EnvironmentRetention.Action.COMMIT);
            EnvironmentRetention.request(server, sourceId, leaseGeneration + 1,
                    worldPosition.above(), handoffTick, until, notificationSequence,
                    EnvironmentRetention.Action.RELEASE);
            handoffTick = -1;
        }
        discardClosed = true;
        setChanged();
        return EnvironmentRetention.request(server, sourceId, leaseGeneration,
                reference().above(), leaseFrom, until, notificationSequence,
                EnvironmentRetention.Action.RELEASE).orElse(false);
    }

    static boolean sourceInUse(ServerLevel level, UUID id) {
        var sources = SOURCES.get(level.getServer());
        var reference = sources == null ? null : sources.get(id);
        var entity = reference == null ? null : reference.get();
        return entity != null && !entity.isRemoved();
    }

    private BlockPos reference() { return heatReference == null ? worldPosition : heatReference; }

    private void claimSource() {
        if (level == null || level.isClientSide || !level.getServer().isSameThread()) return;
        var sources = SOURCES.computeIfAbsent(level.getServer(), key -> new HashMap<>());
        var ref = sources.get(sourceId);
        var other = ref == null ? null : ref.get();
        long received = CombustionSourceQuery.lastSequence((ServerLevel) level, sourceId);
        if (received > notificationSequence || other != null && other != this && !other.isRemoved() && sourceId.equals(other.sourceId)) {
            sourceId = UUID.randomUUID();
            notificationSequence = 0;
            leaseGeneration = 0;
            handoffTick = -1;
            coolingTarget = -1;
            heatReference = worldPosition.immutable();
            lastTick = level.getGameTime();
            setChanged();
        }
        sources.put(sourceId, new WeakReference<>(this));
    }

    private void releaseSource() {
        if (level != null && !level.isClientSide && level.getServer().isSameThread()) {
            var sources = SOURCES.get(level.getServer());
            if (sources != null) {
                var ref = sources.get(sourceId);
                if (ref != null && ref.get() == this) sources.remove(sourceId);
            }
        }
    }

    @Override
    public void setRemoved() {
        releaseSource();
        super.setRemoved();
    }

    private long nextSequence() {
        claimSource();
        notificationSequence = Math.incrementExact(notificationSequence);
        setChanged();
        return notificationSequence;
    }

    private void releaseHeat(double retainedJ) {
        if (retainedJ != 0 && fuelProfile != null) {
            long now = level.getGameTime();
            NeoForge.EVENT_BUS.post(new CombustionEvent((ServerLevel) level, reference(), now, now,
                    fuelProfile, 0, 0, retainedJ, sourceId, nextSequence()));
        }
    }

    private void retainEnvironment(ServerLevel server) {
        long now = server.getGameTime();
        if (leaseGeneration == 0) {
            leaseGeneration = 1;
            leaseFrom = now;
            heatReference = worldPosition.immutable();
            setChanged();
        }
        var accepted = EnvironmentRetention.request(server, sourceId, leaseGeneration,
                reference().above(), leaseFrom, now, notificationSequence,
                EnvironmentRetention.Action.RETAIN);
        if (accepted.isPresent() && !accepted.get()) {
            releaseSource();
            sourceId = UUID.randomUUID();
            notificationSequence = 0;
            leaseGeneration = 1;
            leaseFrom = now;
            heatReference = worldPosition.immutable();
            lastTick = now;
            discardClosed = false;
            handoffTick = -1;
            coolingTarget = -1;
            claimSource();
            setChanged();
            EnvironmentRetention.request(server, sourceId, leaseGeneration,
                    reference().above(), leaseFrom, now, 0,
                    EnvironmentRetention.Action.RETAIN);
        }
        if (!reference().equals(worldPosition) && handoffTick < 0) {
            handoffTick = now;
            setChanged();
            EnvironmentRetention.request(server, sourceId, leaseGeneration + 1,
                    worldPosition.above(), handoffTick, now, notificationSequence,
                    EnvironmentRetention.Action.RETAIN);
        }
    }

    private void commitEnvironment(ServerLevel server, long through) {
        EnvironmentRetention.request(server, sourceId, leaseGeneration,
                reference().above(), leaseFrom, through, notificationSequence,
                EnvironmentRetention.Action.COMMIT);
    }

    private void handoff(ServerLevel server) {
        EnvironmentRetention.request(server, sourceId, leaseGeneration,
                reference().above(), leaseFrom, handoffTick, notificationSequence,
                EnvironmentRetention.Action.END);
        commitEnvironment(server, handoffTick);
        EnvironmentRetention.request(server, sourceId, leaseGeneration,
                reference().above(), leaseFrom, handoffTick, notificationSequence,
                EnvironmentRetention.Action.RELEASE);
        leaseGeneration++;
        leaseFrom = handoffTick;
        heatReference = worldPosition.immutable();
        handoffTick = -1;
        setChanged();
    }

    private void resume(ServerPlayer player, boolean continuing) {
        if (!continuing || worker == null || !worker.equals(player.getUUID())) {
            worker = player.getUUID();
            workTick = level.getGameTime();
            workTarget = -1;
            station.advance(player, FACILITY, Optional.empty(), 0, OptionalDouble.empty(), 0);
        }
        level.scheduleTick(worldPosition, getBlockState().getBlock(), 20);
    }

    private static boolean suitable(Optional<EnvironmentSample> environment) {
        return environment.filter(e -> e.covered() && e.ventilated() && e.temperatureK() > 273.15).isPresent();
    }

    private static Optional<FuelData> fuelData(ItemStack stack) {
        return Optional.ofNullable(stack.getItem().builtInRegistryHolder().getData(FuelData.ITEM))
                .filter(f -> f.profile().equals(AshenFrontierCore.id("dry_wood")))
                .filter(f -> f.heatingValueJKg().filter(v -> Double.isFinite(v) && v > 0).isPresent())
                .filter(f -> MaterialData.get(stack.getItem()).filter(m -> m.massKg() > 0).isPresent());
    }

    private static ItemStack insert(ServerPlayer player, ItemStack held, ItemStack stored) {
        if (!stored.isEmpty() && !ItemStack.isSameItemSameComponents(held, stored)) return stored;
        int moved = Math.min(player.isShiftKeyDown() ? held.getCount() : 1, held.getMaxStackSize() - stored.getCount());
        if (moved <= 0) return stored;
        if (stored.isEmpty()) stored = held.copyWithCount(moved);
        else stored.grow(moved);
        if (!player.isCreative()) held.shrink(moved);
        return stored;
    }

    private void setLit(boolean value) {
        lit = value;
        if (level != null && getBlockState().getValue(BlockStateProperties.LIT) != value) {
            level.setBlock(worldPosition, getBlockState().setValue(BlockStateProperties.LIT, value), 3);
        }
    }

    private void describe(ServerPlayer player) {
        var water = station.water().contents();
        player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.still_status",
                water.massKg(),
                water.quality().<Component>map(q -> Component.translatable("fluid_type." + q.getNamespace() + "." + q.getPath()))
                        .orElseGet(() -> Component.literal("-")),
                WaterMass.toKg(residueMg)));
        player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.fuel_still_progress",
                String.format(Locale.ROOT, "%.2f", heat.vaporJoules() / 1_000_000.0)));
        player.sendSystemMessage(Component.translatable(igniting ? "primitive.ashen_frontier.igniting"
                : lit ? "primitive.ashen_frontier.lit" : "primitive.ashen_frontier.ready"));
        level.getRecipeManager().byKey(RECIPE).ifPresent(h -> {
            if (h.value() instanceof CommonRecipe recipe)
                recipe.serverDisplayLines(player).forEach(player::sendSystemMessage);
        });
    }

    private static void give(ServerPlayer player, ItemStack stack) {
        if (!stack.isEmpty() && !player.getInventory().add(stack)) player.drop(stack, false);
    }

    @Override
    public ItemStack insert(ServerLevel level, Direction side, ItemStack stack, boolean simulate) {
        if (stack.isEmpty()) return stack.copy();
        InsertSlot target = LogisticsEndpoint.stationInsertSlot(true, side);
        if (target == InsertSlot.FUEL) {
            if (!dry(stack) || fuelData(stack).isEmpty()) return stack.copy();
            if (!fuel.isEmpty() && !ItemStack.isSameItemSameComponents(fuel, stack)) return stack.copy();
            int space = (fuel.isEmpty() ? stack.getMaxStackSize() : fuel.getMaxStackSize()) - fuel.getCount();
            if (space <= 0) return stack.copy();
            int accept = Math.min(space, stack.getCount());
            if (!simulate) {
                if (fuel.isEmpty()) fuel = stack.copyWithCount(accept);
                else fuel.grow(accept);
                setChanged();
                LogisticsEndpoint.Registry.notifyChanged(level, worldPosition);
            }
            return accept >= stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - accept);
        }
        if (target == InsertSlot.INPUT) {
            if (station.active() || !station.input(0).isEmpty()) return stack.copy();
            if (!stack.is(PrimitiveContent.item("ceramic_pot"))
                    || stack.getOrDefault(RelicProperties.CONTENT_MASS.get(), 0.0) != 0
                    || Boolean.TRUE.equals(stack.get(NatureProperties.CONCENTRATED_RESIDUE.get()))) {
                return stack.copy();
            }
            if (!simulate) {
                station.setInput(level, 0, stack.copyWithCount(1));
                setChanged();
                LogisticsEndpoint.Registry.notifyChanged(level, worldPosition);
            }
            return stack.getCount() > 1 ? stack.copyWithCount(stack.getCount() - 1) : ItemStack.EMPTY;
        }
        return stack.copy();
    }

    @Override
    public ItemStack extract(ServerLevel level, Direction side, int maxCount, boolean simulate) {
        if (maxCount <= 0 || !LogisticsEndpoint.stationAllowsExtract(side)) return ItemStack.EMPTY;
        ItemStack out = station.output(0);
        if (out.isEmpty()) return ItemStack.EMPTY;
        int take = Math.min(maxCount, out.getCount());
        if (simulate) return out.copyWithCount(take);
        ItemStack extracted = station.takeOutput(level, 0, take);
        if (!extracted.isEmpty()) {
            setChanged();
            LogisticsEndpoint.Registry.notifyChanged(level, worldPosition);
        }
        return extracted;
    }

    public void dropStored() {
        if (level.isClientSide) return;
        coolTo((ServerLevel) level, level.getGameTime());
        var stack = new ItemStack(getBlockState().getBlock());
        saveToItem(stack, level.registryAccess());
        Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, stack);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) {
            setLit(lit);
            if (restored) {
                claimSource();
                retainEnvironment((ServerLevel) level);
            }
            level.scheduleTick(worldPosition, getBlockState().getBlock(), 20);
        }
    }

    void placed() {
        if (level instanceof ServerLevel server) {
            claimSource();
            retainEnvironment(server);
            setLit(lit);
            level.scheduleTick(worldPosition, getBlockState().getBlock(), 20);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        var ops = RegistryOps.create(NbtOps.INSTANCE, registries);
        tag.putUUID("source_id", sourceId);
        tag.putLong("notification_sequence", notificationSequence);
        tag.put("processing", station.save(registries));
        tag.putLong("residue_mg", residueMg);
        tag.put("fuel", ItemStack.OPTIONAL_CODEC.encodeStart(ops, fuel).getOrThrow());
        tag.put("tinder", ItemStack.OPTIONAL_CODEC.encodeStart(ops, tinder).getOrThrow());
        tag.putDouble("fuel_j", heat.fuelJoules());
        tag.putDouble("heating_value", heat.heatingValueJKg());
        if (Double.isFinite(heat.temperatureK())) tag.putDouble("water_temperature_k", heat.temperatureK());
        tag.putDouble("vapor_j", heat.vaporJoules());
        tag.putDouble("sensible_j", heat.sensibleJoules());
        if (fuelProfile != null) tag.putString("fuel_profile", fuelProfile.toString());
        tag.putBoolean("lit", lit);
        tag.putDouble("friction_seconds", frictionSeconds);
        tag.putLong("last_tick", lastTick);
        tag.putLong("cooling_target", coolingTarget);
        tag.putLong("lease_generation", leaseGeneration);
        tag.putLong("lease_from", leaseFrom);
        tag.putBoolean("discard_closed", discardClosed);
        tag.putBoolean("fuel_still", true);
        tag.putLong("station_position", worldPosition.asLong());
        tag.putLong("heat_reference", reference().asLong());
        tag.putLong("handoff_tick", handoffTick);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        releaseSource();
        super.loadAdditional(tag, registries);
        var ops = RegistryOps.create(NbtOps.INSTANCE, registries);
        if (tag.contains("processing")) {
            restored = true;
            if (!tag.hasUUID("source_id") || !tag.contains("notification_sequence") || tag.getLong("notification_sequence") < 0) {
                throw new IllegalArgumentException("燃料蒸留器の通知識別情報が不正です");
            }
            sourceId = tag.getUUID("source_id");
            notificationSequence = tag.getLong("notification_sequence");
            station = ProcessingStation.load(tag.getCompound("processing"), registries);
        }
        residueMg = tag.getLong("residue_mg");
        fuel = ItemStack.OPTIONAL_CODEC.parse(ops, tag.get("fuel")).getOrThrow();
        tinder = ItemStack.OPTIONAL_CODEC.parse(ops, tag.get("tinder")).getOrThrow();
        heat.restore(tag.getDouble("fuel_j"), tag.getDouble("heating_value"),
                tag.contains("water_temperature_k") ? tag.getDouble("water_temperature_k") : Double.NaN,
                tag.getDouble("vapor_j"), tag.getDouble("sensible_j"));
        fuelProfile = tag.contains("fuel_profile") ? ResourceLocation.parse(tag.getString("fuel_profile")) : null;
        lit = tag.getBoolean("lit");
        frictionSeconds = tag.getDouble("friction_seconds");
        lastTick = tag.getLong("last_tick");
        discardClosed = tag.getBoolean("discard_closed");
        coolingTarget = tag.contains("cooling_target") ? tag.getLong("cooling_target") : -1;
        leaseGeneration = tag.getLong("lease_generation");
        leaseFrom = tag.getLong("lease_from");
        heatReference = tag.contains("heat_reference") ? BlockPos.of(tag.getLong("heat_reference")) : worldPosition.immutable();
        handoffTick = tag.contains("handoff_tick") ? tag.getLong("handoff_tick") : -1;
        workTarget = -1;
        if (level != null && !level.isClientSide) setLit(lit);
        worker = null;
        igniting = false;
        claimSource();
    }
}
