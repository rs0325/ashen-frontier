package io.github.rs0325.ashenfrontier.core.environment;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 燃焼設備が隣接する送風機構（箱ふいご等）へ強制送風量（m³/s）を同期照会する契約。
 * サーバースレッド専用。未接続時は0.0を返す。
 */
public final class ForcedDraftQuery extends Event {
    private final ServerLevel level;
    private final BlockPos position;
    private double airflowM3PerSec;

    private ForcedDraftQuery(ServerLevel level, BlockPos position) {
        this.level = level;
        this.position = position.immutable();
    }

    public ServerLevel level() { return level; }

    public BlockPos position() { return position; }

    /** 隣接する送風機構から当該設備への送風量（m³/s）を加算する。 */
    public void addAirflow(double m3PerSec) {
        if (!Double.isFinite(m3PerSec) || m3PerSec < 0) {
            throw new IllegalArgumentException("送風量は非負の有限値が必要です");
        }
        airflowM3PerSec += m3PerSec;
    }

    public double airflowM3PerSec() { return airflowM3PerSec; }

    /** 指定位置の設備が受けている合計強制送風量（m³/s）をサーバースレッドで照会する。 */
    public static double queryAirflow(ServerLevel level, BlockPos position) {
        if (!level.getServer().isSameThread()) {
            throw new IllegalStateException("強制送風照会はサーバースレッド専用です");
        }
        return NeoForge.EVENT_BUS.post(new ForcedDraftQuery(level, position)).airflowM3PerSec();
    }
}
