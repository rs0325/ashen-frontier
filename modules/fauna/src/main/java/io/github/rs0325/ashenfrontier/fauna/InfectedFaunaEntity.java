package io.github.rs0325.ashenfrontier.fauna;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.List;

/**
 * 序盤地域の感染動物2原型の共通基底エンティティ。
 * 発生点・地域ID・追跡解除と帰還・扉非破壊を共通化する。
 */
public abstract class InfectedFaunaEntity extends PathfinderMob {
    private static final double RETURN_ARRIVE_DISTANCE_SQ = 16.0; // 4m以内で帰還完了
    private static final int RETURN_TIMEOUT_TICKS = 600; // 30 REAL秒で封鎖時の無期限リパスを打ち切る
    private static final double DESPAWN_DISTANCE = 96.0;

    private BlockPos homePos;
    private int spawnRegionId;
    private boolean returningHome;
    private int returningTicks;
    private int ticksWithoutLos;
    private int targetScanCooldown;

    protected InfectedFaunaEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        if (getNavigation() instanceof GroundPathNavigation nav) {
            nav.setCanOpenDoors(false);
            nav.setCanPassDoors(false);
        }
    }

    protected abstract double chaseSpeedModifier();
    protected abstract double homeLeashDistance();
    protected abstract double targetScanRange();
    protected abstract boolean canDetectPlayer(ServerPlayer player, double distance, boolean hasLos);
    protected abstract boolean canAggroOnHurt(ServerPlayer attacker, double distance);
    protected abstract boolean shouldDisengageTarget(LivingEntity target, double distanceToTarget, double distanceFromHome, int ticksWithoutLos);

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new ReturnHomeGoal(this));
        goalSelector.addGoal(2, new ChaseMeleeGoal(this, chaseSpeedModifier()));
        goalSelector.addGoal(5, new WaterAvoidingRandomStrollGoal(this, 1.0));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
    }

    public BlockPos homePos() {
        if (homePos == null) {
            homePos = blockPosition();
        }
        return homePos;
    }

    public void setHomePos(BlockPos pos) {
        this.homePos = pos.immutable();
    }

    public int spawnRegionId() {
        return spawnRegionId;
    }

    public void setSpawnRegionId(int regionId) {
        this.spawnRegionId = regionId;
    }

    public boolean isReturningHome() {
        return returningHome;
    }

    public int ticksWithoutLos() {
        return ticksWithoutLos;
    }

    public double distanceFromHome() {
        BlockPos home = homePos();
        return Math.sqrt(distanceToSqr(home.getX() + 0.5, home.getY(), home.getZ() + 0.5));
    }

    /** 追跡を強制終了し、発生点への帰還状態へ遷移する。 */
    public void disengageAndReturnHome() {
        setTarget(null);
        ticksWithoutLos = 0;
        returningHome = true;
        returningTicks = 0;
        getNavigation().stop();
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (homePos == null) {
            homePos = blockPosition();
        }

        if (returningHome) {
            if (getTarget() != null) {
                setTarget(null);
            }
            returningTicks++;
            BlockPos home = homePos();
            if (distanceToSqr(home.getX() + 0.5, home.getY(), home.getZ() + 0.5) <= RETURN_ARRIVE_DISTANCE_SQ
                    || returningTicks >= RETURN_TIMEOUT_TICKS) {
                returningHome = false;
                returningTicks = 0;
                getNavigation().stop();
            }
            return;
        }

        LivingEntity currentTarget = getTarget();
        if (currentTarget != null) {
            if (!isValidTarget(currentTarget)) {
                disengageAndReturnHome();
                return;
            }
            boolean hasLos = getSensing().hasLineOfSight(currentTarget);
            ticksWithoutLos = hasLos ? 0 : ticksWithoutLos + 1;
            double distToTarget = distanceTo(currentTarget);
            double distFromHome = distanceFromHome();
            if (shouldDisengageTarget(currentTarget, distToTarget, distFromHome, ticksWithoutLos)) {
                disengageAndReturnHome();
                return;
            }
        } else {
            ticksWithoutLos = 0;
            if (--targetScanCooldown <= 0) {
                targetScanCooldown = 5;
                scanForTarget();
            }
        }
    }

    private void scanForTarget() {
        if (distanceFromHome() > homeLeashDistance()) {
            returningHome = true;
            return;
        }
        double range = targetScanRange();
        List<ServerPlayer> candidates = level().getEntitiesOfClass(
                ServerPlayer.class,
                getBoundingBox().inflate(range, 8.0, range),
                this::isValidTarget);
        ServerPlayer nearest = null;
        double bestDist = Double.MAX_VALUE;
        for (ServerPlayer player : candidates) {
            double dist = distanceTo(player);
            if (dist < bestDist && canDetectPlayer(player, dist, getSensing().hasLineOfSight(player))) {
                nearest = player;
                bestDist = dist;
            }
        }
        if (nearest != null) {
            setTarget(nearest);
            ticksWithoutLos = 0;
        }
    }

    protected boolean isValidTarget(LivingEntity entity) {
        if (!entity.isAlive() || entity.isRemoved()) return false;
        if (entity instanceof Player player && (player.isCreative() || player.isSpectator())) return false;
        return entity.level() == level();
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean damaged = super.hurt(source, amount);
        if (damaged && !level().isClientSide() && source.getEntity() instanceof ServerPlayer attacker && isValidTarget(attacker)) {
            if (distanceFromHome() <= homeLeashDistance() && canAggroOnHurt(attacker, distanceTo(attacker))) {
                returningHome = false;
                returningTicks = 0;
                setTarget(attacker);
                ticksWithoutLos = 0;
            }
        }
        return damaged;
    }

    @Override
    public void remove(RemovalReason reason) {
        if (reason.shouldDestroy() && level() instanceof ServerLevel serverLevel) {
            FaunaPopulationData.get(serverLevel).unregister(getUUID());
        }
        super.remove(reason);
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return distanceToClosestPlayer > DESPAWN_DISTANCE * DESPAWN_DISTANCE;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        BlockPos home = homePos();
        tag.putInt("HomeX", home.getX());
        tag.putInt("HomeY", home.getY());
        tag.putInt("HomeZ", home.getZ());
        tag.putInt("SpawnRegionId", spawnRegionId);
        tag.putBoolean("ReturningHome", returningHome);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("HomeX") && tag.contains("HomeY") && tag.contains("HomeZ")) {
            homePos = new BlockPos(tag.getInt("HomeX"), tag.getInt("HomeY"), tag.getInt("HomeZ"));
        }
        spawnRegionId = tag.getInt("SpawnRegionId");
        returningHome = tag.getBoolean("ReturningHome");
    }

    /** 追跡解除後に発生点へ平常速度で帰還するゴール。 */
    private static final class ReturnHomeGoal extends Goal {
        private final InfectedFaunaEntity mob;
        private int repathTicks;

        ReturnHomeGoal(InfectedFaunaEntity mob) {
            this.mob = mob;
            setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            return mob.isReturningHome();
        }

        @Override
        public boolean canContinueToUse() {
            return mob.isReturningHome();
        }

        @Override
        public void start() {
            repathTicks = 0;
            moveToHome();
        }

        @Override
        public void tick() {
            if (--repathTicks <= 0) {
                repathTicks = 20;
                moveToHome();
            }
        }

        private void moveToHome() {
            BlockPos home = mob.homePos();
            if (!mob.getNavigation().moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5, 1.0)) {
                // 経路が長すぎる場合は発生点方向への中間地点へ段階移動する
                Vec3 dir = Vec3.atBottomCenterOf(home).subtract(mob.position());
                double len = dir.horizontalDistance();
                if (len > 1.0) {
                    double step = Math.min(12.0, len);
                    double midX = mob.getX() + dir.x / len * step;
                    double midZ = mob.getZ() + dir.z / len * step;
                    BlockPos midProbe = BlockPos.containing(midX, mob.getY(), midZ);
                    double midY = mob.level().isLoaded(midProbe)
                            ? mob.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, midProbe.getX(), midProbe.getZ())
                            : mob.getY();
                    mob.getNavigation().moveTo(midX, midY, midZ, 1.0);
                }
            }
        }
    }

    /** 帰還中でない場合のみ追跡・近接攻撃を行うゴール。 */
    private static final class ChaseMeleeGoal extends MeleeAttackGoal {
        private final InfectedFaunaEntity fauna;

        ChaseMeleeGoal(InfectedFaunaEntity mob, double speedModifier) {
            super(mob, speedModifier, false);
            this.fauna = mob;
        }

        @Override
        public boolean canUse() {
            return !fauna.isReturningHome() && super.canUse();
        }

        @Override
        public boolean canContinueToUse() {
            return !fauna.isReturningHome() && super.canContinueToUse();
        }
    }
}
