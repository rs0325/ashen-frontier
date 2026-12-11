package io.github.rs0325.ashenfrontier.primitive;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.RelicEquipmentEntity;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentQuery;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentRetention;
import io.github.rs0325.ashenfrontier.core.recipe.WaterMass;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.time.GameTime;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceAccessProvider;
import io.github.rs0325.ashenfrontier.core.water.WaterSourceKey;
import io.github.rs0325.ashenfrontier.core.water.WaterSources;
import io.github.rs0325.ashenfrontier.core.water.WaterTankOwner;
import io.github.rs0325.ashenfrontier.core.water.WaterTransfers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * 木製手動ポンプおよび修復済み遺物ポンプ（damaged_hand_pump）の共通揚水処理。
 * 10実秒で最大1 kgをWaterTransfers.sourceToTankで原子的に移送する。
 * 稼働中はEnvironmentRetentionを保持し、未計算の環境応答では再試行する。
 */
final class HandPumpLogic {
    private static final Map<BlockEntity, Session> SESSIONS = new WeakHashMap<>();

    static final class Session {
        UUID worker;
        long lastTick;
        double pumpingSeconds;
        UUID environmentOwner = UUID.randomUUID();
        long environmentGeneration;
        long environmentFrom;
        boolean environmentActive;
    }

    record Intake(BlockPos pos, WaterSourceKey.Kind kind, double headY, WaterTransfers.Snapshot snapshot) {}

    private HandPumpLogic() {}

    static Session session(BlockEntity owner) {
        return SESSIONS.computeIfAbsent(owner, ignored -> new Session());
    }

    static void clearSession(BlockEntity owner) {
        Session removed = SESSIONS.remove(owner);
        if (removed != null && owner.getLevel() instanceof ServerLevel server) {
            releaseEnvironment(server, owner.getBlockPos(), removed);
        }
    }

    /** ポンプ直下を鉛直に走査し、到達可能な表流水または帯水層を解決する。 */
    static Optional<Intake> resolveIntake(ServerLevel level, BlockPos pumpPos) {
        var provider = WaterSources.accessProvider(level);
        if (provider.isEmpty()) return Optional.empty();
        for (int depth = 1; depth <= HandPumpPhysics.MAX_WELL_SCAN_DEPTH; depth++) {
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

    static void interact(BlockEntity owner, ServerPlayer player, InteractionHand hand) {
        if (!(owner instanceof WaterTankOwner tankOwner) || !(owner.getLevel() instanceof ServerLevel server)) return;
        Session session = session(owner);
        if (session.worker != null && !session.worker.equals(player.getUUID())) {
            player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.busy"));
            return;
        }
        work(owner);
        var held = player.getItemInHand(hand);
        var storedKg = held.get(RelicProperties.CONTENT_MASS.get());
        if (storedKg != null && storedKg >= 0 && storedKg <= WaterMass.MAX_KG) {
            held.set(RelicProperties.CONTENT_MASS, WaterMass.toKg(WaterMass.fromKg(storedKg)));
        }
        if (held.has(RelicProperties.CONTENT_MASS.get())) {
            var result = WaterTransfers.tankToContainer(player, hand, owner, player.isShiftKeyDown() ? 4 : 1);
            player.sendSystemMessage(result.message());
            describe(owner, tankOwner, session, player);
            return;
        }
        if (held.isEmpty() && player.isShiftKeyDown()) {
            session.worker = null;
            session.pumpingSeconds = 0;
            releaseEnvironment(server, owner.getBlockPos(), session);
            saveProgress(owner, 0);
            player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.pump_cancelled"));
            owner.setChanged();
            return;
        }
        if (held.isEmpty()) {
            if (!ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/water_supply"))) {
                player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.research_required"));
                return;
            }
            long now = server.getGameTime();
            retainEnvironment(server, owner.getBlockPos(), session, now);
            var check = checkPumpable(server, owner.getBlockPos(), tankOwner, now);
            if (check.reason().isPresent() && !check.pending()) {
                session.worker = null;
                releaseEnvironment(server, owner.getBlockPos(), session);
                player.sendSystemMessage(Component.translatable(check.reason().get()));
                describe(owner, tankOwner, session, player);
                return;
            }
            if (check.pending()) {
                player.sendSystemMessage(Component.translatable(check.reason().orElseThrow()));
            }
            session.worker = player.getUUID();
            session.lastTick = now;
            session.pumpingSeconds = loadProgress(owner);
            server.scheduleTick(owner.getBlockPos(), owner.getBlockState().getBlock(), 20);
            describe(owner, tankOwner, session, player);
            owner.setChanged();
        }
    }

    static void work(BlockEntity owner) {
        if (!(owner instanceof WaterTankOwner tankOwner) || !(owner.getLevel() instanceof ServerLevel server)) return;
        Session session = session(owner);
        if (session.worker == null) return;
        var entity = server.getPlayerByUUID(session.worker);
        if (!(entity instanceof ServerPlayer player) || !player.isAlive()
                || player.distanceToSqr(owner.getBlockPos().getCenter()) > 16) {
            stop(server, owner, session);
            return;
        }
        long now = server.getGameTime();
        if (now < session.lastTick) {
            session.lastTick = now;
            return;
        }
        if (now > session.lastTick) {
            var request = EnvironmentQuery.query(server, owner.getBlockPos(), session.lastTick, now);
            if (request.values().isEmpty()) {
                if (request.reason().isPresent()) {
                    // 本番EnvironmentProviderの未計算・再生待ち：保持を維持して再試行する
                    server.scheduleTick(owner.getBlockPos(), owner.getBlockState().getBlock(), 20);
                    return;
                }
                stop(server, owner, session);
                player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.environment_missing"));
                return;
            }
            var intake = resolveIntake(server, owner.getBlockPos());
            if (intake.isEmpty() || intake.get().snapshot().status() == WaterTransfers.Status.DEPLETED) {
                stop(server, owner, session);
                player.sendSystemMessage(Component.translatable(
                        intake.isEmpty() ? "primitive.ashen_frontier.pump_no_source" : "primitive.ashen_frontier.pump_depleted"));
                return;
            }
            for (var sample : request.values().get()) {
                if (HandPumpPhysics.isFrozen(sample.temperatureK())) {
                    session.lastTick = sample.startTick();
                    stop(server, owner, session);
                    player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.frozen"));
                    return;
                }
                if (!HandPumpPhysics.canLift(owner.getBlockPos().getY(), intake.get().headY(), sample.pressurePa())) {
                    session.lastTick = sample.startTick();
                    stop(server, owner, session);
                    player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.pump_lift_too_high"));
                    return;
                }
                session.pumpingSeconds += GameTime.realSeconds(sample.endTick() - sample.startTick());
                session.lastTick = sample.endTick();
            }
            saveProgress(owner, session.pumpingSeconds);
            commitEnvironment(server, owner.getBlockPos(), session, session.lastTick);
        }
        if (session.pumpingSeconds >= HandPumpPhysics.PUMP_SECONDS) {
            var check = checkPumpable(server, owner.getBlockPos(), tankOwner, now);
            if (check.pending()) {
                server.scheduleTick(owner.getBlockPos(), owner.getBlockState().getBlock(), 20);
                return;
            }
            if (check.reason().isPresent()) {
                session.pumpingSeconds = 0;
                stop(server, owner, session);
                player.sendSystemMessage(Component.translatable(check.reason().get()));
                return;
            }
            var intake = resolveIntake(server, owner.getBlockPos()).orElseThrow();
            var result = WaterTransfers.sourceToTank(player, intake.pos(), intake.kind(),
                    InteractionHand.MAIN_HAND, owner, HandPumpPhysics.MAX_VOLUME_KG);
            session.pumpingSeconds = 0;
            stop(server, owner, session);
            player.sendSystemMessage(result.message());
            return;
        }
        server.scheduleTick(owner.getBlockPos(), owner.getBlockState().getBlock(), 20);
        owner.setChanged();
    }

    private static void stop(ServerLevel server, BlockEntity owner, Session session) {
        session.worker = null;
        saveProgress(owner, session.pumpingSeconds);
        releaseEnvironment(server, owner.getBlockPos(), session);
        owner.setChanged();
    }

    private record PumpCheck(Optional<String> reason, boolean pending) {}

    private static PumpCheck checkPumpable(ServerLevel server, BlockPos pumpPos, WaterTankOwner tankOwner, long now) {
        var request = EnvironmentQuery.query(server, pumpPos, now, now);
        if (request.values().isEmpty()) {
            if (request.reason().isPresent()) return new PumpCheck(request.reason(), true);
            return new PumpCheck(Optional.of("primitive.ashen_frontier.environment_missing"), false);
        }
        var sample = request.values().get().getFirst();
        if (HandPumpPhysics.isFrozen(sample.temperatureK())) return new PumpCheck(Optional.of("primitive.ashen_frontier.frozen"), false);
        var intake = resolveIntake(server, pumpPos);
        if (intake.isEmpty()) return new PumpCheck(Optional.of("primitive.ashen_frontier.pump_no_source"), false);
        if (intake.get().snapshot().status() == WaterTransfers.Status.DEPLETED) {
            return new PumpCheck(Optional.of("primitive.ashen_frontier.pump_depleted"), false);
        }
        if (!HandPumpPhysics.canLift(pumpPos.getY(), intake.get().headY(), sample.pressurePa())) {
            return new PumpCheck(Optional.of("primitive.ashen_frontier.pump_lift_too_high"), false);
        }
        var contents = tankOwner.waterTank().contents();
        if (WaterMass.fromKg(contents.massKg()) >= WaterMass.fromKg(contents.capacityKg())) {
            return new PumpCheck(Optional.of("primitive.ashen_frontier.tank_full"), false);
        }
        var sourceQuality = intake.get().snapshot().definition().orElseThrow().quality();
        if (contents.massKg() > 0 && !contents.quality().orElseThrow().equals(sourceQuality)) {
            return new PumpCheck(Optional.of("primitive.ashen_frontier.quality_mismatch"), false);
        }
        return new PumpCheck(Optional.empty(), false);
    }

    private static void retainEnvironment(ServerLevel server, BlockPos pos, Session session, long now) {
        if (session.environmentActive) return;
        session.environmentGeneration = Math.incrementExact(session.environmentGeneration);
        session.environmentFrom = now;
        session.lastTick = now;
        session.environmentActive = true;
        var accepted = EnvironmentRetention.request(server, session.environmentOwner,
                session.environmentGeneration, pos.above(), session.environmentFrom, now, 0,
                EnvironmentRetention.Action.RETAIN);
        if (accepted.isPresent() && !accepted.get()) {
            session.environmentOwner = UUID.randomUUID();
            session.environmentGeneration = 1;
            EnvironmentRetention.request(server, session.environmentOwner,
                    session.environmentGeneration, pos.above(), session.environmentFrom, now, 0,
                    EnvironmentRetention.Action.RETAIN);
        }
    }

    private static void commitEnvironment(ServerLevel server, BlockPos pos, Session session, long through) {
        if (!session.environmentActive) return;
        EnvironmentRetention.request(server, session.environmentOwner,
                session.environmentGeneration, pos.above(), session.environmentFrom, through, 0,
                EnvironmentRetention.Action.COMMIT);
    }

    private static void releaseEnvironment(ServerLevel server, BlockPos pos, Session session) {
        if (!session.environmentActive) return;
        EnvironmentRetention.request(server, session.environmentOwner,
                session.environmentGeneration, pos.above(), session.environmentFrom, session.lastTick, 0,
                EnvironmentRetention.Action.END);
        EnvironmentRetention.request(server, session.environmentOwner,
                session.environmentGeneration, pos.above(), session.environmentFrom, session.lastTick, 0,
                EnvironmentRetention.Action.COMMIT);
        EnvironmentRetention.request(server, session.environmentOwner,
                session.environmentGeneration, pos.above(), session.environmentFrom, session.lastTick, 0,
                EnvironmentRetention.Action.RELEASE);
        session.environmentActive = false;
    }

    private static void describe(BlockEntity owner, WaterTankOwner tankOwner, Session session, ServerPlayer player) {
        var water = tankOwner.waterTank().contents();
        double progress = session.worker != null ? session.pumpingSeconds : loadProgress(owner);
        player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.pump_status",
                water.massKg(),
                water.quality().<Component>map(q -> Component.translatable("fluid_type." + q.getNamespace() + "." + q.getPath()))
                        .orElseGet(() -> Component.literal("-")),
                String.format(Locale.ROOT, "%.1f", progress)));
    }

    private static double loadProgress(BlockEntity owner) {
        if (owner instanceof HandPumpEntity pump) return pump.pumpingSeconds();
        if (owner instanceof RelicEquipmentEntity relic) return relic.domainData().getDouble("pumping_seconds");
        return 0;
    }

    private static void saveProgress(BlockEntity owner, double seconds) {
        if (owner instanceof HandPumpEntity pump) pump.setPumpingSeconds(seconds);
        else if (owner instanceof RelicEquipmentEntity relic) relic.domainData().putDouble("pumping_seconds", seconds);
    }
}
