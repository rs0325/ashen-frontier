package io.github.rs0325.ashenfrontier.armory;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.primitive.KnappingSurfaceEntity;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.Set;

/** 防寒・防護縫製研究の条件種別登録と台石加工完了フック。 */
public final class ArmoryActions {
    private static final Set<String> BASIC_CLOTHING_IDS = Set.of(
            "fiber_tunic", "fiber_trousers", "fiber_boots", "fiber_rain_cape");

    private ArmoryActions() {}

    public static void register() {
        ResearchManager.registerConditionType(AshenFrontierCore.id("armory_crafting"),
                (player, id) -> id.equals("basic_clothing"));
        KnappingSurfaceEntity.addFinishListener((player, output) -> {
            String path = BuiltInRegistries.ITEM.getKey(output.getItem()).getPath();
            if (BASIC_CLOTHING_IDS.contains(path)) {
                ResearchManager.report(player, AshenFrontierCore.id("armory_crafting"), "basic_clothing");
            }
        });
    }
}
