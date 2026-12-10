package io.github.rs0325.ashenfrontier.core.catalog;

import com.mojang.serialization.Codec;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 素材の品質と追加自由水。混合・浄化・精製による変更は担当ドメインが決める。 */
public final class NatureProperties {
    private static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(AshenFrontierCore.NAMESPACE);
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<ResourceLocation>> QUALITY = COMPONENTS.registerComponentType(
            "quality_profile", builder -> builder.persistent(ResourceLocation.CODEC).networkSynchronized(ResourceLocation.STREAM_CODEC));

    /** アイテム1個へ付着した追加自由水kg。加工時に消費個数と製品質量で配分する。 */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Double>> MOISTURE = COMPONENTS.registerComponentType(
            "moisture_kg", builder -> builder.persistent(Codec.doubleRange(0, Double.MAX_VALUE)).networkSynchronized(ByteBufCodecs.DOUBLE));

    /** 氷アイテム1個の水相当mg。素材本体の質量へ加算する自由水/容器内容ではない。 */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Long>> ICE_WATER_MG = COMPONENTS.registerComponentType(
            "ice_water_mg", builder -> builder.persistent(Codec.LONG.validate(v -> v >= 1 && v <= 1_000_000L ? com.mojang.serialization.DataResult.success(v) : com.mojang.serialization.DataResult.error(() -> "氷の水相当量が範囲外です"))).networkSynchronized(ByteBufCodecs.VAR_LONG));

    /** 蒸留後の濃縮残水バッチ状態。既存水質を保ったまま飲用・再投入を禁止する。 */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Boolean>> CONCENTRATED_RESIDUE = COMPONENTS.registerComponentType(
            "concentrated_residue", builder -> builder.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));

    private NatureProperties() {}

    public static void register(IEventBus bus) {
        COMPONENTS.register(bus);
    }

    /** sourceのFluidStackを標準容量単位mBで作る。容器のkgとの換算には別途密度が必要。 */
    public static FluidStack fluidStack(String id, int amount) {
        var stack = new FluidStack(NatureContent.fluids().get(id).source().get(), amount);
        stack.set(QUALITY, AshenFrontierCore.id(id));
        return stack;
    }
}
