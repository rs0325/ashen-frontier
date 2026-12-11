package io.github.rs0325.ashenfrontier.core.mixin;

import io.github.rs0325.ashenfrontier.core.recipe.ResearchGatedRecipe;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.RecipeCraftingHolder;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** クラフティング結果スロットへの設定前に ResearchGatedRecipe の研究解放条件を強制する。 */
@Mixin(RecipeCraftingHolder.class)
public interface RecipeCraftingHolderMixin {
    @Inject(method = "setRecipeUsed(Lnet/minecraft/world/level/Level;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/item/crafting/RecipeHolder;)Z",
            at = @At("HEAD"), cancellable = true)
    private void ashenFrontier$checkResearch(Level level, ServerPlayer player, RecipeHolder<?> recipe,
                                             CallbackInfoReturnable<Boolean> cir) {
        if (recipe.value() instanceof ResearchGatedRecipe gated) {
            var required = gated.requiredResearch();
            if (required.isPresent() && !ResearchManager.isUnlocked(player, required.get())) {
                cir.setReturnValue(false);
            }
        }
    }
}
