package io.github.rs0325.ashenfrontier.fauna;

import io.github.rs0325.ashenfrontier.fauna.FaunaSpawnRules.Species;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * チャンクアンロード中の個体も含めて地域別の同時上限（野犬4・ブタ3）を維持する最小個体台帳。
 * 死亡・デスポーン・明示破棄時にのみ登録解除し、チャンクアンロード時は維持する。
 */
public final class FaunaPopulationData extends SavedData {
    public static final String ID = "ashen_frontier_fauna_population";

    public record Entry(Species species, int regionId) {}

    private final Map<UUID, Entry> entries = new HashMap<>();

    public static FaunaPopulationData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new Factory<>(FaunaPopulationData::new, FaunaPopulationData::load, null), ID);
    }

    public void register(UUID id, Species species, int regionId) {
        if (regionId <= 0) return;
        Entry next = new Entry(species, regionId);
        if (!next.equals(entries.put(id, next))) {
            setDirty();
        }
    }

    public void unregister(UUID id) {
        if (entries.remove(id) != null) {
            setDirty();
        }
    }

    public int count(Species species, int regionId, Set<UUID> alreadyCounted) {
        if (regionId <= 0) return 0;
        int total = 0;
        for (var e : entries.entrySet()) {
            Entry value = e.getValue();
            if (value.species() == species && value.regionId() == regionId && !alreadyCounted.contains(e.getKey())) {
                total++;
            }
        }
        return total;
    }

    public void clear() {
        if (!entries.isEmpty()) {
            entries.clear();
            setDirty();
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (var e : entries.entrySet()) {
            CompoundTag row = new CompoundTag();
            row.putUUID("id", e.getKey());
            row.putString("species", e.getValue().species().name());
            row.putInt("region", e.getValue().regionId());
            list.add(row);
        }
        tag.put("entries", list);
        return tag;
    }

    public static FaunaPopulationData load(CompoundTag tag, HolderLookup.Provider registries) {
        FaunaPopulationData data = new FaunaPopulationData();
        ListTag list = tag.getList("entries", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag row = list.getCompound(i);
            if (!row.hasUUID("id")) continue;
            int region = row.getInt("region");
            if (region <= 0) continue;
            try {
                Species species = Species.valueOf(row.getString("species"));
                data.entries.put(row.getUUID("id"), new Entry(species, region));
            } catch (IllegalArgumentException ignored) {
                // 未知の種名行は無視する
            }
        }
        return data;
    }
}
