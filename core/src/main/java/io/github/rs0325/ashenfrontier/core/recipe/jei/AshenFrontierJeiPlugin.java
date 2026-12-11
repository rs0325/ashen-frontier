package io.github.rs0325.ashenfrontier.core.recipe.jei;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.guide.GuideEntry;
import io.github.rs0325.ashenfrontier.core.guide.GuideFormatter;
import io.github.rs0325.ashenfrontier.core.guide.GuideRegistry;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.core.recipe.RecipeTypeRegistry;
import io.github.rs0325.ashenfrontier.core.recipe.RecipeViewerBridge;
import io.github.rs0325.ashenfrontier.core.vanilla.RemovedItems;
import io.github.rs0325.ashenfrontier.core.catalog.RelicCatalog;
import net.minecraft.core.registries.BuiltInRegistries;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@JeiPlugin
public final class AshenFrontierJeiPlugin implements IModPlugin {
    private static volatile IJeiRuntime activeRuntime;
    private static boolean bridgeRegistered;
    private final Map<ResourceLocation, RecipeType<CommonRecipe>> types = new LinkedHashMap<>();

    @Override
    public ResourceLocation getPluginUid() {
        return AshenFrontierCore.id("jei_plugin");
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        activeRuntime = runtime;
        if (!bridgeRegistered) {
            bridgeRegistered = true;
            RecipeViewerBridge.registerOpener(stack -> {
                IJeiRuntime current = activeRuntime;
                if (current == null || stack.isEmpty()) return false;
                var focus = current.getJeiHelpers().getFocusFactory()
                        .createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, stack.copyWithCount(1));
                current.getRecipesGui().show(focus);
                return true;
            });
        }
        runtime.getIngredientManager().removeIngredientsAtRuntime(VanillaTypes.ITEM_STACK,
                runtime.getIngredientManager().getAllIngredients(VanillaTypes.ITEM_STACK).stream()
                        .filter(RemovedItems::isRemoved)
                        .toList());
        runtime.getIngredientManager().removeIngredientsAtRuntime(VanillaTypes.ITEM_STACK,
                runtime.getIngredientManager().getAllIngredients(VanillaTypes.ITEM_STACK).stream()
                        .filter(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals("ashen_frontier")
                                && RelicCatalog.isLegacy(BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath())).toList());
    }

    @Override
    public void onRuntimeUnavailable() {
        activeRuntime = null;
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        var gui = registration.getJeiHelpers().getGuiHelper();
        RecipeTypeRegistry.registeredTypes().keySet().forEach(id -> {
            JeiRecipeCategory category = new JeiRecipeCategory(id, gui);
            types.put(id, category.getRecipeType());
            registration.addRecipeCategories(category);
        });
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        types.forEach((id, jeiType) -> registration.addRecipes(jeiType,
                level.getRecipeManager().getAllRecipesFor(RecipeTypeRegistry.type(id))
                        .stream().map(holder -> holder.value()).toList()));
        for (GuideEntry entry : GuideRegistry.all()) {
            List<ItemStack> stacks = new ArrayList<>();
            for (String itemId : entry.items()) {
                ResourceLocation loc = ResourceLocation.tryParse(itemId);
                if (loc == null || !BuiltInRegistries.ITEM.containsKey(loc)) continue;
                Item item = BuiltInRegistries.ITEM.get(loc);
                if (item != Items.AIR) stacks.add(new ItemStack(item));
            }
            if (stacks.isEmpty()) continue;
            Component[] info = GuideFormatter.buildRecipeViewerInfo(entry).toArray(Component[]::new);
            if (info.length > 0) {
                registration.addIngredientInfo(stacks, VanillaTypes.ITEM_STACK, info);
            }
        }
    }
}
