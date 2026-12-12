package io.github.rs0325.ashenfrontier.climate;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Arrays;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * 季節積雪水当量台帳（SWE、4096気象セル・通常雪/汚染雪の品質内訳）と未消費融雪記録を保持するSavedData。
 * 氷河G01等の自然氷台帳(#123)とは独立し、破壊済み列の差分のみ疎マップで保持する。
 */
final class SeasonalSnowStore extends SavedData {
    static final String ID = "ashen_frontier_seasonal_snow";
    static final int FORMAT = 1;
    static final int MAX_MELT_RECORDS = 16;
    static final int MAX_CLEARED_COLUMNS = 16_384;

    record MeltRecord(long fromTick, long toTick, int[] cells, double[] rawMelt, double[] contaminatedMelt) {
        MeltRecord {
            if (fromTick < 0 || toTick <= fromTick
                    || cells.length != rawMelt.length || cells.length != contaminatedMelt.length) {
                throw new IllegalArgumentException("融雪記録の区間または配列長が不正です");
            }
        }

        double lookup(int cell, boolean contaminated) {
            if (cells.length == 0) return 0.0;
            int idx = Arrays.binarySearch(cells, cell);
            if (idx < 0) return 0.0;
            return contaminated ? contaminatedMelt[idx] : rawMelt[idx];
        }

        long estimatedBytes() {
            return 64L + cells.length * 20L;
        }
    }

    private long throughTick;
    private final double[] rawSwe = new double[WeatherFrame.CELLS];
    private final double[] contaminatedSwe = new double[WeatherFrame.CELLS];
    private final NavigableMap<Long, MeltRecord> meltRecords = new TreeMap<>();
    private final Long2DoubleOpenHashMap clearedColumns = new Long2DoubleOpenHashMap();
    private final int[] clearedCountByCell = new int[WeatherFrame.CELLS];

    SeasonalSnowStore() {
        clearedColumns.defaultReturnValue(0.0);
    }

    static SeasonalSnowStore get(ServerLevel level) {
        var factory = new Factory<>(SeasonalSnowStore::new, (tag, registries) -> load(tag), null);
        return level.getDataStorage().computeIfAbsent(factory, ID);
    }

    long throughTick() {
        return throughTick;
    }

    double rawSwe(int cell) {
        return rawSwe[cell];
    }

    double contaminatedSwe(int cell) {
        return contaminatedSwe[cell];
    }

    double totalSwe(int cell) {
        return rawSwe[cell] + contaminatedSwe[cell];
    }

    boolean hasClearedInCell(int cell) {
        return clearedCountByCell[cell] > 0;
    }

    double effectiveColumnSwe(int blockX, int blockZ) {
        int cell = SeasonalSnowModel.cellIndex(blockX, blockZ);
        double total = rawSwe[cell] + contaminatedSwe[cell];
        if (total <= 0.0) return 0.0;
        double cleared = clearedColumns.get(SeasonalSnowModel.columnKey(blockX, blockZ));
        return Math.max(0.0, total - cleared);
    }

    int meltRecordCount() {
        return meltRecords.size();
    }

    int clearedColumnCount() {
        return clearedColumns.size();
    }

    /** 1区間のSWE更新と融雪記録を原子的に確定する。 */
    void commitInterval(long fromTick, long toTick, double[] nextRaw, double[] nextContaminated, MeltRecord record) {
        if (fromTick != throughTick || toTick <= fromTick) {
            throw new IllegalArgumentException("季節積雪の確定区間が連続していません: " + throughTick + " vs " + fromTick + ".." + toTick);
        }
        System.arraycopy(nextRaw, 0, rawSwe, 0, WeatherFrame.CELLS);
        System.arraycopy(nextContaminated, 0, contaminatedSwe, 0, WeatherFrame.CELLS);
        throughTick = toTick;
        if (record != null) {
            meltRecords.put(record.fromTick(), record);
        }
        // 融雪によりセルSWEが下がった場合、疎な破壊済み列差分もセルSWE上限へ丸め、0になった列を回収する。
        if (!clearedColumns.isEmpty()) {
            var it = clearedColumns.long2DoubleEntrySet().fastIterator();
            while (it.hasNext()) {
                var entry = it.next();
                long key = entry.getLongKey();
                int cell = SeasonalSnowModel.cellIndex(SeasonalSnowModel.columnX(key), SeasonalSnowModel.columnZ(key));
                double cellTotal = rawSwe[cell] + contaminatedSwe[cell];
                if (cellTotal <= 0.0) {
                    it.remove();
                    clearedCountByCell[cell] = Math.max(0, clearedCountByCell[cell] - 1);
                } else if (entry.getDoubleValue() > cellTotal) {
                    entry.setValue(cellTotal);
                }
            }
        }
        setDirty();
    }

    /** 季節雪層の通常破壊に伴い、列差分とセルSWE台帳から該当層分を減算する。 */
    void deductColumnBreak(int blockX, int blockZ, double columnDeductKgM2) {
        if (!Double.isFinite(columnDeductKgM2) || columnDeductKgM2 <= 0.0) return;
        int cell = SeasonalSnowModel.cellIndex(blockX, blockZ);
        double cellDeduct = columnDeductKgM2 / SeasonalSnowModel.CELL_AREA_M2;
        var res = SeasonalSnowModel.deduct(rawSwe[cell], contaminatedSwe[cell], cellDeduct);
        rawSwe[cell] = res.rawSweKgM2();
        contaminatedSwe[cell] = res.contaminatedSweKgM2();
        double cellTotal = rawSwe[cell] + contaminatedSwe[cell];
        long key = SeasonalSnowModel.columnKey(blockX, blockZ);
        if (cellTotal <= 0.0) {
            if (clearedColumns.remove(key) > 0.0) {
                clearedCountByCell[cell] = Math.max(0, clearedCountByCell[cell] - 1);
            }
        } else {
            double nextCleared = Math.min(cellTotal, clearedColumns.get(key) + columnDeductKgM2);
            boolean isNew = !clearedColumns.containsKey(key);
            if (isNew && clearedColumns.size() >= MAX_CLEARED_COLUMNS) {
                // 上限時は先頭1件を解放してメモリ予算を厳守する。
                var first = clearedColumns.keySet().longIterator();
                if (first.hasNext()) {
                    long evicted = first.nextLong();
                    clearedColumns.remove(evicted);
                    int evictedCell = SeasonalSnowModel.cellIndex(
                            SeasonalSnowModel.columnX(evicted), SeasonalSnowModel.columnZ(evicted));
                    clearedCountByCell[evictedCell] = Math.max(0, clearedCountByCell[evictedCell] - 1);
                }
            }
            clearedColumns.put(key, nextCleared);
            if (isNew) clearedCountByCell[cell]++;
        }
        setDirty();
    }

    /** HydrologyServiceが確定済みの時刻以前の融雪記録を破棄する。 */
    void pruneMeltRecordsBefore(long consumedThroughTick) {
        boolean changed = false;
        while (!meltRecords.isEmpty()) {
            var first = meltRecords.firstEntry();
            if (first.getValue().toTick() <= consumedThroughTick) {
                meltRecords.pollFirstEntry();
                changed = true;
            } else {
                break;
            }
        }
        if (changed) setDirty();
    }

    /** WaterSources未接続時に融雪記録が無制限に増えないよう上限へ丸める。 */
    void trimMeltRecordsToLimit() {
        boolean changed = false;
        while (meltRecords.size() > MAX_MELT_RECORDS) {
            meltRecords.pollFirstEntry();
            changed = true;
        }
        if (changed) setDirty();
    }

    /** 指定セル・区間の確定済み融雪水当量(kg/m²)を冪等に返す。 */
    double meltKgM2(int cell, long fromTick, long toTick, boolean contaminated) {
        if (fromTick < 0 || toTick <= fromTick || meltRecords.isEmpty()) return 0.0;
        var exact = meltRecords.get(fromTick);
        if (exact != null && exact.toTick() == toTick) {
            return exact.lookup(cell, contaminated);
        }
        double sum = 0.0;
        var floorKey = meltRecords.floorKey(fromTick);
        var tail = floorKey != null ? meltRecords.tailMap(floorKey, true) : meltRecords;
        for (var entry : tail.values()) {
            if (entry.fromTick() >= toTick) break;
            if (entry.toTick() <= fromTick) continue;
            double value = entry.lookup(cell, contaminated);
            if (value <= 0.0) continue;
            long overlapStart = Math.max(fromTick, entry.fromTick());
            long overlapEnd = Math.min(toTick, entry.toTick());
            if (overlapEnd > overlapStart) {
                double fraction = (double) (overlapEnd - overlapStart) / (double) (entry.toTick() - entry.fromTick());
                sum += value * fraction;
            }
        }
        return sum;
    }

    /** テスト用：指定セルのSWEを設定する。 */
    void setCellSwe(int cell, double rawKgM2, double contaminatedKgM2) {
        if (!Double.isFinite(rawKgM2) || rawKgM2 < 0 || !Double.isFinite(contaminatedKgM2) || contaminatedKgM2 < 0) {
            throw new IllegalArgumentException("SWE値が不正です");
        }
        rawSwe[cell] = rawKgM2;
        contaminatedSwe[cell] = contaminatedKgM2;
        setDirty();
    }

    long estimatedMemoryBytes() {
        long bytes = WeatherFrame.CELLS * 8L * 2L + WeatherFrame.CELLS * 4L + 256L; // rawSwe + contaminatedSwe + clearedCountByCell
        for (var rec : meltRecords.values()) {
            bytes += rec.estimatedBytes();
        }
        bytes += clearedColumns.size() * 24L;
        return bytes;
    }

    static void verify(CompoundTag tag) {
        load(tag);
    }

    static SeasonalSnowStore load(CompoundTag tag) {
        if (tag.getInt("format") != FORMAT) {
            throw new IllegalStateException("未知の季節積雪保存形式です: " + tag.getInt("format"));
        }
        long through = tag.getLong("through_tick");
        if (through < 0) {
            throw new IllegalStateException("季節積雪のthrough_tickが負です: " + through);
        }
        long[] rawBits = tag.getLongArray("raw_swe");
        long[] contBits = tag.getLongArray("contaminated_swe");
        if (rawBits.length != WeatherFrame.CELLS || contBits.length != WeatherFrame.CELLS) {
            throw new IllegalStateException("季節積雪SWE配列の寸法が不正です");
        }
        var store = new SeasonalSnowStore();
        store.throughTick = through;
        for (int i = 0; i < WeatherFrame.CELLS; i++) {
            double r = Double.longBitsToDouble(rawBits[i]);
            double c = Double.longBitsToDouble(contBits[i]);
            if (!Double.isFinite(r) || r < 0.0 || !Double.isFinite(c) || c < 0.0) {
                throw new IllegalStateException("季節積雪SWEに非有限または負の値があります");
            }
            store.rawSwe[i] = r;
            store.contaminatedSwe[i] = c;
        }
        if (!(tag.get("melt_records") instanceof ListTag meltList)
                || (!meltList.isEmpty() && meltList.getElementType() != Tag.TAG_COMPOUND)) {
            throw new IllegalStateException("季節積雪のmelt_records形式が不正です");
        }
        long prevEnd = -1;
        for (int i = 0; i < meltList.size(); i++) {
            var row = meltList.getCompound(i);
            long from = row.getLong("from");
            long to = row.getLong("to");
            if (from < 0 || to <= from || from < prevEnd || to > through) {
                throw new IllegalStateException("融雪記録の時刻範囲が不正です: " + from + ".." + to);
            }
            int[] cells = row.getIntArray("cells");
            long[] rBits = row.getLongArray("raw");
            long[] cBits = row.getLongArray("contaminated");
            if (cells.length != rBits.length || cells.length != cBits.length) {
                throw new IllegalStateException("融雪記録の配列長が一致しません");
            }
            double[] rVals = new double[cells.length];
            double[] cVals = new double[cells.length];
            int prevCell = -1;
            for (int j = 0; j < cells.length; j++) {
                if (cells[j] <= prevCell || cells[j] >= WeatherFrame.CELLS) {
                    throw new IllegalStateException("融雪記録のセル番号が不正・非昇順です: " + cells[j]);
                }
                rVals[j] = Double.longBitsToDouble(rBits[j]);
                cVals[j] = Double.longBitsToDouble(cBits[j]);
                if (!Double.isFinite(rVals[j]) || rVals[j] < 0.0 || !Double.isFinite(cVals[j]) || cVals[j] < 0.0) {
                    throw new IllegalStateException("融雪記録の融雪量が不正です");
                }
                prevCell = cells[j];
            }
            store.meltRecords.put(from, new MeltRecord(from, to, cells, rVals, cVals));
            prevEnd = to;
        }
        boolean hasKeys = tag.contains("cleared_keys");
        boolean hasVals = tag.contains("cleared_vals");
        if (hasKeys != hasVals) {
            throw new IllegalStateException("季節積雪のcleared_keys/cleared_vals片側欠落です");
        }
        if (hasKeys) {
            long[] keys = tag.getLongArray("cleared_keys");
            long[] vals = tag.getLongArray("cleared_vals");
            if (keys.length != vals.length || keys.length > MAX_CLEARED_COLUMNS) {
                throw new IllegalStateException("季節積雪のcleared_columns形式が不正です");
            }
            for (int i = 0; i < keys.length; i++) {
                if (store.clearedColumns.containsKey(keys[i])) {
                    throw new IllegalStateException("季節積雪のcleared_keysが重複しています: " + keys[i]);
                }
                double v = Double.longBitsToDouble(vals[i]);
                if (!Double.isFinite(v) || v <= 0.0) {
                    throw new IllegalStateException("季節積雪のcleared値が不正です");
                }
                store.clearedColumns.put(keys[i], v);
                int cell = SeasonalSnowModel.cellIndex(
                        SeasonalSnowModel.columnX(keys[i]), SeasonalSnowModel.columnZ(keys[i]));
                store.clearedCountByCell[cell]++;
            }
        }
        return store;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("format", FORMAT);
        tag.putLong("through_tick", throughTick);
        long[] rawBits = new long[WeatherFrame.CELLS];
        long[] contBits = new long[WeatherFrame.CELLS];
        for (int i = 0; i < WeatherFrame.CELLS; i++) {
            rawBits[i] = Double.doubleToLongBits(rawSwe[i]);
            contBits[i] = Double.doubleToLongBits(contaminatedSwe[i]);
        }
        tag.putLongArray("raw_swe", rawBits);
        tag.putLongArray("contaminated_swe", contBits);
        var meltList = new ListTag();
        for (var rec : meltRecords.values()) {
            var row = new CompoundTag();
            row.putLong("from", rec.fromTick());
            row.putLong("to", rec.toTick());
            row.putIntArray("cells", rec.cells());
            long[] rBits = new long[rec.rawMelt().length];
            long[] cBits = new long[rec.contaminatedMelt().length];
            for (int j = 0; j < rBits.length; j++) {
                rBits[j] = Double.doubleToLongBits(rec.rawMelt()[j]);
                cBits[j] = Double.doubleToLongBits(rec.contaminatedMelt()[j]);
            }
            row.putLongArray("raw", rBits);
            row.putLongArray("contaminated", cBits);
            meltList.add(row);
        }
        tag.put("melt_records", meltList);
        if (!clearedColumns.isEmpty()) {
            int n = clearedColumns.size();
            long[] keys = new long[n];
            long[] vals = new long[n];
            int idx = 0;
            var it = clearedColumns.long2DoubleEntrySet().fastIterator();
            while (it.hasNext()) {
                var e = it.next();
                keys[idx] = e.getLongKey();
                vals[idx] = Double.doubleToLongBits(e.getDoubleValue());
                idx++;
            }
            tag.putLongArray("cleared_keys", keys);
            tag.putLongArray("cleared_vals", vals);
        }
        return tag;
    }
}
