package io.github.rs0325.ashenfrontier.core;

import io.github.rs0325.ashenfrontier.core.equipment.EquipmentProtection;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentProtection.Piece;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentProtection.Slot;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentWear;
import io.github.rs0325.ashenfrontier.core.research.ResearchUiMetrics;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 個人端末「装備」タブの全身防護サマリ計算と5タブ幅レイアウトの単体テスト。 */
class EquipmentProtectionSummaryTest {
    private static final double EPS = 1e-9;

    @Test
    void unequippedBaselineMatchesConstantClothing() {
        EquipmentProtection none = EquipmentProtection.NONE;
        assertEquals(1.00, none.totalClo(false), EPS, "未装備でも常着 1.00 clo を含む");
        assertEquals(0.155, none.dryThermalResistance(false), EPS, "未装備の熱抵抗は 0.155 m^2*K/W");
        assertEquals(0.45, none.effectiveVaporPermeability(false), EPS, "未装備の透湿指数は 0.45");
        assertEquals(0.0, none.rainReduction(), EPS);
        assertEquals(0.0, none.solarReduction(), EPS);
        assertEquals(0.0, none.dustReduction(), EPS);
        assertEquals(0.0, none.cutReduction(), EPS);
        assertEquals(0.0, none.handContactReduction(), EPS);
    }

    @Test
    void wearStagesHalveAtWornAndZeroAtBrokenAcrossAllFiveSlots() {
        List<Piece> intactPieces = fiveSlotPieces(EquipmentWear.factor(10, 100));
        List<Piece> wornPieces = fiveSlotPieces(EquipmentWear.factor(75, 100));
        List<Piece> brokenPieces = fiveSlotPieces(EquipmentWear.factor(100, 100));

        EquipmentProtection intact = EquipmentProtection.fromPieces(intactPieces);
        EquipmentProtection worn = EquipmentProtection.fromPieces(wornPieces);
        EquipmentProtection broken = EquipmentProtection.fromPieces(brokenPieces);

        // 健全時: 頭(編み笠: +0.05 clo, 日射-30%, 雨15%, 裂傷2%) + 胴(防寒衣: +0.65, 雨25%, 裂傷14%)
        //       + 脚(防寒ズボン: +0.45, 雨20%, 裂傷11%) + 足(作業靴: +0.10, 雨15%, 裂傷8%) + 手(保護手袋: +0.05, 裂傷6%, 接触90%)
        assertEquals(2.30, intact.totalClo(false), 1e-6);
        assertEquals(0.75, intact.rainReduction(), 1e-6);
        assertEquals(0.30, intact.solarReduction(), 1e-6);
        assertEquals(0.41, intact.cutReduction(), 1e-6);
        assertEquals(0.90, intact.handContactReduction(), 1e-6);

        // 損耗時 (75% <= ratio < 100%): 追加性能がすべて50%
        assertEquals(1.65, worn.totalClo(false), 1e-6);
        assertEquals(0.375, worn.rainReduction(), 1e-6);
        assertEquals(0.15, worn.solarReduction(), 1e-6);
        assertEquals(0.205, worn.cutReduction(), 1e-6);
        assertEquals(0.45, worn.handContactReduction(), 1e-6);

        // 破断時 (100%): 常着1.00 cloのみ残り追加性能はすべて0%
        assertEquals(1.00, broken.totalClo(false), EPS);
        assertEquals(0.0, broken.rainReduction(), EPS);
        assertEquals(0.0, broken.solarReduction(), EPS);
        assertEquals(0.0, broken.cutReduction(), EPS);
        assertEquals(0.0, broken.handContactReduction(), EPS);
    }

    @Test
    void reductionCapsAndThermalClampApply() {
        List<Piece> extreme = List.of(
                new Piece(Slot.HEAD, 0.20, 0.40, 0.30, 0.70, 0.95, 0.15, 0.0, 0.0, 0.20, 0.15, 0.0, 1.0),
                new Piece(Slot.CHEST, 0.20, 0.25, 0.65, 1.0, 0.0, 0.20, 0.0, 0.0, 0.25, 0.20, 0.0, 1.0),
                new Piece(Slot.LEGS, 0.15, 0.38, 0.20, 1.0, 0.0, 0.15, 0.0, 0.0, 0.20, 0.15, 0.0, 1.0),
                new Piece(Slot.FEET, 0.10, 0.35, 0.15, 1.0, 0.0, 0.10, 0.20, 2.0, 0.10, 0.10, 0.0, 1.0),
                new Piece(Slot.HANDS, 0.05, 0.35, 0.0, 1.0, 0.0, 0.06, 0.0, 0.0, 0.0, 0.10, 0.90, 1.0)
        );
        EquipmentProtection p = EquipmentProtection.fromPieces(extreme);
        assertEquals(3.50, p.totalClo(false), EPS, "合計断熱は 3.50 clo 上限でクランプ");
        assertEquals(EquipmentProtection.MAX_RAIN_REDUCTION, p.rainReduction(), EPS);
        assertEquals(EquipmentProtection.MAX_DUST_REDUCTION, p.dustReduction(), EPS);
        assertEquals(EquipmentProtection.MAX_CUT_REDUCTION, p.cutReduction(), EPS);
        assertEquals(EquipmentProtection.MAX_WOUND_BARRIER, p.woundBarrier(), EPS);
        assertEquals(EquipmentProtection.MAX_BITE_REDUCTION, p.biteReduction(), EPS);
    }

    @Test
    void fiveTabsFitWithoutOverlapInCompactAndStandardPanels() {
        for (int innerW : new int[]{284, 300, 344, 504}) {
            ResearchUiMetrics.TabSlot[] slots = ResearchUiMetrics.computeTabSlots(10, innerW, 5);
            assertEquals(5, slots.length);
            int prevRight = 10 - ResearchUiMetrics.TAB_GAP;
            for (var slot : slots) {
                assertTrue(slot.width() >= 48, "5タブ各幅が十分確保される: width=" + slot.width() + " innerW=" + innerW);
                assertEquals(prevRight + ResearchUiMetrics.TAB_GAP, slot.x(), "タブ間隔が一定で重ならない");
                prevRight = slot.x() + slot.width();
            }
            assertEquals(10 + innerW, prevRight, "5タブ末尾が枠右端と一致する");
        }
    }

    private static List<Piece> fiveSlotPieces(double k) {
        return List.of(
                new Piece(Slot.HEAD, 0.00775, 0.45, 0.15, 0.70, 0.0, 0.02, 0.0, 0.0, 0.0, 0.0, 0.0, k),
                new Piece(Slot.CHEST, 0.10075, 0.38, 0.25, 1.0, 0.0, 0.14, 0.0, 0.0, 0.20, 0.15, 0.0, k),
                new Piece(Slot.LEGS, 0.06975, 0.38, 0.20, 1.0, 0.0, 0.11, 0.0, 0.0, 0.20, 0.12, 0.0, k),
                new Piece(Slot.FEET, 0.01550, 0.35, 0.15, 1.0, 0.0, 0.08, 0.20, 2.0, 0.10, 0.10, 0.0, k),
                new Piece(Slot.HANDS, 0.00775, 0.35, 0.0, 1.0, 0.0, 0.06, 0.0, 0.0, 0.0, 0.10, 0.90, k)
        );
    }
}
