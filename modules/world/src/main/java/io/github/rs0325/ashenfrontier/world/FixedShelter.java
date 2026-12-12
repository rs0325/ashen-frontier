package io.github.rs0325.ashenfrontier.world;

import io.github.rs0325.ashenfrontier.core.SoilContamination;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.shelter.Shelter;
import io.github.rs0325.ashenfrontier.core.shelter.StarterPackage;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** earth_002のシェルター。配置・共有在庫と、coreへの位置の引渡しだけを扱う。 */
public final class FixedShelter {
    private FixedShelter() {}
    private static final class Data { static final JsonObject VALUE=read(); }
    static JsonObject data() { return Data.VALUE; }
    private static JsonObject read() {
        try (var stream = FixedShelter.class.getResourceAsStream("/data/ashen_frontier/structures/earth_002/shelter.json")) {
            if (stream == null) throw new IllegalStateException("シェルターの配置がありません");
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (java.io.IOException e) { throw new IllegalStateException("シェルターの配置を読めません", e); }
    }
    static BlockPos position(JsonObject data, String key) {
        var p = data.getAsJsonArray(key);
        return new BlockPos(p.get(0).getAsInt(), p.get(1).getAsInt(), p.get(2).getAsInt());
    }
    public static Shelter.Location location(ServerLevel level) {
        if (!(level.getChunkSource().getGenerator() instanceof FixedMapChunkGenerator fixed)
                || !fixed.mapVersion().isPreview()) return null;
        var doc = data();
        return new Shelter.Location(fixed.mapVersion().mapVersion(), fixed.mapVersion().manifestHash(),
                position(doc,"spawn_xyz"),position(doc,"supplies_xyz"),position(doc,"documents_xyz"));
    }
    public static final double SHELTER_SAFE_ZONE_RADIUS = 64.0;

    static BlockPos spawn() { return position(data(),"spawn_xyz"); }

    /** 初期シェルター保護域（スポーン・地上入口・P1栽培室から半径64m以内）ならtrue。 */
    static boolean isProtectedSafeZone(ServerLevel level, BlockPos pos) {
        if (location(level) == null) return false;
        var doc = data();
        if (withinHorizontalRadius(pos, position(doc, "spawn_xyz"), SHELTER_SAFE_ZONE_RADIUS)) return true;
        if (withinHorizontalRadius(pos, position(doc, "surface_entrance_xyz"), SHELTER_SAFE_ZONE_RADIUS)) return true;
        var crop = doc.getAsJsonArray("crop_soil_bounds");
        int minX = crop.get(0).getAsInt(), minZ = crop.get(2).getAsInt();
        int maxX = crop.get(3).getAsInt(), maxZ = crop.get(5).getAsInt();
        double clampedX = Math.clamp(pos.getX(), minX, maxX);
        double clampedZ = Math.clamp(pos.getZ(), minZ, maxZ);
        double dx = pos.getX() - clampedX;
        double dz = pos.getZ() - clampedZ;
        return dx * dx + dz * dz <= SHELTER_SAFE_ZONE_RADIUS * SHELTER_SAFE_ZONE_RADIUS;
    }

    private static boolean withinHorizontalRadius(BlockPos pos, BlockPos center, double radius) {
        double dx = pos.getX() - center.getX();
        double dz = pos.getZ() - center.getZ();
        return dx * dx + dz * dz <= radius * radius;
    }

    /** 固定シェルターの地上入口座標（earth_002 正本定義）を返す。 */
    public static BlockPos surfaceEntrance() { return position(data(), "surface_entrance_xyz"); }
    /** 固定シェルターの共有水チェスト座標（earth_002 正本定義）を返す。 */
    public static BlockPos sharedWater() { return position(data(), "shared_water_xyz"); }

    /**
     * 固定シェルターの共有水在庫（336 kg）と確認済み初期栽培床（16面）を初回のみ初期化する。
     * <p>前提: {@code level} が {@code earth_002} 固定マップであること（それ以外は何もしない）。
     * 副作用: {@link ShelterSoil} に初期化済み印と栽培床の根由来を記録し、共有水チェストへ配布物を配置する（冪等）。
     */
    public static void initialize(ServerLevel level) {
        var location = location(level);
        if (location == null) return;
        var saved = ShelterSoil.get(level);
        if (saved.initialized()) return;
        var doc = data();
        var at = position(doc,"shared_water_xyz");
        level.getChunkAt(at);
        if (!(level.getBlockEntity(at) instanceof Container chest) || !chest.isEmpty())
            throw new IllegalStateException("共有水の未初期化容器が配置と一致しません: " + at);
        var water = StarterPackage.data().items().stream().filter(e -> e.key().equals("water")).findFirst().orElseThrow();
        int remaining = doc.get("shared_water_kg").getAsInt();
        for (int slot = 0; remaining > 0 && slot < chest.getContainerSize(); slot++) {
            var stack = StarterPackage.issue(water, location, new UUID(0,0), level.getGameTime());
            int count = Math.min(remaining,stack.getMaxStackSize());
            stack.setCount(count);chest.setItem(slot,stack);remaining-=count;
        }
        if (remaining != 0) throw new IllegalStateException("共有水が収納できません");
        chest.setChanged();
        for (int x=-6680;x< -6676;x++)for(int z=-8198;z< -8194;z++) {
            var soil = new BlockPos(x,83,z);
            level.getChunkAt(soil);
            if (!level.getBlockState(soil).is(NatureContent.block("fertile_soil")))
                throw new IllegalStateException("初期栽培床が不一致です: " + soil);
            var value = BlockContamination.get(level,soil).orElseThrow();
            if (!value.stages().equals(SoilContamination.Stages.CLEAN))
                throw new IllegalStateException("初期栽培床の汚染を確認できません: " + soil);
            saved.put(soil,new FoodOrigin(location.mapVersion(),location.manifest(),"shelter_food_soil",
                    UUID.nameUUIDFromBytes((location.mapVersion()+"/shelter_food_soil").getBytes(StandardCharsets.UTF_8)),FoodOrigin.State.CONFIRMED));
        }
        saved.initialize();
    }
}
