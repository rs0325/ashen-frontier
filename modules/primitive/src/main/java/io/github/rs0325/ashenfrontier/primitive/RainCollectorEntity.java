package io.github.rs0325.ashenfrontier.primitive;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentRetention;
import io.github.rs0325.ashenfrontier.core.recipe.WaterMass;
import io.github.rs0325.ashenfrontier.core.recipe.WaterTank;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.water.WaterTankOwner;
import io.github.rs0325.ashenfrontier.core.water.WaterTransfers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Optional;
import java.util.UUID;

/** 雨水回収器の状態。1 m²×降水mm×0.7、通常raw/汚染雨contaminated、凍結・遮蔽・未ロード時は停止する。 */
public final class RainCollectorEntity extends BlockEntity implements WaterTankOwner {
    private WaterTank waterTank = new WaterTank(RainCollectorPhysics.TANK_CAPACITY_KG);
    private boolean active;
    private long lastTick;
    private String lastStopReason = "";
    private UUID environmentOwner = UUID.randomUUID();
    private long environmentGeneration;
    private long environmentFrom;
    private boolean environmentActive;

    public RainCollectorEntity(BlockPos pos, BlockState state) { super(PrimitiveContent.RAIN_COLLECTOR_ENTITY.get(), pos, state); }

    @Override
    public WaterTank waterTank() { return waterTank; }

    boolean active() { return active; }
    String lastStopReason() { return lastStopReason; }

    public void interact(ServerPlayer player, InteractionHand hand) {
        work();
        var held = player.getItemInHand(hand);
        var storedKg = held.get(RelicProperties.CONTENT_MASS.get());
        if (storedKg != null && storedKg >= 0 && storedKg <= WaterMass.MAX_KG) {
            held.set(RelicProperties.CONTENT_MASS, WaterMass.toKg(WaterMass.fromKg(storedKg)));
        }
        if (held.has(RelicProperties.CONTENT_MASS.get())) {
            var result = WaterTransfers.tankToContainer(player, hand, this, player.isShiftKeyDown() ? 4 : 1);
            player.sendSystemMessage(result.message());
            describe(player);
            setChanged();
            return;
        }
        if (held.isEmpty() && player.isShiftKeyDown()) {
            active = false;
            releaseEnvironment();
            player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.rain_stopped"));
            setChanged();
            return;
        }
        if (held.isEmpty()) {
            if (!ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/water_supply"))) {
                player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.research_required"));
                return;
            }
            long now = level.getGameTime();
            if (!active) {
                active = true;
                lastTick = now;
                retainEnvironment(now);
                level.scheduleTick(worldPosition, getBlockState().getBlock(), 200);
            }
            describe(player);
            setChanged();
        }
    }

    public void work() {
        if (!(level instanceof ServerLevel server) || !active) return;
        long now = server.getGameTime();
        if (now < lastTick) {
            lastTick = now;
            return;
        }
        if (now == lastTick) {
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
            if (sample.covered()) {
                lastStopReason = "primitive.ashen_frontier.rain_covered";
                continue;
            }
            if (sample.temperatureK() <= 273.15) {
                lastStopReason = "primitive.ashen_frontier.frozen";
                continue;
            }
            if (sample.precipitationKgM2() == 0) {
                lastStopReason = "primitive.ashen_frontier.no_rain";
                continue;
            }
            long collectedMg = RainCollectorPhysics.collectedMg(sample.precipitationKgM2(), sample.temperatureK(), true);
            if (collectedMg <= 0) continue;
            var qualityOpt = sample.rainQuality();
            if (qualityOpt.isEmpty() || !RainCollectorPhysics.validRainQuality(qualityOpt.get().getNamespace(), qualityOpt.get().getPath())) {
                lastStopReason = "primitive.ashen_frontier.quality_mismatch";
                continue;
            }
            var quality = qualityOpt.get();
            var contents = waterTank.contents();
            if (WaterMass.fromKg(contents.massKg()) >= WaterMass.fromKg(contents.capacityKg())) {
                lastStopReason = "primitive.ashen_frontier.tank_full";
                continue;
            }
            if (contents.massKg() > 0 && !contents.quality().orElseThrow().equals(quality)) {
                lastStopReason = "primitive.ashen_frontier.quality_mismatch";
                continue;
            }
            waterTank.fill(server, quality, WaterMass.toKg(collectedMg));
            lastStopReason = "";
        }
        lastTick = now;
        if (environmentActive) environment(EnvironmentRetention.Action.COMMIT, lastTick);
        if (WaterMass.fromKg(waterTank.contents().massKg()) >= WaterMass.fromKg(waterTank.contents().capacityKg())) {
            active = false;
            lastStopReason = "primitive.ashen_frontier.tank_full";
            releaseEnvironment();
        } else {
            level.scheduleTick(worldPosition, getBlockState().getBlock(), 200);
        }
        setChanged();
    }

    private void describe(ServerPlayer player) {
        var water = waterTank.contents();
        player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.rain_status",
                water.massKg(),
                water.quality().<Component>map(q -> Component.translatable("fluid_type." + q.getNamespace() + "." + q.getPath()))
                        .orElseGet(() -> Component.literal("-")),
                Component.translatable(active ? "primitive.ashen_frontier.active" : "primitive.ashen_frontier.ready")));
        if (!lastStopReason.isEmpty()) player.sendSystemMessage(Component.translatable(lastStopReason));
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
        if (level instanceof ServerLevel) {
            releaseEnvironment();
            active = false;
        }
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
        tag.put("water", WaterTank.Contents.CODEC.encodeStart(NbtOps.INSTANCE, waterTank.contents()).getOrThrow());
        tag.putUUID("environment_owner", environmentOwner);
        tag.putLong("environment_generation", environmentGeneration);
        tag.putLong("environment_from", environmentFrom);
        tag.putBoolean("environment_active", environmentActive);
        tag.putLong("environment_tick", lastTick);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("water")) {
            waterTank = new WaterTank(WaterTank.Contents.CODEC.parse(NbtOps.INSTANCE, tag.get("water")).getOrThrow());
        }
        active = false;
        if (tag.hasUUID("environment_owner")) environmentOwner = tag.getUUID("environment_owner");
        environmentGeneration = tag.getLong("environment_generation");
        environmentFrom = tag.getLong("environment_from");
        environmentActive = tag.getBoolean("environment_active");
        lastTick = tag.getLong("environment_tick");
    }
}
