package io.github.rs0325.ashenfrontier.core.shelter;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** UUID×配布版の受領済み数量。未受領は未発行の枠で、地面のアイテムにはしない。 */
public final class StarterLedger extends SavedData {
    public static final String ID = "ashen_frontier_starter_packages";
    private final Map<String, Map<String, Integer>> received = new HashMap<>();

    public static StarterLedger get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(StarterLedger::new, StarterLedger::load, null), ID);
    }

    public int received(UUID player, int version, String item) {
        return received.getOrDefault(player + "/" + version, Map.of()).getOrDefault(item, 0);
    }

    boolean register(UUID player,int version) {
        boolean first=received.keySet().stream().noneMatch(key->key.startsWith(player+"/"));
        if(received.putIfAbsent(player+"/"+version,new HashMap<>())==null)setDirty();
        return first;
    }

    void receive(UUID player, int version, String item, int count) {
        if (count <= 0) return;
        received.computeIfAbsent(player + "/" + version, key -> new HashMap<>()).merge(item, count, Integer::sum);
        setDirty();
    }

    public static StarterLedger load(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.getInt("schema") != 1 || !tag.contains("players", Tag.TAG_COMPOUND))
            throw new IllegalStateException("初期配布の保存形式が不正です");
        var result = new StarterLedger();
        var players = tag.getCompound("players");
        for (var key : players.getAllKeys()) {
            if(!players.contains(key,Tag.TAG_COMPOUND))throw new IllegalStateException("初期配布の受領記録が不正です");
            var values = players.getCompound(key);
            var items = new HashMap<String, Integer>();
            for (var id : values.getAllKeys()) {
                if (!values.contains(id, Tag.TAG_INT) || values.getInt(id) < 0)
                    throw new IllegalStateException("初期配布の受領数量が不正です");
                items.put(id, values.getInt(id));
            }
            result.received.put(key, items);
        }
        return result;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema", 1);
        var players = new CompoundTag();
        received.forEach((key, values) -> {
            var items = new CompoundTag();
            values.forEach(items::putInt);
            players.put(key, items);
        });
        tag.put("players", players);
        return tag;
    }
}
