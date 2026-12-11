package io.github.rs0325.ashenfrontier.core.recipe;

import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * JEI / EMI 任意導入時のみ製法参照画面を開くクライアント用フック。
 * 未導入環境では何も登録されず安全に無視される。
 */
public final class RecipeViewerBridge {
    private static final List<Predicate<ItemStack>> OPENERS = new CopyOnWriteArrayList<>();

    private RecipeViewerBridge() {}

    /** 製法参照ハンドラを登録する。重複登録は呼び出し側で避けるか再登録時に置き換える。 */
    public static void registerOpener(Predicate<ItemStack> opener) {
        if (opener != null && !OPENERS.contains(opener)) {
            OPENERS.add(opener);
        }
    }

    public static boolean isAvailable() {
        return !OPENERS.isEmpty();
    }

    /** 指定アイテムの製法画面を開く。開けた場合は {@code true} を返す。 */
    public static boolean openRecipes(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        for (Predicate<ItemStack> opener : OPENERS) {
            if (opener.test(stack)) return true;
        }
        return false;
    }
}
