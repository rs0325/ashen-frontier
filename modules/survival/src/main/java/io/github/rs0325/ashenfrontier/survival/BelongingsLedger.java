package io.github.rs0325.ashenfrontier.survival;

import io.github.rs0325.ashenfrontier.core.NbtLists;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 遺留品の所有者・チーム・残数・回収履歴をoverworldへ永続化する台帳。破損時は原文を保全する。 */
public final class BelongingsLedger extends SavedData {
    public static final String ID = "ashen_frontier_belongings";

    public record ClaimRecord(UUID actorId, long tick, int itemCount) {}

    public static final class Entry {
        public final UUID id;
        public final UUID ownerId;
        public final String teamId;
        public final String dimension;
        public final BlockPos pos;
        public final long createdTick;
        public final int initialTotalCount;
        public int remainingCount;
        public boolean claimed;
        public final List<ClaimRecord> claims = new ArrayList<>();

        Entry(UUID id, UUID ownerId, String teamId, String dimension, BlockPos pos,
              long createdTick, int initialTotalCount, int remainingCount, boolean claimed) {
            this.id = id;
            this.ownerId = ownerId;
            this.teamId = teamId;
            this.dimension = dimension;
            this.pos = pos.immutable();
            this.createdTick = createdTick;
            this.initialTotalCount = initialTotalCount;
            this.remainingCount = remainingCount;
            this.claimed = claimed;
        }
    }

    private final LinkedHashMap<UUID, Entry> entries = new LinkedHashMap<>();
    private CompoundTag failure;

    public static BelongingsLedger get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(BelongingsLedger::new, BelongingsLedger::load, null), ID);
    }

    public boolean isCorrupted() {
        return failure != null;
    }

    public void register(UUID id, UUID ownerId, String teamId, String dimension,
                         BlockPos pos, long createdTick, int initialTotalCount) {
        if (failure != null) {
            System.getLogger(BelongingsLedger.class.getName()).log(System.Logger.Level.ERROR,
                    "遺留品台帳が破損停止中のため新規登録を保留し原文を保全します: " + id);
            return;
        }
        if (entries.containsKey(id)) {
            throw new IllegalStateException("同じIDの遺留品が既に登録されています: " + id);
        }
        entries.put(id, new Entry(id, ownerId, teamId == null ? "" : teamId, dimension, pos,
                createdTick, initialTotalCount, initialTotalCount, false));
        setDirty();
    }

    public void recordClaim(UUID id, UUID actorId, long tick, int takenCount, int remainingCount) {
        if (failure != null) return;
        var entry = entries.get(id);
        if (entry == null) return;
        entry.claims.add(new ClaimRecord(actorId, tick, takenCount));
        entry.remainingCount = Math.max(0, remainingCount);
        if (entry.remainingCount == 0) {
            entry.claimed = true;
        }
        setDirty();
    }

    public boolean isClaimed(UUID id) {
        var entry = entries.get(id);
        return entry != null && entry.claimed;
    }

    public Optional<Entry> entry(UUID id) {
        return Optional.ofNullable(entries.get(id));
    }

    public int size() {
        return entries.size();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (failure != null) return failure.copy();
        tag.putInt("format", 1);
        var list = new ListTag();
        for (var entry : entries.values()) {
            var row = new CompoundTag();
            row.putUUID("id", entry.id);
            row.putUUID("owner_id", entry.ownerId);
            row.putString("team_id", entry.teamId);
            row.putString("dimension", entry.dimension);
            row.putLong("pos", entry.pos.asLong());
            row.putLong("created_tick", entry.createdTick);
            row.putInt("initial_count", entry.initialTotalCount);
            row.putInt("remaining_count", entry.remainingCount);
            row.putBoolean("claimed", entry.claimed);
            var claimList = new ListTag();
            for (var claim : entry.claims) {
                var claimRow = new CompoundTag();
                claimRow.putUUID("actor", claim.actorId());
                claimRow.putLong("tick", claim.tick());
                claimRow.putInt("count", claim.itemCount());
                claimList.add(claimRow);
            }
            row.put("claims", claimList);
            list.add(row);
        }
        tag.put("entries", list);
        return tag;
    }

    private static void require(CompoundTag tag, String name, int type) {
        if (!tag.contains(name, type)) {
            throw new IllegalArgumentException("遺留品台帳の必須項目がありません: " + name);
        }
    }

    public static BelongingsLedger load(CompoundTag tag, HolderLookup.Provider registries) {
        var ledger = new BelongingsLedger();
        try {
            require(tag, "format", Tag.TAG_INT);
            if (tag.getInt("format") != 1) {
                throw new IllegalArgumentException("未知の遺留品台帳形式です");
            }
            require(tag, "entries", Tag.TAG_LIST);
            for (var element : NbtLists.read(tag, "entries", Tag.TAG_COMPOUND)) {
                var row = (CompoundTag) element;
                if (!row.hasUUID("id") || !row.hasUUID("owner_id")) {
                    throw new IllegalArgumentException("遺留品台帳のUUIDが欠落しています");
                }
                require(row, "team_id", Tag.TAG_STRING);
                require(row, "dimension", Tag.TAG_STRING);
                require(row, "pos", Tag.TAG_LONG);
                require(row, "created_tick", Tag.TAG_LONG);
                require(row, "initial_count", Tag.TAG_INT);
                require(row, "remaining_count", Tag.TAG_INT);
                require(row, "claimed", Tag.TAG_BYTE);
                require(row, "claims", Tag.TAG_LIST);
                String dimension = row.getString("dimension");
                long createdTick = row.getLong("created_tick");
                int initialCount = row.getInt("initial_count");
                int remainingCount = row.getInt("remaining_count");
                boolean claimed = row.getBoolean("claimed");
                if (ResourceLocation.tryParse(dimension) == null || createdTick < 0 || initialCount <= 0
                        || remainingCount < 0 || remainingCount > initialCount || (claimed && remainingCount != 0)) {
                    throw new IllegalArgumentException("遺留品台帳の数値または状態が不正です");
                }
                var entry = new Entry(
                        row.getUUID("id"),
                        row.getUUID("owner_id"),
                        row.getString("team_id"),
                        dimension,
                        BlockPos.of(row.getLong("pos")),
                        createdTick,
                        initialCount,
                        remainingCount,
                        claimed);
                for (var claimElement : NbtLists.read(row, "claims", Tag.TAG_COMPOUND)) {
                    var claimRow = (CompoundTag) claimElement;
                    if (!claimRow.hasUUID("actor")) {
                        throw new IllegalArgumentException("回収履歴のactor UUIDが欠落しています");
                    }
                    require(claimRow, "tick", Tag.TAG_LONG);
                    require(claimRow, "count", Tag.TAG_INT);
                    long tick = claimRow.getLong("tick");
                    int count = claimRow.getInt("count");
                    if (tick < 0 || count <= 0) {
                        throw new IllegalArgumentException("回収履歴の時刻または個数が不正です");
                    }
                    entry.claims.add(new ClaimRecord(claimRow.getUUID("actor"), tick, count));
                }
                if (ledger.entries.put(entry.id, entry) != null) {
                    throw new IllegalArgumentException("遺留品台帳に重複IDがあります: " + entry.id);
                }
            }
            return ledger;
        } catch (RuntimeException error) {
            System.getLogger(BelongingsLedger.class.getName()).log(System.Logger.Level.ERROR,
                    "遺留品台帳が破損しているため空台帳への上書きを止め、原文を保全します", error);
            var failed = new BelongingsLedger();
            failed.failure = tag.copy();
            return failed;
        }
    }
}
