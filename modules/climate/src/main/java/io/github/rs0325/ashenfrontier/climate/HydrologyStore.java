package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.core.water.WaterSourceKey;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 水源別の1 mg未満涵養端数と最終確定tickを保持するSavedData。
 * 水量の正本はcoreのWaterSourcesにあり、本書は端数繰越のみを所有する。
 */
final class HydrologyStore extends SavedData {
    static final String ID = "ashen_frontier_hydrology";
    static final int FORMAT = 1;

    record Entry(BigDecimal remainderMg, long lastCommittedTick) {
        Entry {
            Objects.requireNonNull(remainderMg);
            if (remainderMg.signum() < 0 || remainderMg.compareTo(BigDecimal.ONE) >= 0 || lastCommittedTick < 0)
                throw new IllegalArgumentException("水文端数レコードが不正です");
        }
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();

    HydrologyStore() {}

    static HydrologyStore get(ServerLevel level) {
        var factory = new Factory<>(HydrologyStore::new, (tag, registries) -> load(tag), null);
        return level.getDataStorage().computeIfAbsent(factory, ID);
    }

    BigDecimal remainder(WaterSourceKey key) {
        Entry entry = entries.get(HydrologyModel.storageKey(key));
        return entry == null ? BigDecimal.ZERO : entry.remainderMg();
    }

    long lastCommittedTick(WaterSourceKey key) {
        Entry entry = entries.get(HydrologyModel.storageKey(key));
        return entry == null ? -1L : entry.lastCommittedTick();
    }

    void commit(WaterSourceKey key, BigDecimal nextRemainderMg, long toTick) {
        entries.put(HydrologyModel.storageKey(key), new Entry(nextRemainderMg, toTick));
        setDirty();
    }

    static void verify(CompoundTag tag) {
        load(tag);
    }

    static HydrologyStore load(CompoundTag tag) {
        if (tag.getInt("format") != FORMAT)
            throw new IllegalStateException("未知の水文保存形式です: " + tag.getInt("format"));
        if (!(tag.get("sources") instanceof ListTag list)
                || (!list.isEmpty() && list.getElementType() != Tag.TAG_COMPOUND))
            throw new IllegalStateException("水文保存のsources形式が不正です");
        var store = new HydrologyStore();
        for (int i = 0; i < list.size(); i++) {
            var row = list.getCompound(i);
            String key = row.getString("key");
            if (key.isBlank() || store.entries.containsKey(key))
                throw new IllegalStateException("水文保存のキーが不正・重複しています: " + key);
            String remText = row.getString("remainder_mg");
            BigDecimal rem;
            try {
                rem = new BigDecimal(remText);
            } catch (NumberFormatException e) {
                throw new IllegalStateException("水文保存の端数が不正です: " + remText, e);
            }
            long tick = row.getLong("last_committed_tick");
            store.entries.put(key, new Entry(rem, tick));
        }
        return store;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("format", FORMAT);
        var list = new ListTag();
        for (var entry : entries.entrySet()) {
            var row = new CompoundTag();
            row.putString("key", entry.getKey());
            row.putString("remainder_mg", entry.getValue().remainderMg().toPlainString());
            row.putLong("last_committed_tick", entry.getValue().lastCommittedTick());
            list.add(row);
        }
        tag.put("sources", list);
        return tag;
    }
}
