package io.github.rs0325.ashenfrontier.core.catalog;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** core登録の作物ブロック。生育・灌水・収穫の実処理はagricultureがフック接続する。 */
public final class CultivatedCropBlock extends Block implements EntityBlock {
    public static final IntegerProperty STAGE = IntegerProperty.create("stage", 0, 3);
    private static final VoxelShape[] SHAPES = {
            Block.box(2, 0, 2, 14, 4, 14),
            Block.box(2, 0, 2, 14, 8, 14),
            Block.box(2, 0, 2, 14, 12, 14),
            Block.box(2, 0, 2, 14, 15, 14)
    };
    private static final Map<Block, Consumer<CultivatedCropEntity>> TICK_HANDLERS = new IdentityHashMap<>();
    private static final Map<Block, Consumer<CultivatedCropEntity>> LOAD_HANDLERS = new IdentityHashMap<>();

    public CultivatedCropBlock(Properties properties) {
        super(properties.noCollission().noOcclusion().pushReaction(PushReaction.BLOCK));
        registerDefaultState(stateDefinition.any().setValue(STAGE, 0));
    }

    public static void registerTickHandler(Block block, Consumer<CultivatedCropEntity> handler) {
        TICK_HANDLERS.put(block, handler);
    }

    public static void registerLoadHandler(Block block, Consumer<CultivatedCropEntity> handler) {
        LOAD_HANDLERS.put(block, handler);
    }

    static void onEntityLoad(CultivatedCropEntity entity) {
        var handler = LOAD_HANDLERS.get(entity.getBlockState().getBlock());
        if (handler != null) handler.accept(entity);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(STAGE);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES[state.getValue(STAGE)];
    }

    @Override
    public float getExplosionResistance(BlockState state, BlockGetter level, BlockPos pos, Explosion explosion) {
        if (level.getBlockEntity(pos) instanceof CultivatedCropEntity entity && entity.domainData().getBoolean("mother_plant")) {
            return 3_600_000f;
        }
        return super.getExplosionResistance(state, level, pos, explosion);
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof CultivatedCropEntity entity && entity.domainData().getBoolean("mother_plant")) {
            return true;
        }
        return !level.getBlockState(pos.below()).isAir();
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                     LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (direction == Direction.DOWN && !canSurvive(state, level, pos)) {
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CultivatedCropEntity(pos, state);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        var handler = TICK_HANDLERS.get(state.getBlock());
        if (handler != null && level.getBlockEntity(pos) instanceof CultivatedCropEntity entity) {
            handler.accept(entity);
        }
    }
}
