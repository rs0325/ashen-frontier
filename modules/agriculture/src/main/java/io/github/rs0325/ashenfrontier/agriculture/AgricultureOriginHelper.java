package io.github.rs0325.ashenfrontier.agriculture;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodEvidence;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.item.ItemStack;

import java.util.Set;

/** #125の承認派生規則に従う由来・可食証明・NBT直列化ヘルパー。未知の由来を昇格させない。 */
public final class AgricultureOriginHelper {
    private static final Set<String> FOOD_SOIL_PROFILES = Set.of("shelter_food_soil", "expansion_food_soil");
    private static final Set<String> CLEAN_WATER_PROFILES = Set.of("clean_water", "pure_water", "ultrapure_water");
    private static final Set<String> PROHIBITED_WATER = Set.of("contaminated_water", "toxic_water", "polluted_seawater", "concentrated_residue");

    private AgricultureOriginHelper() {}

    public static String path(String id) {
        if (id == null) return "";
        return id.startsWith("ashen_frontier:") ? id.substring("ashen_frontier:".length()) : id;
    }

    public static boolean isProhibitedWater(String qualityPath, FoodOrigin waterOrigin) {
        if (PROHIBITED_WATER.contains(path(qualityPath))) return true;
        return waterOrigin != null && (waterOrigin.state() == FoodOrigin.State.INVALIDATED
                || path(waterOrigin.profile()).equals("concentrated_residue"));
    }

    public static boolean isConfirmedCleanWater(String qualityPath, FoodOrigin waterOrigin, FoodOrigin referenceOrigin) {
        if (waterOrigin == null || waterOrigin.state() != FoodOrigin.State.CONFIRMED) return false;
        String q = path(qualityPath);
        if (!CLEAN_WATER_PROFILES.contains(q) || !path(waterOrigin.profile()).equals(q)) return false;
        if (referenceOrigin != null && (!referenceOrigin.mapVersion().equals(waterOrigin.mapVersion())
                || !referenceOrigin.manifest().equals(waterOrigin.manifest()))) {
            return false;
        }
        return true;
    }

    /** 承認済み食用床から確認済み残渣由来を派生する。条件未満ならnull。 */
    public static FoodOrigin deriveCertifiedResidue(FoodOrigin soilOrigin) {
        if (soilOrigin == null || soilOrigin.state() != FoodOrigin.State.CONFIRMED) return null;
        if (!FOOD_SOIL_PROFILES.contains(path(soilOrigin.profile()))) return null;
        return new FoodOrigin(soilOrigin.mapVersion(), soilOrigin.manifest(),
                "certified_crop_residue", soilOrigin.batch(), FoodOrigin.State.CONFIRMED);
    }

    /** 確認済み残渣から加熱ヒラタケ基質由来を派生する。 */
    public static FoodOrigin deriveHeatedOysterSubstrate(FoodOrigin residueOrigin) {
        if (residueOrigin == null || residueOrigin.state() != FoodOrigin.State.CONFIRMED) return null;
        if (!path(residueOrigin.profile()).equals("certified_crop_residue")) return null;
        return new FoodOrigin(residueOrigin.mapVersion(), residueOrigin.manifest(),
                "heated_oyster_substrate", residueOrigin.batch(), FoodOrigin.State.CONFIRMED);
    }

    /** 確認済み残渣から清浄植物堆肥由来を派生する。 */
    public static FoodOrigin deriveCertifiedCompost(FoodOrigin residueOrigin) {
        if (residueOrigin == null || residueOrigin.state() != FoodOrigin.State.CONFIRMED) return null;
        if (!path(residueOrigin.profile()).equals("certified_crop_residue")) return null;
        return new FoodOrigin(residueOrigin.mapVersion(), residueOrigin.manifest(),
                "certified_plant_compost", residueOrigin.batch(), FoodOrigin.State.CONFIRMED);
    }

    public static boolean isCertifiedCompost(ItemStack stack) {
        var origin = stack.get(FoodProperties.ORIGIN);
        return origin != null && origin.state() == FoodOrigin.State.CONFIRMED
                && path(origin.profile()).equals("certified_plant_compost");
    }

    /** 確認済み床/菌床で得た収穫物へ由来・可食証明・腐敗起点を付与する。 */
    public static void attachHarvestEvidence(ItemStack stack, FoodOrigin bedOrigin, CropSpecies species,
                                             ItemProperties.Rot rot) {
        if (bedOrigin == null || bedOrigin.state() != FoodOrigin.State.CONFIRMED) return;
        stack.set(FoodProperties.ORIGIN, bedOrigin);
        stack.set(FoodProperties.EVIDENCE, new FoodEvidence(
                bedOrigin,
                AshenFrontierCore.NAMESPACE + ":" + species.harvestItemId,
                species.harvestItemId,
                true,
                AshenFrontierCore.NAMESPACE + ":cultivation/" + species.id,
                1
        ));
        if (rot != null) {
            stack.set(ItemProperties.ROT, rot);
        }
    }

    public static void saveOrigin(CompoundTag tag, String key, FoodOrigin origin) {
        if (origin != null) {
            tag.put(key, FoodOrigin.CODEC.encodeStart(NbtOps.INSTANCE, origin).getOrThrow());
        } else {
            tag.remove(key);
        }
    }

    public static FoodOrigin loadOrigin(CompoundTag tag, String key) {
        if (!tag.contains(key)) return null;
        return FoodOrigin.CODEC.parse(NbtOps.INSTANCE, tag.get(key)).result().orElse(null);
    }
}
