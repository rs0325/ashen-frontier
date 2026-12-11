package io.github.rs0325.ashenfrontier.fauna;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FaunaBehaviorRulesTest {
    @Test
    void chaseSpeedsRemainBelowPlayerSprintSpeed() {
        double playerSprintMps = 5.61;
        assertTrue(FaunaBehaviorRules.DOG_CHASE_MPS < playerSprintMps);
        assertTrue(FaunaBehaviorRules.BOAR_CHASE_MPS < playerSprintMps);
        assertTrue(FaunaBehaviorRules.DOG_WALK_MPS < FaunaBehaviorRules.DOG_CHASE_MPS);
        assertTrue(FaunaBehaviorRules.BOAR_WALK_MPS < FaunaBehaviorRules.BOAR_CHASE_MPS);
        assertTrue(FaunaBehaviorRules.speedAttributeForMps(FaunaBehaviorRules.DOG_WALK_MPS) > 0.0);
        assertTrue(FaunaBehaviorRules.speedAttributeForMps(FaunaBehaviorRules.BOAR_WALK_MPS) > 0.0);
    }

    @Test
    void dogDetectionRespectsRangeCrouchBehindAndLineOfSight() {
        assertTrue(FaunaBehaviorRules.canDogDetect(16.0, false, false, true));
        assertFalse(FaunaBehaviorRules.canDogDetect(16.1, false, false, true));
        assertFalse(FaunaBehaviorRules.canDogDetect(10.0, false, false, false));

        assertTrue(FaunaBehaviorRules.canDogDetect(8.0, true, false, true));
        assertFalse(FaunaBehaviorRules.canDogDetect(8.1, true, false, true));
        assertTrue(FaunaBehaviorRules.canDogDetect(8.0, false, true, true));
        assertFalse(FaunaBehaviorRules.canDogDetect(8.1, false, true, true));
    }

    @Test
    void dogDisengageTriggersOnDistanceLeashOrLosTimeout() {
        assertFalse(FaunaBehaviorRules.shouldDogDisengage(23.9, 40.0, 199));
        assertTrue(FaunaBehaviorRules.shouldDogDisengage(24.0, 10.0, 0));
        assertTrue(FaunaBehaviorRules.shouldDogDisengage(10.0, 40.1, 0));
        assertTrue(FaunaBehaviorRules.shouldDogDisengage(10.0, 10.0, 200));
    }

    @Test
    void boarTerritorialAggroAndDisengageAllowWalkAroundAvoidance() {
        assertTrue(FaunaBehaviorRules.canBoarAggro(10.0, false, true));
        assertFalse(FaunaBehaviorRules.canBoarAggro(12.0, false, true), "12m離隔歩行で回避可能");
        assertFalse(FaunaBehaviorRules.canBoarAggro(8.0, false, false));
        assertTrue(FaunaBehaviorRules.canBoarAggro(15.0, true, false), "被攻撃時は敵対");
        assertFalse(FaunaBehaviorRules.canBoarAggro(24.0, true, true));

        assertFalse(FaunaBehaviorRules.shouldBoarDisengage(23.9, 32.0));
        assertTrue(FaunaBehaviorRules.shouldBoarDisengage(24.0, 10.0));
        assertTrue(FaunaBehaviorRules.shouldBoarDisengage(10.0, 32.1));
    }

    @Test
    void targetBehindVectorCheck() {
        assertFalse(FaunaBehaviorRules.isTargetBehind(0.0, 1.0, 0.0, 5.0));
        assertTrue(FaunaBehaviorRules.isTargetBehind(0.0, 1.0, 0.0, -5.0));
        assertFalse(FaunaBehaviorRules.isTargetBehind(1.0, 0.0, 0.0, 5.0));
    }
}
