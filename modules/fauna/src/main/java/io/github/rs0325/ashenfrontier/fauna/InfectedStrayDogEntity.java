package io.github.rs0325.ashenfrontier.fauna;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 感染野犬（ashen_frontier:infected_stray_dog）。
 * 地域1・2・5に出現。視覚16m（背後・しゃがみ8m）、距離24m・視線遮断10REAL秒・発生点40m超で追跡解除。
 */
public final class InfectedStrayDogEntity extends InfectedFaunaEntity {
    public InfectedStrayDogEntity(EntityType<? extends InfectedStrayDogEntity> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return createMobAttributes()
                .add(Attributes.MAX_HEALTH, FaunaBehaviorRules.DOG_MAX_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, FaunaBehaviorRules.speedAttributeForMps(FaunaBehaviorRules.DOG_WALK_MPS))
                .add(Attributes.ATTACK_DAMAGE, FaunaBehaviorRules.DOG_ATTACK_DAMAGE)
                .add(Attributes.FOLLOW_RANGE, FaunaBehaviorRules.DOG_DISENGAGE_DISTANCE);
    }

    @Override
    protected double chaseSpeedModifier() {
        return FaunaBehaviorRules.DOG_CHASE_MPS / FaunaBehaviorRules.DOG_WALK_MPS;
    }

    @Override
    protected double homeLeashDistance() {
        return FaunaBehaviorRules.DOG_HOME_LEASH_DISTANCE;
    }

    @Override
    protected double targetScanRange() {
        return FaunaBehaviorRules.DOG_DETECTION_RANGE;
    }

    @Override
    protected boolean canDetectPlayer(ServerPlayer player, double distance, boolean hasLos) {
        Vec3 look = getLookAngle();
        boolean behind = FaunaBehaviorRules.isTargetBehind(
                look.x, look.z,
                player.getX() - getX(), player.getZ() - getZ());
        return FaunaBehaviorRules.canDogDetect(distance, player.isCrouching(), behind, hasLos);
    }

    @Override
    protected boolean canAggroOnHurt(ServerPlayer attacker, double distance) {
        return distance < FaunaBehaviorRules.DOG_DISENGAGE_DISTANCE;
    }

    @Override
    protected boolean shouldDisengageTarget(LivingEntity target, double distanceToTarget, double distanceFromHome, int ticksWithoutLos) {
        return FaunaBehaviorRules.shouldDogDisengage(distanceToTarget, distanceFromHome, ticksWithoutLos);
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.WOLF_GROWL;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.WOLF_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.WOLF_DEATH;
    }
}
