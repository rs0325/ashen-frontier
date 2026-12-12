package io.github.rs0325.ashenfrontier.climate;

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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Locale;

/**
 * 自製簡易雨量計ブロック（サーバー定期tickゼロ）。
 * 露天設置で fromTick を保持し、右クリック時に WeatherQuery 遅延積算から
 * 0.5 mm 刻みの積算降水量と直近雨質警告を表示。Shift＋右クリックで積算リセット。
 */
public final class RainGaugeBlock extends Block implements EntityBlock {
    private static final VoxelShape SHAPE = Block.box(3.0, 0.0, 3.0, 13.0, 12.0, 13.0);
    private static final int MAX_REPLAY_STEPS = 32;

    public RainGaugeBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RainGaugeEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide && !oldState.is(this)
                && level.getBlockEntity(pos) instanceof RainGaugeEntity entity && entity.fromTick() < 0L) {
            entity.setFromTick(level.getGameTime());
        }
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof RainGaugeEntity entity) {
            entity.setFromTick(level.getGameTime());
        }
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.CONSUME;
        }
        if (!(level.getBlockEntity(pos) instanceof RainGaugeEntity entity)) {
            return InteractionResult.CONSUME;
        }
        long now = serverLevel.getGameTime();
        if (player.isShiftKeyDown()) {
            entity.setFromTick(now);
            serverPlayer.displayClientMessage(Component.translatable("climate.ashen_frontier.rain_gauge.reset"), false);
            return InteractionResult.CONSUME;
        }
        if (ClimateQuery.mapVersion(serverLevel).isEmpty() || !MapCoordinates.contains(pos.getX(), pos.getZ())) {
            serverPlayer.displayClientMessage(Component.translatable("climate.ashen_frontier.observation.unavailable"), false);
            return InteractionResult.CONSUME;
        }
        if (!serverLevel.canSeeSky(pos)) {
            serverPlayer.displayClientMessage(Component.translatable("climate.ashen_frontier.rain_gauge.covered"), false);
            return InteractionResult.CONSUME;
        }

        long fromTick = entity.fromTick();
        if (fromTick < 0L || fromTick > now) {
            fromTick = now;
            entity.setFromTick(now);
        }

        var replayOpt = WeatherQuery.begin(serverLevel, pos, fromTick, now);
        if (replayOpt.isEmpty()) {
            serverPlayer.displayClientMessage(Component.translatable("climate.ashen_frontier.observation.unavailable"), false);
            return InteractionResult.CONSUME;
        }

        WeatherReplay replay = replayOpt.get();
        double totalRainKgM2 = 0.0;
        boolean contaminated = false;
        int latestEvents = 0;

        for (int step = 0; step < MAX_REPLAY_STEPS && !replay.complete(); step++) {
            replay.advance(8192);
            var pageOpt = replay.page();
            if (pageOpt.isPresent()) {
                var intervals = pageOpt.get().intervals();
                for (var interval : intervals) {
                    totalRainKgM2 += interval.rainKgM2();
                    if (interval.rainKgM2() > 0.0 && interval.state().contaminatedRain()) {
                        contaminated = true;
                    }
                    latestEvents = interval.state().events();
                }
                replay.acknowledge(intervals.getLast().endTick());
            }
        }
        if (!replay.complete()) {
            serverPlayer.displayClientMessage(Component.translatable("environment.ashen_frontier_climate.replaying"), false);
            return InteractionResult.CONSUME;
        }

        double roundedMm = WeatherObservationModel.roundRainMm(totalRainKgM2);
        WeatherMemoData memo = serverPlayer.getData(ClimateContent.WEATHER_MEMO);
        memo.recordRain(fromTick, now, roundedMm, contaminated, latestEvents);
        WeatherMemoUpdate.send(serverPlayer, memo);

        ResearchManager.report(serverPlayer, AshenFrontierCore.id("weather_observation"), "rain_gauge");

        String formattedMm = String.format(Locale.ROOT, "%.1f", roundedMm);
        Component quality = Component.translatable(contaminated
                ? "climate.ashen_frontier.rain_gauge.quality.contaminated"
                : "climate.ashen_frontier.rain_gauge.quality.raw");
        serverPlayer.displayClientMessage(Component.translatable(
                "climate.ashen_frontier.rain_gauge.reading", formattedMm, formattedMm, quality), false);
        return InteractionResult.CONSUME;
    }
}
