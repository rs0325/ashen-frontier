package io.github.rs0325.ashenfrontier.core.logistics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * 自Mod内部専用のアイテム受け渡し契約。外部Mod向けのNeoForge ItemHandler Capabilityは公開・参照しない。
 * sideは常に対象ブロック自身の面を表す（上面搬入=UP、下面搬出=DOWN、側面搬入出=NORTH/SOUTH/EAST/WEST）。
 * 加工設備のextractは確定済みの完成出力スロットのみを対象とし、未加工原料・触媒工具・燃焼待ち燃料を抜き取らない。
 */
public interface LogisticsEndpoint {
    /**
     * 対象ブロック自身のside面からアイテムを搬入し、入り切らなかった残余スタックを返す。
     * simulateがtrueの場合は対象設備の状態を変更せず、結果のみを見積もる。
     */
    ItemStack insert(ServerLevel level, Direction side, ItemStack stack, boolean simulate);

    /**
     * 対象ブロック自身のside面から完成出力または保管品のみを最大maxCount個取り出す。
     * simulateがtrueの場合は対象設備の状態を変更しない。
     */
    ItemStack extract(ServerLevel level, Direction side, int maxCount, boolean simulate);

    /** 対象ブロック自身のside面での接続可否。既定は全面許可。 */
    default boolean acceptsSide(Direction side) { return true; }

    /** 加工設備の面別搬入先スロット区分。 */
    enum InsertSlot { INPUT, FUEL, REJECT }

    /**
     * 加工設備の面別搬入割当規則。
     * 燃料スロットを持つ設備（hearth/fuel_still）は側面を乾燥燃料・上面を加工原料とし、
     * それ以外の加工設備は上面・側面を加工原料とする。下面（排出口）からの搬入は常に拒否する。
     */
    static InsertSlot stationInsertSlot(boolean hasFuelSlot, Direction side) {
        if (side == null) return InsertSlot.REJECT;
        StationPortRules.FaceKind face = side == Direction.UP ? StationPortRules.FaceKind.UP
                : side == Direction.DOWN ? StationPortRules.FaceKind.DOWN
                : StationPortRules.FaceKind.HORIZONTAL;
        return switch (StationPortRules.insertSlot(hasFuelSlot, face)) {
            case INPUT -> InsertSlot.INPUT;
            case FUEL -> InsertSlot.FUEL;
            case REJECT -> InsertSlot.REJECT;
        };
    }

    /** 加工設備の排出口規則。上面（搬入口）からの抜取りを拒否し、下面・側面のみ完成品抽出を許可する。 */
    static boolean stationAllowsExtract(Direction side) {
        if (side == null) return false;
        StationPortRules.FaceKind face = side == Direction.UP ? StationPortRules.FaceKind.UP
                : side == Direction.DOWN ? StationPortRules.FaceKind.DOWN
                : StationPortRules.FaceKind.HORIZONTAL;
        return StationPortRules.allowsExtract(face);
    }

    final class Registry {
        private record Adapter<T extends BlockEntity>(Class<T> type, Function<T, LogisticsEndpoint> factory) {
            Optional<LogisticsEndpoint> wrap(BlockEntity entity) {
                return type.isInstance(entity) ? Optional.ofNullable(factory.apply(type.cast(entity))) : Optional.empty();
            }
        }

        private static final List<Adapter<?>> ADAPTERS = new CopyOnWriteArrayList<>();
        private static final List<BiConsumer<ServerLevel, BlockPos>> CHANGE_LISTENERS = new CopyOnWriteArrayList<>();

        private Registry() {}

        /**
         * 搬送設備（シュート・コンベア・仕分け器等）が隣接設備の内容変化で起床するためのリスナーを登録する。
         * 返却ハンドルをcloseすると登録を解除できる。
         */
        public static AutoCloseable registerChangeListener(BiConsumer<ServerLevel, BlockPos> listener) {
            CHANGE_LISTENERS.add(listener);
            return () -> CHANGE_LISTENERS.remove(listener);
        }

        /** 加工・保管設備の出力生成やスロット空き変化を隣接搬送設備へ通知する。サーバースレッド専用。 */
        public static void notifyChanged(ServerLevel level, BlockPos pos) {
            if (level == null || pos == null || !level.getServer().isSameThread()) return;
            for (BiConsumer<ServerLevel, BlockPos> listener : CHANGE_LISTENERS) {
                listener.accept(level, pos);
            }
        }

        /**
         * バニラチェスト/樽など、LogisticsEndpointを直接実装しないBE向けの内部アダプタを登録する。
         * 返却ハンドルをcloseすると登録を解除できる（テストや一時登録の後片付け用）。
         */
        public static <T extends BlockEntity> AutoCloseable registerAdapter(Class<T> type, Function<T, LogisticsEndpoint> factory) {
            Adapter<T> adapter = new Adapter<>(type, factory);
            ADAPTERS.add(adapter);
            return () -> ADAPTERS.remove(adapter);
        }

        /** ロード済み座標のBlockEntityから対象ブロック自身のside面の内部搬送窓口を取得する。サーバースレッド専用。 */
        public static Optional<LogisticsEndpoint> find(ServerLevel level, BlockPos pos, Direction side) {
            if (!level.getServer().isSameThread()) {
                throw new IllegalStateException("搬送窓口の照会はサーバースレッド専用です");
            }
            if (!level.hasChunkAt(pos)) return Optional.empty();
            BlockEntity entity = level.getBlockEntity(pos);
            if (entity == null || entity.isRemoved()) return Optional.empty();
            if (entity instanceof LogisticsEndpoint endpoint) {
                return endpoint.acceptsSide(side) ? Optional.of(endpoint) : Optional.empty();
            }
            for (Adapter<?> adapter : ADAPTERS) {
                Optional<LogisticsEndpoint> wrapped = adapter.wrap(entity);
                if (wrapped.isPresent() && wrapped.get().acceptsSide(side)) return wrapped;
            }
            return Optional.empty();
        }
    }
}
