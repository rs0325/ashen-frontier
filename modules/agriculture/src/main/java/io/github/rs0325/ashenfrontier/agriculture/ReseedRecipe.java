package io.github.rs0325.ashenfrontier.agriculture;

import com.mojang.serialization.MapCodec;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 大麦・大豆の再播種レシピ。腐敗・明示汚染・放射能が付いた収穫物から清浄種子へ変換することを拒否する。
 */
public final class ReseedRecipe extends ShapelessRecipe {
    private static final double MAX_RESEED_ROT_SECONDS = 20.0 * CropSpecies.SECONDS_PER_GAME_DAY;
    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, AshenFrontierCore.NAMESPACE);
    public static final DeferredHolder<RecipeSerializer<?>, RecipeSerializer<ReseedRecipe>> SERIALIZER =
            SERIALIZERS.register("reseed", () -> new RecipeSerializer<>() {
                @Override
                public MapCodec<ReseedRecipe> codec() {
                    return new ShapelessRecipe.Serializer().codec().xmap(ReseedRecipe::new, recipe -> recipe);
                }

                @Override
                public StreamCodec<RegistryFriendlyByteBuf, ReseedRecipe> streamCodec() {
                    return new ShapelessRecipe.Serializer().streamCodec().map(ReseedRecipe::new, recipe -> recipe);
                }
            });

    private ReseedRecipe(ShapelessRecipe base) {
        super(base.getGroup(), base.category(), base.getResultItem(null), base.getIngredients());
    }

    public static void register(IEventBus bus) {
        SERIALIZERS.register(bus);
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return SERIALIZER.get();
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        if (!super.matches(input, level)) return false;
        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty()) continue;
            var rot = stack.get(ItemProperties.ROT.get());
            if (rot != null && rot.referenceSeconds() >= MAX_RESEED_ROT_SECONDS) return false;
            var cont = stack.get(ItemProperties.CONTAMINATION.get());
            if (cont != null && cont.amounts().values().stream().anyMatch(v -> v > 0)) return false;
            var rad = stack.get(ItemProperties.RADIOACTIVITY.get());
            if (rad != null && rad.becquerels() > 0) return false;
        }
        return true;
    }
}
