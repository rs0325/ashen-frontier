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
        String nbt=System.getProperty("ashen_frontier.buildingNbt","");
        if(!world.isBlank()&&!nbt.isBlank()) {
            throw new IllegalArgumentException("buildingWorldとbuildingNbtは同時に指定できません");
        }
        if(!world.isBlank()||!nbt.isBlank()) {
            String front=System.getProperty("ashen_frontier.buildingFront","");
            String name=System.getProperty("ashen_frontier.buildingName","");
            String kind=System.getProperty("ashen_frontier.buildingKind","");
            String damage=System.getProperty("ashen_frontier.buildingDamage","");
            Path output=Path.of(System.getProperty("ashen_frontier.buildingOutput"));
            if(!world.isBlank()) {
                String cornersRaw=System.getProperty("ashen_frontier.buildingCorners","");
                int[] corners=cornersRaw.isBlank()?new int[0]
                        :java.util.Arrays.stream(cornersRaw.split(",")).mapToInt(Integer::parseInt).toArray();
                RuinSourceWriter.extractBuilding(Path.of(world),corners,front,name,output,kind,damage);
            } else {
                RuinSourceWriter.importBuildingNbt(Path.of(nbt),front,name,output,kind,damage);
            }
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
        String modular = System.getProperty("ashen_frontier.modularRuinConfig", "");
        if (!modular.isBlank()) ModularRuinGenerator.generate(Path.of(modular), event.getLookupProvider().join());
    }
}
