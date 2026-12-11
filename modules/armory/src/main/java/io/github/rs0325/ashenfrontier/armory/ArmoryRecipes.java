package io.github.rs0325.ashenfrontier.armory;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentProfile;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentWear;
import io.github.rs0325.ashenfrontier.core.recipe.ProcessingStation;
import io.github.rs0325.ashenfrontier.core.recipe.ResearchGatedRecipe;
import io.github.rs0325.ashenfrontier.primitive.PrimitiveContent;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Optional;

/** 2x2即時組立（カートリッジ式マスク・カートリッジ交換・軽量/標準衣類補修）。すべて乾燥素材必須。 */
public final class ArmoryRecipes {
    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, AshenFrontierCore.NAMESPACE);

    public static final DeferredHolder<RecipeSerializer<?>, RecipeSerializer<DryAssembly>> DRY_ASSEMBLY =
            SERIALIZERS.register("armory_dry_assembly", () -> new RecipeSerializer<>() {
                private final MapCodec<DryAssembly> codec = RecordCodecBuilder.mapCodec(i -> i.group(
                        new ShapelessRecipe.Serializer().codec().forGetter(r -> r),
                        ResourceLocation.CODEC.optionalFieldOf("research").forGetter(DryAssembly::requiredResearch)
                ).apply(i, DryAssembly::new));
                private final StreamCodec<RegistryFriendlyByteBuf, DryAssembly> streamCodec = StreamCodec.composite(
                        ShapelessRecipe.Serializer.STREAM_CODEC, r -> r,
                        ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC), DryAssembly::requiredResearch,
                        DryAssembly::new);

                @Override
                public MapCodec<DryAssembly> codec() {
                    return codec;
                }

                @Override
                public StreamCodec<RegistryFriendlyByteBuf, DryAssembly> streamCodec() {
                    return streamCodec;
                }
            });

    public static final DeferredHolder<RecipeSerializer<?>, RecipeSerializer<CartridgeReplacement>> CARTRIDGE_REPLACEMENT =
            SERIALIZERS.register("cartridge_replacement",
                    () -> new SimpleCraftingRecipeSerializer<>(CartridgeReplacement::new));

    public static final DeferredHolder<RecipeSerializer<?>, RecipeSerializer<ClothingRepairLight>> REPAIR_LIGHT =
            SERIALIZERS.register("clothing_repair_light",
                    () -> new SimpleCraftingRecipeSerializer<>(ClothingRepairLight::new));

    public static final DeferredHolder<RecipeSerializer<?>, RecipeSerializer<ClothingRepairStandard>> REPAIR_STANDARD =
            SERIALIZERS.register("clothing_repair_standard",
                    () -> new SimpleCraftingRecipeSerializer<>(ClothingRepairStandard::new));

    private ArmoryRecipes() {}

    public static void register(IEventBus bus) {
        SERIALIZERS.register(bus);
    }

    private static boolean isDry(ItemStack stack) {
        return stack.getOrDefault(NatureProperties.MOISTURE.get(), 0.0) == 0.0;
    }

    private static boolean isWorn(ItemStack stack) {
        var wear = stack.get(ItemProperties.WEAR);
        return wear != null && wear.value() > 0.0;
    }

    private static final class DryAssembly extends ShapelessRecipe implements ResearchGatedRecipe {
        private final Optional<ResourceLocation> research;

        private DryAssembly(ShapelessRecipe recipe, Optional<ResourceLocation> research) {
            super(recipe.getGroup(), recipe.category(), recipe.getResultItem(RegistryAccess.EMPTY), recipe.getIngredients());
            this.research = research;
        }

        @Override
        public Optional<ResourceLocation> requiredResearch() {
            return research;
        }

        @Override
        public RecipeSerializer<?> getSerializer() {
            return DRY_ASSEMBLY.get();
        }

        @Override
        public boolean matches(CraftingInput input, Level level) {
            return super.matches(input, level) && input.items().stream().allMatch(s -> s.isEmpty() || isDry(s));
        }

        @Override
        public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
            ItemStack output = super.assemble(input, registries);
            for (ItemStack source : input.items()) {
                if (source.isEmpty()) continue;
                if (source.has(ItemProperties.CONTAMINATION) || source.has(ItemProperties.RADIOACTIVITY)) {
                    ProcessingStation.inherit(source, output);
                }
            }
            return output;
        }
    }

    /** 使用済み cartridge_respirator ＋ 新品 filter_cartridge 1個 → 上限低下なく 0 / 240 へ復帰。 */
    private static final class CartridgeReplacement extends CustomRecipe {
        private CartridgeReplacement(CraftingBookCategory category) {
            super(category);
        }

        @Override
        public boolean matches(CraftingInput input, Level level) {
            return findRespirator(input) != null;
        }

        @Override
        public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
            ItemStack respirator = findRespirator(input);
            if (respirator == null) return ItemStack.EMPTY;
            double max = EquipmentProfile.get(respirator).map(EquipmentProfile::initialWearMax).orElse(240.0);
            ItemStack result = respirator.copyWithCount(1);
            result.set(ItemProperties.WEAR, ItemProperties.Wear.of(0.0, max));
            return result;
        }

        @Override
        public boolean canCraftInDimensions(int width, int height) {
            return width * height >= 2;
        }

        @Override
        public RecipeSerializer<?> getSerializer() {
            return CARTRIDGE_REPLACEMENT.get();
        }

        private static ItemStack findRespirator(CraftingInput input) {
            ItemStack respirator = null;
            int cartridges = 0;
            for (ItemStack stack : input.items()) {
                if (stack.isEmpty()) continue;
                if (!isDry(stack)) return null;
                if (stack.is(ArmoryContent.item("cartridge_respirator"))) {
                    if (respirator != null || !isWorn(stack)) return null;
                    respirator = stack;
                } else if (stack.is(RelicContent.item("filter_cartridge"))) {
                    cartridges++;
                } else {
                    return null;
                }
            }
            return respirator != null && cartridges == 1 ? respirator : null;
        }
    }

    private abstract static class ClothingRepairRecipe extends CustomRecipe {
        protected ClothingRepairRecipe(CraftingBookCategory category) {
            super(category);
        }

        protected abstract ItemStack findTarget(CraftingInput input);

        @Override
        public boolean matches(CraftingInput input, Level level) {
            return findTarget(input) != null;
        }

        @Override
        public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
            ItemStack target = findTarget(input);
            if (target == null) return ItemStack.EMPTY;
            var profile = EquipmentProfile.get(target).orElse(null);
            if (profile == null) return ItemStack.EMPTY;
            ItemStack result = target.copyWithCount(1);
            result.set(ItemProperties.WEAR, EquipmentWear.repaired(target.get(ItemProperties.WEAR), profile.initialWearMax()));
            return result;
        }

        @Override
        public boolean canCraftInDimensions(int width, int height) {
            return width * height >= 3;
        }
    }

    /** 軽量装備（<0.7 kg、RepairCategory.LIGHT）＋ 乾燥 cordage ×2 → wear=0、maximum -10% M0（下限30%）。 */
    private static final class ClothingRepairLight extends ClothingRepairRecipe {
        private ClothingRepairLight(CraftingBookCategory category) {
            super(category);
        }

        @Override
        public RecipeSerializer<?> getSerializer() {
            return REPAIR_LIGHT.get();
        }

        @Override
        protected ItemStack findTarget(CraftingInput input) {
            ItemStack equipment = null;
            int cordage = 0;
            for (ItemStack stack : input.items()) {
                if (stack.isEmpty()) continue;
                if (!isDry(stack)) return null;
                if (stack.is(PrimitiveContent.item("cordage"))) {
                    cordage++;
                } else if (EquipmentProfile.get(stack)
                        .filter(p -> p.repairCategory() == EquipmentProfile.RepairCategory.LIGHT).isPresent()) {
                    if (equipment != null || !isWorn(stack)) return null;
                    equipment = stack;
                } else {
                    return null;
                }
            }
            return equipment != null && cordage == 2 ? equipment : null;
        }
    }

    /** 標準装備（>=0.7 kg、RepairCategory.STANDARD）＋ 乾燥 fiber_cloth/salvaged_cloth ×1 ＋ 乾燥 cordage ×1。 */
    private static final class ClothingRepairStandard extends ClothingRepairRecipe {
        private ClothingRepairStandard(CraftingBookCategory category) {
            super(category);
        }

        @Override
        public RecipeSerializer<?> getSerializer() {
            return REPAIR_STANDARD.get();
        }

        @Override
        protected ItemStack findTarget(CraftingInput input) {
            ItemStack equipment = null;
            int cloth = 0;
            int cordage = 0;
            for (ItemStack stack : input.items()) {
                if (stack.isEmpty()) continue;
                if (!isDry(stack)) return null;
                if (stack.is(PrimitiveContent.item("cordage"))) {
                    cordage++;
                } else if (stack.is(PrimitiveContent.item("fiber_cloth"))
                        || stack.is(RelicContent.item("salvaged_cloth"))) {
                    cloth++;
                } else if (EquipmentProfile.get(stack)
                        .filter(p -> p.repairCategory() == EquipmentProfile.RepairCategory.STANDARD).isPresent()) {
                    if (equipment != null || !isWorn(stack)) return null;
                    equipment = stack;
                } else {
                    return null;
                }
            }
            return equipment != null && cloth == 1 && cordage == 1 ? equipment : null;
        }
    }
}
