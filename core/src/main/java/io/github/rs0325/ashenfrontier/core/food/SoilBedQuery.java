package io.github.rs0325.ashenfrontier.core.food;

import io.github.rs0325.ashenfrontier.core.SoilContamination;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 栽培床の根由来と土壌汚染段階をワールド所有側へ照会する最小契約。
 * agricultureからworldへの逆依存を避けるためcoreに置く。未接続時はprovided=falseのまま返す。
 */
public final class SoilBedQuery extends Event {
    public final ServerLevel level;
    public final BlockPos pos;
    private FoodOrigin origin;
    private SoilContamination.Stages stages;
    private boolean provided;

    private SoilBedQuery(ServerLevel level, BlockPos pos) {
        this.level = level;
        this.pos = pos.immutable();
    }

    public void provide(FoodOrigin origin, SoilContamination.Stages stages) {
        this.origin = origin;
        this.stages = stages;
        this.provided = true;
    }

    public FoodOrigin origin() { return origin; }

    public SoilContamination.Stages stages() { return stages; }

    public boolean provided() { return provided; }

    public static SoilBedQuery query(ServerLevel level, BlockPos pos) {
        return NeoForge.EVENT_BUS.post(new SoilBedQuery(level, pos));
    }

    /** 禁止水投入などで局所的に床の根由来を不適合化する通知。世界全体や同バッチ別床には波及しない。 */
    public static final class Invalidate extends Event {
        public final ServerLevel level;
        public final BlockPos pos;

        private Invalidate(ServerLevel level, BlockPos pos) {
            this.level = level;
            this.pos = pos.immutable();
        }

        public static void post(ServerLevel level, BlockPos pos) {
            NeoForge.EVENT_BUS.post(new Invalidate(level, pos));
        }
    }
}
