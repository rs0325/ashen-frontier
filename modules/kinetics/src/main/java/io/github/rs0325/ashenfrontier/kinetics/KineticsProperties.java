package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** kinetics固有のアイテムデータコンポーネント。 */
public final class KineticsProperties {
    private static final DeferredRegister<DataComponentType<?>> COMPONENTS =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, AshenFrontierCore.NAMESPACE);

    /** woven_beltでプーリー間を接続する際の1点目座標。 */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<BlockPos>> BELT_ANCHOR =
            COMPONENTS.register("belt_anchor", () -> DataComponentType.<BlockPos>builder()
                    .persistent(BlockPos.CODEC)
                    .networkSynchronized(BlockPos.STREAM_CODEC)
                    .build());

    private KineticsProperties() {}

    public static void register(IEventBus bus) {
        COMPONENTS.register(bus);
    }
}
