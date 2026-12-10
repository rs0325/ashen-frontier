package io.github.rs0325.ashenfrontier.core;

import io.github.rs0325.ashenfrontier.core.catalog.CoreCreativeTabOrder;
import io.github.rs0325.ashenfrontier.core.catalog.RelicCatalog;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreCreativeTabTest {
    @Test
    void buildingBlocksAreSortedByFamilyStageAndShape() {
        List<String> ids = CoreCreativeTabOrder.buildingBlockIds();
        long expectedCount = RelicCatalog.entries().stream()
                .filter(e -> e.kind().equals("structure") && !RelicCatalog.isLegacy(e.id()))
                .count();
        assertEquals(151, expectedCount);
        assertEquals(151, ids.size());
        assertEquals(151, new HashSet<>(ids).size());

        assertSequence(ids,
                "reinforced_concrete_floor", "reinforced_concrete_stairs", "reinforced_concrete_slab",
                "reinforced_concrete_fence", "reinforced_concrete_window",
                "weathered_reinforced_concrete", "cracked_reinforced_concrete",
                "lightly_spalled_reinforced_concrete_mesh",
                "lightly_spalled_reinforced_concrete_stairs", "lightly_spalled_reinforced_concrete_slab",
                "spalled_reinforced_concrete_mesh",
                "spalled_reinforced_concrete_stairs", "spalled_reinforced_concrete_slab",
                "severely_spalled_reinforced_concrete_mesh",
                "severely_spalled_reinforced_concrete_stairs", "severely_spalled_reinforced_concrete_slab",
                "reinforced_concrete_rubble");
        assertSequence(ids,
                "concrete_floor", "concrete_stairs", "concrete_slab", "concrete_fence",
                "weathered_concrete", "cracked_concrete",
                "lightly_broken_concrete", "lightly_broken_concrete_stairs", "lightly_broken_concrete_slab",
                "lightly_broken_hollow_concrete",
                "broken_concrete", "broken_concrete_stairs", "broken_concrete_slab",
                "broken_hollow_concrete",
                "severely_broken_concrete", "severely_broken_concrete_stairs", "severely_broken_concrete_slab",
                "severely_broken_hollow_concrete", "concrete_rubble");
        assertSequence(ids,
                "exposed_rebar_mesh", "corroded_rebar_mesh", "thinned_rebar_mesh", "broken_rebar_mesh");
        assertSequence(ids,
                "intact_brickwork", "weathered_brickwork", "cracked_brickwork",
                "lightly_spalled_brickwork", "lightly_spalled_brickwork_stairs", "lightly_spalled_brickwork_slab",
                "spalled_brickwork", "spalled_brickwork_stairs", "spalled_brickwork_slab",
                "severely_spalled_brickwork", "severely_spalled_brickwork_stairs", "severely_spalled_brickwork_slab",
                "brick_rubble");
        assertSequence(ids,
                "intact_steel_beam", "intact_medium_steel_beam", "intact_small_steel_beam",
                "coated_steel_sheet", "coated_corrugated_steel_sheet",
                "weathered_steel_beam", "weathered_medium_steel_beam", "weathered_small_steel_beam",
                "rusted_steel_sheet", "rusted_corrugated_steel_sheet",
                "pitted_steel_beam", "pitted_medium_steel_beam", "pitted_small_steel_beam",
                "perforated_steel_sheet", "perforated_corrugated_steel_sheet",
                "corroded_steel_floor", "corroded_steel_stairs", "corroded_steel_slab",
                "section_loss_steel_beam", "section_loss_medium_steel_beam", "section_loss_small_steel_beam",
                "remnant_steel_sheet", "remnant_corrugated_steel_sheet", "steel_rubble");
        assertSequence(ids,
                "intact_asphalt", "intact_asphalt_stairs", "intact_asphalt_slab",
                "weathered_asphalt", "weathered_asphalt_stairs", "weathered_asphalt_slab",
                "raveled_asphalt", "raveled_asphalt_stairs", "raveled_asphalt_slab", "asphalt_fragment");
        assertSequence(ids,
                "weathered_timber", "weathered_timber_stairs", "weathered_timber_slab",
                "split_timber", "split_timber_stairs", "split_timber_slab", "split_timber_board",
                "rotten_timber", "rotten_timber_stairs", "rotten_timber_slab", "rotten_timber_board", "timber_rubble");
        assertSequence(ids,
                "clear_glass", "clear_glass_pane",
                "clouded_glass", "clouded_glass_pane",
                "cracked_glass", "cracked_glass_pane",
                "broken_glass", "broken_glass_pane");
        assertSequence(ids,
                "firebrick_floor", "insulation_floor", "chemical_tile_floor",
                "shielding_floor", "composite_floor");
    }

    private static void assertSequence(List<String> ids, String... sequence) {
        int prev = -1;
        for (String id : sequence) {
            int idx = ids.indexOf(id);
            int previous = prev;
            assertTrue(idx > previous, () -> "順序不整合: " + id + " idx=" + idx + " prev=" + previous);
            prev = idx;
        }
    }
}
