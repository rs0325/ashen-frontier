package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.core.recipe.ProcessingStation;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.UUID;

/** kinetics・logistics 間で共有する修理・木槌摩耗・レシピ開始可否の共通ヘルパー。 */
public final class KineticsHelpers {
    private KineticsHelpers() {}

    /** 木槌のWEAR残量を確認して1摩耗させる（摩耗上限時は拒否してfalse）。 */
    public static boolean consumeMallet(ServerPlayer player, ItemStack mallet) {
        var wear = mallet.get(ItemProperties.WEAR);
        if (wear != null && wear.value() + 1.0 > wear.maximum()) {
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.mallet_worn"), true);
            return false;
        }
        damageMallet(player, mallet);
        return true;
    }

    static boolean consumeBoard(ServerPlayer player) {
        var board = KineticsContent.item("timber_board");
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.is(board) && !s.isEmpty()) {
                s.shrink(1);
                return true;
            }
        }
        return false;
    }

    static void damageMallet(ServerPlayer player, ItemStack mallet) {
        if (player.isCreative()) return;
        var wear = mallet.get(ItemProperties.WEAR);
        if (wear != null) {
            mallet.set(ItemProperties.WEAR,
                    ItemProperties.Wear.of(Math.min(wear.maximum(), wear.value() + 1.0), wear.maximum()));
        }
    }

    static boolean hasOutputRoom(ProcessingStation station, List<ItemStack> products) {
        ItemStack[] sim = new ItemStack[station.outputSlots()];
        for (int i = 0; i < sim.length; i++) sim[i] = station.output(i);
        for (ItemStack product : products) {
            int remaining = product.getCount();
            for (ItemStack s : sim) {
                if (!s.isEmpty() && ItemStack.isSameItemSameComponents(s, product)) {
                    int add = Math.min(remaining, s.getMaxStackSize() - s.getCount());
                    s.grow(add);
                    remaining -= add;
                    if (remaining <= 0) break;
                }
            }
            for (int i = 0; i < sim.length && remaining > 0; i++) {
                if (sim[i].isEmpty()) {
                    int add = Math.min(remaining, product.getMaxStackSize());
                    sim[i] = product.copyWithCount(add);
                    remaining -= add;
                }
            }
            if (remaining > 0) return false;
        }
        return true;
    }

    /** 無人設備の operatorTeamId がレシピの研究条件を満たすか判定する。 */
    static boolean isRecipeResearchUnlocked(ServerLevel level, UUID operatorTeamId, CommonRecipe recipe) {
        var req = recipe.conditions().research();
        if (req.isEmpty()) return true;
        return operatorTeamId != null && ResearchManager.isUnlocked(level.getServer(), operatorTeamId, req.get());
    }

    /** レシピが乾燥入力を要求する場合、照合した全スロットが moisture_kg == 0 であるか判定する。 */
    static boolean satisfiesDryInputs(ProcessingStation station, CommonRecipe recipe, int[] matchedSlots) {
        if (!recipe.processing().requireDryInputs()) return true;
        for (int slot : matchedSlots) {
            if (station.input(slot).getOrDefault(NatureProperties.MOISTURE.get(), 0.0) > 0.0) {
                return false;
            }
        }
        return true;
    }
}
