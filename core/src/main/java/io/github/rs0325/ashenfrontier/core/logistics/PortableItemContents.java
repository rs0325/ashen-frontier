package io.github.rs0325.ashenfrontier.core.logistics;

import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * 携帯運搬容器（木製運搬箱など）の内部アイテムを、放射線監視などのcore/下流モジュールから
 * 循環依存なしで透過走査するための最小内部フック。外部Capabilityは公開しない。
 */
public final class PortableItemContents {
    private record Extractor(Predicate<ItemStack> matcher, Function<ItemStack, List<ItemStack>> extractor) {}

    private static final List<Extractor> EXTRACTORS = new CopyOnWriteArrayList<>();

    private PortableItemContents() {}

    /** 指定アイテムから内部スタック一覧を取り出す抽出器を登録する。返却ハンドルをcloseすると解除できる。 */
    public static AutoCloseable register(Predicate<ItemStack> matcher, Function<ItemStack, List<ItemStack>> extractor) {
        Extractor entry = new Extractor(matcher, extractor);
        EXTRACTORS.add(entry);
        return () -> EXTRACTORS.remove(entry);
    }

    /** 容器スタックに格納されている非空アイテム一覧を返す（非容器または空なら空リスト）。 */
    public static List<ItemStack> contents(ItemStack stack) {
        if (stack.isEmpty() || EXTRACTORS.isEmpty()) return List.of();
        for (Extractor entry : EXTRACTORS) {
            if (entry.matcher().test(stack)) {
                List<ItemStack> raw = entry.extractor().apply(stack);
                if (raw == null || raw.isEmpty()) return List.of();
                List<ItemStack> filtered = new ArrayList<>(raw.size());
                for (ItemStack inner : raw) {
                    if (inner != null && !inner.isEmpty()) {
                        filtered.add(inner);
                    }
                }
                return filtered.isEmpty() ? List.of() : List.copyOf(filtered);
            }
        }
        return List.of();
    }
}
