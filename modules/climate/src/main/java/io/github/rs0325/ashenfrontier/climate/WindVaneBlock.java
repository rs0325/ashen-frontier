package io.github.rs0325.ashenfrontier.climate;

import io.github.rs0325.ashenfrontier.climate.room.RoomAir;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.world.MapCoordinates;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 自製風向計ブロック（サーバー定期tickゼロ）。
 * 屋外・露天設置で右クリック時に局所風向（16方位＋角度deg）と定性風速階級を表示し、
 * 個人端末の気象観測メモへ記録、研究条件 weather_observation:wind_vane を報告する。
 */
public final class WindVaneBlock extends Block {
    private static final VoxelShape SHAPE = Block.box(4.0, 0.0, 4.0, 12.0, 16.0, 12.0);

    public WindVaneBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (player.isShiftKeyDown() && !stack.isEmpty()) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.CONSUME;
        }
        if (ClimateQuery.mapVersion(serverLevel).isEmpty() || !MapCoordinates.contains(pos.getX(), pos.getZ())) {
            serverPlayer.displayClientMessage(Component.translatable("climate.ashen_frontier.observation.unavailable"), false);
            return InteractionResult.CONSUME;
        }
        long now = serverLevel.getGameTime();
        if (!isOpenSky(serverLevel, pos)) {
            var roomSample = RoomAir.get(serverLevel).sample(pos.above(), now);
            if (roomSample.status() == RoomAir.Status.SCANNING) {
                serverPlayer.displayClientMessage(roomSample.reason(), false);
                return InteractionResult.CONSUME;
            }
            if (roomSample.status() != RoomAir.Status.OUTDOOR) {
                serverPlayer.displayClientMessage(Component.translatable("climate.ashen_frontier.wind_vane.indoor"), false);
                return InteractionResult.CONSUME;
            }
        }
        WeatherStore store = WeatherStore.get(serverLevel);
        WeatherState weather = WeatherReplay.spatial(store.current, pos.getX(), pos.getZ());
        WeatherObservationModel.WindReading reading = WeatherObservationModel.observeWind(weather.windXMps(), weather.windZMps());

        WeatherMemoData memo = serverPlayer.getData(ClimateContent.WEATHER_MEMO);
        memo.recordWind(now, reading, weather.events());
        WeatherMemoUpdate.send(serverPlayer, memo);

        ResearchManager.report(serverPlayer, AshenFrontierCore.id("weather_observation"), "wind_vane");

        Component compass = Component.translatable("climate.ashen_frontier.compass." + reading.compassKey());
        Component windClass = Component.translatable("climate.ashen_frontier.wind_class." + reading.windClass().key);
        if (reading.windClass() == WeatherObservationModel.WindClass.CALM) {
            serverPlayer.displayClientMessage(Component.translatable("climate.ashen_frontier.wind_vane.calm", windClass), false);
        } else {
            serverPlayer.displayClientMessage(Component.translatable(
                    "climate.ashen_frontier.wind_vane.reading", compass, reading.angleDeg(), windClass), false);
        }
        return InteractionResult.CONSUME;
    }

    static boolean isOpenSky(ServerLevel level, BlockPos pos) {
        return pos.getY() + 1 >= level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ());
    }
}
