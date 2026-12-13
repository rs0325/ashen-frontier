package io.github.rs0325.ashenfrontier.core.environment;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.LongSupplier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/** 実providerを使う世界の追加処理が共有する協調的tick予算。停止/GCの壁時計上限ではない。 */
public final class EnvironmentBudget {
    public static final long TARGET_NANOS=300_000;
    private static final Map<ServerLevel,Boolean> ACTIVE=new WeakHashMap<>();
    private static final Map<MinecraftServer,State> STATES=new WeakHashMap<>();
    private static final ThreadLocal<LongSupplier> CLOCK_CLAMP=new ThreadLocal<>();
    private static final class State { int tick;long used;long clockStart; }
    private EnvironmentBudget() {}
    public static void activate(ServerLevel level) { ACTIVE.put(level,Boolean.TRUE); }
    public static void deactivate(ServerLevel level) { ACTIVE.remove(level); }
    /**
     * 呼び出しスレッド上の性能試験中だけ、壁時計のプリエンプション遅延で予算が不当枯渇しないよう
     * {@link #charge} の累計を {@code clock}（例: スレッドCPU時間）の tick 内経過量で上限クランプする。
     * 戻り値の {@link AutoCloseable#close()} で必ず元の状態へ戻すこと。本番経路からは呼ばない。
     */
    public static AutoCloseable clampToClockForTest(LongSupplier clock) {
        var previous=CLOCK_CLAMP.get();
        CLOCK_CLAMP.set(clock);
        return ()->{ if(previous==null)CLOCK_CLAMP.remove();else CLOCK_CLAMP.set(previous); };
    }
    /** サーバーPre tickで呼ぶ。試験も同じ境界で測定フレームを開始する。 */
    public static void beginTick(MinecraftServer server) {
        var state=STATES.computeIfAbsent(server,s->new State());state.tick=server.getTickCount();state.used=0;
        var clock=CLOCK_CLAMP.get();state.clockStart=clock!=null?clock.getAsLong():0L;
    }
    private static State state(MinecraftServer server) {
        var value=STATES.computeIfAbsent(server,s->new State());
        if(value.tick!=server.getTickCount()) {
            value.tick=server.getTickCount();value.used=0;
            var clock=CLOCK_CLAMP.get();value.clockStart=clock!=null?clock.getAsLong():0L;
        }
        return value;
    }
    public static long remaining(ServerLevel level) {
        return ACTIVE.containsKey(level)?Math.max(0,TARGET_NANOS-state(level.getServer()).used):Long.MAX_VALUE;
    }
    /** この予算が所有する処理の実行時間だけを加える。親子で二重に計上しない。 */
    public static void charge(ServerLevel level,long nanos) {
        if(!ACTIVE.containsKey(level)||nanos<=0)return;
        var state=state(level.getServer());
        var clock=CLOCK_CLAMP.get();
        if(clock!=null) {
            long elapsed=Math.max(0L,clock.getAsLong()-state.clockStart);
            state.used=Math.min(state.used+nanos,elapsed);
        } else {
            state.used+=nanos;
        }
    }
}
