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
    private static KineticSolver.NodeSpec shaft(int idx, double friction) {
        return new KineticSolver.NodeSpec(idx, friction, 0.0, 300.0, 16.0, KineticSolver.SourceSpec.NONE, KineticSolver.LoadSpec.NONE);
    }

    private static KineticSolver.NodeSpec crank(int idx) {
        return new KineticSolver.NodeSpec(idx, 0.10, 0.0, 300.0, 16.0,
                new KineticSolver.SourceSpec(32.0, 10.0, 1), KineticSolver.LoadSpec.NONE);
    }

    @Test
    void closedFormSolutionAndEnergyConservationHoldExactly() {
        // Hand crank (node 0) -> shaft (1) -> small gear (2) --[-1/2]--> large gear (3) -> millstone load (4)
        var nodes = List.of(
                crank(0),
                shaft(1, 0.15),
                shaft(2, 0.20),
                shaft(3, 0.30),
                new KineticSolver.NodeSpec(4, 0.20, 0.0, 500.0, 10.0,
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

        // 1:2 reduction: angular velocity halved & reversed, torque doubled
        assertEquals(-0.5 * res.nodeOmegaRadS()[0], res.nodeOmegaRadS()[4], 1e-12);
        assertEquals(2.0 * res.nodeTorqueNm()[0], res.nodeTorqueNm()[4], 1e-12);

        // Strict energy conservation: P_src == P_loss + P_load
        assertTrue(res.sourcePowerW() > 0.0);
        assertEquals(res.sourcePowerW(), res.lossPowerW() + res.loadPowerW(), 1e-9);
    }

    @Test
    void oddGearCycleCausesNonDestructiveJam() {
        var nodes = List.of(crank(0), shaft(1, 0.2), shaft(2, 0.2));
        // 3 gears meshing in a triangle: product of ratios = (-1)^3 = -1 != +1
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
        // 6 stages of 2x => ratio 64 (valid)
        List<KineticSolver.NodeSpec> nodes64 = new ArrayList<>();
        List<KineticSolver.EdgeSpec> edges64 = new ArrayList<>();
        nodes64.add(crank(0));
        for (int i = 1; i <= 6; i++) {
            nodes64.add(shaft(i, 0.01));
            edges64.add(new KineticSolver.EdgeSpec(i - 1, i, Rational.NEG_TWO, 0.0, Double.POSITIVE_INFINITY));
        }
        var topo64 = KineticSolver.analyzeTopology(nodes64.size(), edges64);
        assertFalse(topo64.jammed());
        assertEquals(Rational.of(64, 1), topo64.ratios().get(6));

        // 7 stages of 2x => ratio 128 (exceeds 64 -> JAMMED)
        List<KineticSolver.NodeSpec> nodes128 = new ArrayList<>(nodes64);
        List<KineticSolver.EdgeSpec> edges128 = new ArrayList<>(edges64);
        nodes128.add(shaft(7, 0.01));
        edges128.add(new KineticSolver.EdgeSpec(6, 7, Rational.NEG_TWO, 0.0, Double.POSITIVE_INFINITY));
        var topo128 = KineticSolver.analyzeTopology(nodes128.size(), edges128);
        assertTrue(topo128.jammed());
    }

    @Test
    void overloadStopsNonDestructivelyAtZeroOmega() {
        var nodes = List.of(
                crank(0), // tau_stall = 32 N·m
                new KineticSolver.NodeSpec(1, 0.2, 0.0, 300.0, 16.0,
                        KineticSolver.SourceSpec.NONE,
                        new KineticSolver.LoadSpec(true, 40.0, 0.0, 1.0)) // req > 32 N·m
        );
        var edges = List.of(new KineticSolver.EdgeSpec(0, 1, Rational.ONE, 0.0, Double.POSITIVE_INFINITY));

        var res = KineticSolver.solveAll(nodes, edges);
        assertEquals(KineticStatus.OVERLOADED, res.status());
        assertEquals(0.0, res.referenceOmegaRadS());
        assertEquals(0.0, res.sourcePowerW());
    }

    @Test
    void multiSourceOpposingAndSlowFreewheelExclusion() {
        // Fast source (omega_max = 10, stall = 100) + slow source (omega_max = 2, stall = 20)
        // Freewheeling slow source must be excluded when omega0 >= 2.0
        var nodes = List.of(
                new KineticSolver.NodeSpec(0, 0.1, 0.0, 1000.0, 20.0,
                        new KineticSolver.SourceSpec(100.0, 10.0, 1), KineticSolver.LoadSpec.NONE),
                new KineticSolver.NodeSpec(1, 0.1, 0.0, 1000.0, 20.0,
                        new KineticSolver.SourceSpec(20.0, 2.0, 1), KineticSolver.LoadSpec.NONE)
        );
        var edges = List.of(new KineticSolver.EdgeSpec(0, 1, Rational.ONE, 0.0, Double.POSITIVE_INFINITY));

        var res = KineticSolver.solveAll(nodes, edges);
        assertEquals(KineticStatus.RUNNING, res.status());
        assertTrue(res.referenceOmegaRadS() > 9.0, "低速原動機が空転除外されて高速原動機が回りきること");
        assertEquals(res.sourcePowerW(), res.lossPowerW() + res.loadPowerW(), 1e-9);

        // Opposing sources: 100 N·m (+1) vs 30 N·m (-1)
        var opposing = List.of(
                new KineticSolver.NodeSpec(0, 0.1, 0.0, 1000.0, 20.0,
                        new KineticSolver.SourceSpec(100.0, 10.0, 1), KineticSolver.LoadSpec.NONE),
                new KineticSolver.NodeSpec(1, 0.1, 0.0, 1000.0, 20.0,
                        new KineticSolver.SourceSpec(30.0, 10.0, -1), KineticSolver.LoadSpec.NONE)
        );
        var resOpp = KineticSolver.solveAll(opposing, edges);
        assertEquals(KineticStatus.RUNNING, resOpp.status());
        assertEquals(1, resOpp.referenceSign());
        assertEquals(resOpp.sourcePowerW(), resOpp.lossPowerW() + resOpp.loadPowerW(), 1e-9);
    }

    @Test
    void beltProtectiveSlipCapsTransmittedTorqueAt180Nm() {
        var nodes = List.of(
                new KineticSolver.NodeSpec(0, 0.1, 0.0, 1000.0, 20.0,
                        new KineticSolver.SourceSpec(500.0, 4.0, 1), KineticSolver.LoadSpec.NONE),
                new KineticSolver.NodeSpec(1, 0.1, 0.0, 300.0, 16.0,
                        KineticSolver.SourceSpec.NONE,
                        new KineticSolver.LoadSpec(true, 250.0, 0.0, 0.5))
        );
        var edges = List.of(new KineticSolver.EdgeSpec(0, 1, Rational.ONE, 0.0, 180.0));

        var res = KineticSolver.solveAll(nodes, edges);
        assertEquals(KineticStatus.RUNNING, res.status());
        assertTrue(res.beltSlipping(), "180 N·m超過でベルト保護スリップが作動すること");
        assertEquals(180.0, res.nodeTorqueNm()[1], 1e-9);
    }
}
