package io.github.rs0325.ashenfrontier.survival;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class TerminalStatusPrivacyTest {
    @Test
    void incubatingInfectionRemainsStageZeroWhileActiveAndHeavyInjuryAreReflected() {
        Body body = new Body();
        body.injury = 45.0; // 重傷 (I >= 40)
        Physiology.refresh(body);
        assertEquals(3, body.level(12), "重傷は負傷段階3であること");

        Infection.State infection = new Infection.State();
        infection.track(Infection.Type.ENTERIC).phase = Infection.Phase.INCUBATING;
        infection.track(Infection.Type.WOUND).phase = Infection.Phase.ACTIVE;
        infection.washRemainingGameSeconds = 10_000.0;
        infection.bandageRemainingGameSeconds = 10_000.0;
        Infection.refresh(infection, true);

        assertEquals(0, infection.stages[0], "潜伏中の感染は段階0（非表示）であること");
        assertTrue(infection.stages[1] > 0, "発症中の創傷感染は非ゼロであること");
        assertTrue(infection.washed() && infection.bandaged(), "洗浄・包帯処置状態が保持されること");
    }
}
