package io.github.rs0325.ashenfrontier.core.logistics;

import io.github.rs0325.ashenfrontier.core.ItemPropertyMath;
import io.github.rs0325.ashenfrontier.core.time.GameTime;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogisticsEndpointRulesTest {
    @Test
    void fuelBearingStationsRouteSideToFuelAndTopToInput() {
        // hearth / fuel_still: 上面=加工原料、側面=乾燥燃料、下面=搬入拒否
        assertEquals(StationPortRules.InsertSlot.INPUT,
                StationPortRules.insertSlot(true, StationPortRules.FaceKind.UP));
        assertEquals(StationPortRules.InsertSlot.FUEL,
                StationPortRules.insertSlot(true, StationPortRules.FaceKind.HORIZONTAL));
        assertEquals(StationPortRules.InsertSlot.REJECT,
                StationPortRules.insertSlot(true, StationPortRules.FaceKind.DOWN));
        assertTrue(StationPortRules.allowsExtract(StationPortRules.FaceKind.DOWN));
        assertTrue(StationPortRules.allowsExtract(StationPortRules.FaceKind.HORIZONTAL));
        assertFalse(StationPortRules.allowsExtract(StationPortRules.FaceKind.UP));
    }

    @Test
    void nonFuelStationsRouteTopAndSideToInputAndRejectBottom() {
        // drying_rack / compost_bin / millstone / sawmill / damaged_sawmill
        assertEquals(StationPortRules.InsertSlot.INPUT,
                StationPortRules.insertSlot(false, StationPortRules.FaceKind.UP));
        assertEquals(StationPortRules.InsertSlot.INPUT,
                StationPortRules.insertSlot(false, StationPortRules.FaceKind.HORIZONTAL));
        assertEquals(StationPortRules.InsertSlot.REJECT,
                StationPortRules.insertSlot(false, StationPortRules.FaceKind.DOWN));
        assertTrue(StationPortRules.allowsExtract(StationPortRules.FaceKind.DOWN));
        assertTrue(StationPortRules.allowsExtract(StationPortRules.FaceKind.HORIZONTAL));
        assertFalse(StationPortRules.allowsExtract(StationPortRules.FaceKind.UP));
    }

    @Test
    void foodAgingAcrossTransferBoundariesIsMonotonicAndDoesNotDoubleCount() {
        double shelfLifeSeconds = 86_400.0;
        double refK = 293.15;
        double q10 = 2.0;

        // 第1設備滞在（600 tick = 2,160 GAME秒）後の確定値（600秒丸め境界）
        double seg1GameSec = GameTime.gameSeconds(600L, 24_000L);
        double refAfter1 = ItemPropertyMath.rotProgress(0.0, seg1GameSec, 293.15, refK, q10);
        double finalized1 = ItemPropertyMath.roundUp(refAfter1, 600.0);
        double rho1 = finalized1 / shelfLifeSeconds;
        assertTrue(rho1 > 0.0, "滞在後の相対腐敗進行 ρ は増加すること");

        // 同一時刻（elapsed = 0）の再確定で二重加算しない
        double sameTick = ItemPropertyMath.roundUp(ItemPropertyMath.rotProgress(finalized1, 0.0, 293.15, refK, q10), 600.0);
        assertEquals(finalized1, sameTick, 1e-9);

        // 搬送後の第2設備（600 tick, 298.15 K）滞在後の相対腐敗進行 ρ は非減少かつ厳密に増加
        double seg2GameSec = GameTime.gameSeconds(600L, 24_000L);
        double refAfter2 = ItemPropertyMath.rotProgress(finalized1, seg2GameSec, 298.15, refK, q10);
        double finalized2 = ItemPropertyMath.roundUp(refAfter2, 600.0);
        double rho2 = finalized2 / shelfLifeSeconds;
        assertTrue(rho2 >= rho1, "搬出入境界で相対腐敗進行 ρ が巻き戻らないこと");
        assertTrue(rho2 > rho1, "第2設備滞在後に相対腐敗進行 ρ が進行すること");
    }
}
