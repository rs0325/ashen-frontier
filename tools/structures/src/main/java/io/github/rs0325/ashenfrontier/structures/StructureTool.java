package io.github.rs0325.ashenfrontier.structures;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.data.event.GatherDataEvent;
import java.nio.file.Path;
import java.io.IOException;

/** 配布jarに含まれない制作起動口。coreを含む登録の完了後にだけ変換する。 */
@EventBusSubscriber(modid = "ashen_frontier_world")
public final class StructureTool {
    @SubscribeEvent
    public static void gather(GatherDataEvent event) throws IOException {
        String world=System.getProperty("ashen_frontier.buildingWorld","");
        if(!world.isBlank()) {
            int[] corners=java.util.Arrays.stream(System.getProperty("ashen_frontier.buildingCorners").split(",")).mapToInt(Integer::parseInt).toArray();
            RuinSourceWriter.extractBuilding(Path.of(world),corners,System.getProperty("ashen_frontier.buildingFront"),
                    System.getProperty("ashen_frontier.buildingName"),
                    Path.of(System.getProperty("ashen_frontier.buildingOutput")));
        }
        String config = System.getProperty("ashen_frontier.structureConfig", "");
        if (!config.isBlank()) new StructureConverter(event.getLookupProvider().join()).convert(Path.of(config));
        String fixtures = System.getProperty("ashen_frontier.structureFixtures", "");
        if (!fixtures.isBlank()) FixtureWriter.write(Path.of(fixtures));
        String ruins = System.getProperty("ashen_frontier.ruinAuthoring", "");
        if (!ruins.isBlank()) RuinSourceWriter.write(Path.of(ruins),
                Path.of(System.getProperty("ashen_frontier.ruinOutput")), event.getLookupProvider().join());
        String major = System.getProperty("ashen_frontier.majorFacilities", "");
        if (!major.isBlank()) MajorFacilityAuthor.write(Path.of(major), event.getLookupProvider().join());
        String placement = System.getProperty("ashen_frontier.ruinPlacement", "");
        if (!placement.isBlank()) RuinPlacementAuthor.write(Path.of(placement), event.getLookupProvider().join());
    }
}
