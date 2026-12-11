package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.kinetics.network.KineticSolver;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import io.github.rs0325.ashenfrontier.kinetics.network.Rational;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KineticSolverTest {
    private static KineticSolver.NodeSpec shaft(double friction) {
        return new KineticSolver.NodeSpec(friction, 0.0, 300.0, 16.0, KineticSolver.SourceSpec.NONE, KineticSolver.LoadSpec.NONE);
    }

    private static KineticSolver.NodeSpec crank() {
        return new KineticSolver.NodeSpec(0.10, 0.0, 300.0, 16.0,
                new KineticSolver.SourceSpec(32.0, 10.0, 1), KineticSolver.LoadSpec.NONE);
    }

    @Test
    void closedFormSolutionAndEnergyConservationHoldExactly() {
        var nodes = List.of(
                crank(),
                shaft(0.15),
                shaft(0.20),
                shaft(0.30),
                new KineticSolver.NodeSpec(0.20, 0.0, 500.0, 10.0,
                        KineticSolver.SourceSpec.NONE,
                        new KineticSolver.LoadSpec(true, 14.0, 1.5, 1.0))
        );
        var edges = List.of(
                new KineticSolver.EdgeSpec(0, 1, Rational.ONE, 0.0, Double.POSITIVE_INFINITY),
                new KineticSolver.EdgeSpec(1, 2, Rational.ONE, 0.0, Double.POSITIVE_INFINITY),
                new KineticSolver.EdgeSpec(2, 3, Rational.NEG_HALF, 1.0, Double.POSITIVE_INFINITY),
                new KineticSolver.EdgeSpec(3, 4, Rational.ONE, 0.0, Double.POSITIVE_INFINITY)
        );

        var res = KineticSolver.solveAll(nodes, edges);
        assertEquals(KineticStatus.RUNNING, res.status());
        assertEquals(Rational.ONE, res.ratios().get(0));
        assertEquals(Rational.NEG_HALF, res.ratios().get(3));
        assertEquals(Rational.NEG_HALF, res.ratios().get(4));

        assertEquals(-0.5 * res.nodeOmegaRadS()[0], res.nodeOmegaRadS()[4], 1e-12);
        assertEquals(2.0 * res.nodeTorqueNm()[0], res.nodeTorqueNm()[4], 1e-12);
        assertTrue(res.sourcePowerW() > 0.0);
        assertEquals(res.sourcePowerW(), res.lossPowerW() + res.loadPowerW(), 1e-9);
    }

    @Test
    void frictionlessSingleSourceRunsAtMaxOmegaWithoutSelfExclusion() {
        var nodes = List.of(new KineticSolver.NodeSpec(0.0, 0.0, 300.0, 16.0,
                new KineticSolver.SourceSpec(32.0, 10.0, 1), KineticSolver.LoadSpec.NONE));
        var res = KineticSolver.solveAll(nodes, List.of());
        assertEquals(KineticStatus.RUNNING, res.status());
        assertEquals(10.0, res.referenceOmegaRadS(), 1e-9);
    }

    @Test
    void oddGearCycleCausesNonDestructiveJam() {
        var nodes = List.of(crank(), shaft(0.2), shaft(0.2));
        var edges = List.of(
                new KineticSolver.EdgeSpec(0, 1, Rational.NEG_ONE, 1.0, Double.POSITIVE_INFINITY),
                new KineticSolver.EdgeSpec(1, 2, Rational.NEG_ONE, 1.0, Double.POSITIVE_INFINITY),
                new KineticSolver.EdgeSpec(2, 0, Rational.NEG_ONE, 1.0, Double.POSITIVE_INFINITY)
        );

        var res = KineticSolver.solveAll(nodes, edges);
        assertEquals(KineticStatus.JAMMED, res.status());
        assertEquals(0.0, res.referenceOmegaRadS());
        assertEquals(0.0, res.nodeOmegaRadS()[0]);
    }

    @Test
    void ratioBoundsAllow64AndReject128AsJammed() {
        List<KineticSolver.NodeSpec> nodes64 = new ArrayList<>();
        List<KineticSolver.EdgeSpec> edges64 = new ArrayList<>();
        nodes64.add(crank());
        for (int i = 1; i <= 6; i++) {
            nodes64.add(shaft(0.01));
            edges64.add(new KineticSolver.EdgeSpec(i - 1, i, Rational.NEG_TWO, 0.0, Double.POSITIVE_INFINITY));
        }
        var topo64 = KineticSolver.analyzeTopology(nodes64.size(), edges64);
        assertFalse(topo64.jammed());
        assertEquals(Rational.of(64, 1), topo64.ratios().get(6));

        List<KineticSolver.NodeSpec> nodes128 = new ArrayList<>(nodes64);
        List<KineticSolver.EdgeSpec> edges128 = new ArrayList<>(edges64);
        nodes128.add(shaft(0.01));
        edges128.add(new KineticSolver.EdgeSpec(6, 7, Rational.NEG_TWO, 0.0, Double.POSITIVE_INFINITY));
        var topo128 = KineticSolver.analyzeTopology(nodes128.size(), edges128);
        assertTrue(topo128.jammed());
    }

    @Test
    void overloadStopsNonDestructivelyAtZeroOmega() {
        var nodes = List.of(
                crank(),
                new KineticSolver.NodeSpec(0.2, 0.0, 300.0, 16.0,
                        KineticSolver.SourceSpec.NONE,
                        new KineticSolver.LoadSpec(true, 40.0, 0.0, 1.0))
        );
        var edges = List.of(new KineticSolver.EdgeSpec(0, 1, Rational.ONE, 0.0, Double.POSITIVE_INFINITY));

        var res = KineticSolver.solveAll(nodes, edges);
        assertEquals(KineticStatus.OVERLOADED, res.status());
        assertEquals(0.0, res.referenceOmegaRadS());
        assertEquals(0.0, res.sourcePowerW());
    }

    @Test
    void multiSourceOpposingAndSlowFreewheelExclusion() {
        var nodes = List.of(
                new KineticSolver.NodeSpec(0.1, 0.0, 1000.0, 20.0,
                        new KineticSolver.SourceSpec(100.0, 10.0, 1), KineticSolver.LoadSpec.NONE),
                new KineticSolver.NodeSpec(0.1, 0.0, 1000.0, 20.0,
                        new KineticSolver.SourceSpec(20.0, 2.0, 1), KineticSolver.LoadSpec.NONE)
        );
        var edges = List.of(new KineticSolver.EdgeSpec(0, 1, Rational.ONE, 0.0, Double.POSITIVE_INFINITY));

        var res = KineticSolver.solveAll(nodes, edges);
        assertEquals(KineticStatus.RUNNING, res.status());
        assertTrue(res.referenceOmegaRadS() > 9.0, "低速原動機が空転除外されて高速原動機が回りきること");
        assertEquals(res.sourcePowerW(), res.lossPowerW() + res.loadPowerW(), 1e-9);

        var opposing = List.of(
                new KineticSolver.NodeSpec(0.1, 0.0, 1000.0, 20.0,
                        new KineticSolver.SourceSpec(100.0, 10.0, 1), KineticSolver.LoadSpec.NONE),
                new KineticSolver.NodeSpec(0.1, 0.0, 1000.0, 20.0,
                        new KineticSolver.SourceSpec(30.0, 10.0, -1), KineticSolver.LoadSpec.NONE)
        );
        var resOpp = KineticSolver.solveAll(opposing, edges);
        assertEquals(KineticStatus.RUNNING, resOpp.status());
        assertEquals(1, resOpp.referenceSign());
        assertEquals(resOpp.sourcePowerW(), resOpp.lossPowerW() + resOpp.loadPowerW(), 1e-9);
    }

    @Test
    void beltProtectiveSlipStallsHeavyStaticLoadAndConservesEnergyOnViscousSlip() {
        var edges = List.of(new KineticSolver.EdgeSpec(0, 1, Rational.ONE, 0.0, 180.0));

        // Case A: 250 N·m の静的負荷は180 N·mベルト越しでは駆動不能（スリップ過負荷停止、仕事率0）
        var heavyStatic = List.of(
                new KineticSolver.NodeSpec(0.1, 0.0, 1000.0, 20.0,
                        new KineticSolver.SourceSpec(500.0, 4.0, 1), KineticSolver.LoadSpec.NONE),
                new KineticSolver.NodeSpec(0.1, 0.0, 300.0, 16.0,
                        KineticSolver.SourceSpec.NONE,
                        new KineticSolver.LoadSpec(true, 250.0, 0.0, 0.5))
        );
        var resHeavy = KineticSolver.solveAll(heavyStatic, edges);
        assertEquals(KineticStatus.OVERLOADED, resHeavy.status());
        assertTrue(resHeavy.beltSlipping());
        assertEquals(0.0, resHeavy.nodeLoadPowerW()[1]);
        assertEquals(0.0, resHeavy.sourcePowerW());

        // Case B: 100 N·m静的 + 粘性負荷で180 N·m超過 -> 速度低下・スリップ熱損失込みで厳密にエネルギー保存
        var viscousSlip = List.of(
                new KineticSolver.NodeSpec(0.0, 0.0, 1000.0, 20.0,
                        new KineticSolver.SourceSpec(600.0, 6.0, 1), KineticSolver.LoadSpec.NONE),
                new KineticSolver.NodeSpec(0.0, 0.0, 300.0, 16.0,
                        KineticSolver.SourceSpec.NONE,
                        new KineticSolver.LoadSpec(true, 100.0, 40.0, 0.5))
        );
        var resVisc = KineticSolver.solveAll(viscousSlip, edges);
        assertEquals(KineticStatus.RUNNING, resVisc.status());
        assertTrue(resVisc.beltSlipping());
        assertEquals(180.0, resVisc.nodeTorqueNm()[1], 1e-9);
        // drivenOmega0 = (180 - 100) / 40 = 2.0 rad/s, loadPower = 180 * 2.0 = 360 W
        assertEquals(2.0, resVisc.referenceOmegaRadS(), 1e-9);
        assertEquals(360.0, resVisc.nodeLoadPowerW()[1], 1e-9);
        assertEquals(resVisc.sourcePowerW(), resVisc.lossPowerW() + resVisc.loadPowerW(), 1e-9);
    }

    @Test
    void underspeedMachineReceivesZeroUsefulPowerWhileConservingEnergy() {
        var nodes = List.of(
                new KineticSolver.NodeSpec(0.0, 0.0, 300.0, 16.0,
                        new KineticSolver.SourceSpec(30.0, 2.0, 1), KineticSolver.LoadSpec.NONE),
                new KineticSolver.NodeSpec(0.0, 0.0, 300.0, 16.0,
                        KineticSolver.SourceSpec.NONE,
                        new KineticSolver.LoadSpec(true, 20.0, 0.0, 5.0)) // minOmega = 5.0 > actual omega
        );
        var edges = List.of(new KineticSolver.EdgeSpec(0, 1, Rational.ONE, 0.0, Double.POSITIVE_INFINITY));
        var res = KineticSolver.solveAll(nodes, edges);
        assertEquals(KineticStatus.RUNNING, res.status());
        assertEquals(0.0, res.nodeLoadPowerW()[1], 1e-9);
        assertEquals(res.sourcePowerW(), res.lossPowerW() + res.loadPowerW(), 1e-9);
    }
}
