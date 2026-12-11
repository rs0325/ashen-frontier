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

/**
 * 凶暴化した野生化ブタ（ashen_frontier:feral_boar）。
 * 地域2・3に出現。縄張り型（10m以内接近または被攻撃時のみ敵対）、距離24m・発生点32m超で追跡解除。
 */
public final class FeralBoarEntity extends InfectedFaunaEntity {
    public FeralBoarEntity(EntityType<? extends FeralBoarEntity> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return createMobAttributes()
                .add(Attributes.MAX_HEALTH, FaunaBehaviorRules.BOAR_MAX_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, FaunaBehaviorRules.speedAttributeForMps(FaunaBehaviorRules.BOAR_WALK_MPS))
                .add(Attributes.ATTACK_DAMAGE, FaunaBehaviorRules.BOAR_ATTACK_DAMAGE)
                .add(Attributes.FOLLOW_RANGE, FaunaBehaviorRules.BOAR_DISENGAGE_DISTANCE);
    }

    @Override
    protected double chaseSpeedModifier() {
        return FaunaBehaviorRules.BOAR_CHASE_MPS / FaunaBehaviorRules.BOAR_WALK_MPS;
    }

    @Override
    protected double homeLeashDistance() {
        return FaunaBehaviorRules.BOAR_HOME_LEASH_DISTANCE;
    }

    @Override
    protected double targetScanRange() {
        return FaunaBehaviorRules.BOAR_TERRITORY_RANGE;
    }

    @Override
    protected boolean canDetectPlayer(ServerPlayer player, double distance, boolean hasLos) {
        return FaunaBehaviorRules.canBoarAggro(distance, false, hasLos);
    }

    @Override
    protected boolean canAggroOnHurt(ServerPlayer attacker, double distance) {
        return FaunaBehaviorRules.canBoarAggro(distance, true, true);
    }

    @Override
    protected boolean shouldDisengageTarget(LivingEntity target, double distanceToTarget, double distanceFromHome, int ticksWithoutLos) {
        return FaunaBehaviorRules.shouldBoarDisengage(distanceToTarget, distanceFromHome);
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundEvents.PIG_AMBIENT;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return SoundEvents.PIG_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return SoundEvents.PIG_DEATH;
    }
}
