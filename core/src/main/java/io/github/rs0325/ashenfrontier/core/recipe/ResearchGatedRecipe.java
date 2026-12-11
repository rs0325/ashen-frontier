package io.github.rs0325.ashenfrontier.core.recipe;

import net.minecraft.resources.ResourceLocation;

import java.util.Optional;

/** 2x2/3x3クラフティングレシピに研究解放条件を課すための契約。 */
public interface ResearchGatedRecipe {
    Optional<ResourceLocation> requiredResearch();
}
