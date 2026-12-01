package io.github.rs0325.ashenfrontier.core.shelter;

import java.util.Set;
import com.google.gson.Gson;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodEvidence;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/** 建物lootから独立した固定配布表。新しい版は受領キーも分ける。 */
public record StarterPackage(int version, List<Entry> items) {
    public record Entry(String key, String item, int count, String species, String document) {}
    private static final StarterPackage DATA = read();

    public StarterPackage {
        items = List.copyOf(items);
        if (version < 1 || items.isEmpty() || items.size() > 27
                || items.stream().map(Entry::key).distinct().count() != items.size()
                || items.stream().anyMatch(e -> e.count() < 1 || e.count() > 64))
            throw new IllegalArgumentException("初期配布表が不正です");
    }

    private static StarterPackage read() {
        try (var stream = StarterPackage.class.getResourceAsStream(
                "/data/ashen_frontier/shelter/starter-package.json")) {
            if (stream == null) throw new IllegalStateException("初期配布表がありません");
            return new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), StarterPackage.class);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("初期配布表を読めません", e);
        }
    }

    public static StarterPackage data() { return DATA; }

    static ItemStack prototype(Entry entry) {
        ItemStack stack;
        if (entry.document() != null) stack = RelicProperties.document(AshenFrontierCore.id(entry.document()));
        else if (entry.item().equals("sealed_water_container"))
            stack = RelicProperties.container(entry.item(), AshenFrontierCore.id("clean_water"), 1);
        else if (entry.species() != null) {
            stack = new ItemStack(NatureContent.item(entry.item()));
            stack.set(FoodProperties.CROP_SPECIES, AshenFrontierCore.id(entry.species()));
        } else stack = new ItemStack(RelicContent.item(entry.item()));
        return stack;
    }

    /** 受領対象を1個生成する。既に配った食品の保存時計を更新しない。 */
    public static ItemStack issue(Entry entry, Shelter.Location location, UUID player, long now) {
        var stack=prototype(entry);
        String profile = entry.item().equals("sealed_water_container") ? "clean_water" : entry.item();
        if(entry.species()==null&&!Set.of("canned_food","preserved_rations","clean_water").contains(profile))return stack;
        var origin = new FoodOrigin(location.mapVersion(), location.manifest(), profile,
                UUID.nameUUIDFromBytes((player + "/" + DATA.version() + "/" + entry.key()).getBytes(StandardCharsets.UTF_8)),
                FoodOrigin.State.CONFIRMED);
        stack.set(FoodProperties.ORIGIN, origin);
        if (profile.equals("canned_food") || profile.equals("preserved_rations") || profile.equals("clean_water")) {
            stack.set(FoodProperties.EVIDENCE, new FoodEvidence(origin, "ashen_frontier:" + profile,
                    profile.equals("clean_water") ? "water" : profile, true, "ashen_frontier:starter_package", 1));
            if (!profile.equals("clean_water")) stack.set(ItemProperties.ROT, ItemProperties.Rot.of(now, now, 0));
        }
        return stack;
    }
}
